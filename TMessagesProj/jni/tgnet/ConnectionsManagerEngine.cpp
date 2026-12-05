/* Modifications Copyright (C) 2026 Ettacent */
/*
 * This is the source code of tgnet library v. 1.1
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 */


#include <algorithm>
#include <cinttypes>
#include <cmath>
#include <deque>
#include <openssl/rand.h>
#include <openssl/sha.h>
#include "ConnectionsManager.h"
#include "EngineHost.h"
#include "Datacenter.h"
#include "Connection.h"
#include "Request.h"
#include "ByteArray.h"
#include "BuffersStorage.h"
#include "NativeByteBuffer.h"
#include "MTProtoScheme.h"
#include "ApiScheme.h"
#include "FileLog.h"
#include "DownloadRequestBudget.h"
#include "Config.h"


static const uint32_t ENGINE_KEY_MAKER_TYPE = 0xffffffff;
static const int32_t ENGINE_TEMP_KEY_LIFETIME = 24 * 60 * 60;
static const uint32_t ENGINE_UPDATES_TOO_LONG = 0xe317af7e;
static const int32_t ENGINE_TEMP_KEY_MIN_LEFT = 5 * 60;
static const int64_t ENGINE_TEMP_KEY_WAIT = 10000;

static inline uint64_t engineKeyClass(uint32_t datacenterId, bool media) {
    return ((uint64_t) datacenterId << 1) | (media ? 1 : 0);
}

static void engineDropPendingKey(EngineState *engine, uint64_t handle) {
    for (auto iter = engine->temporaryKeysPending.begin(); iter != engine->temporaryKeysPending.end(); iter++) {
        if (iter->second.second == handle) {
            engine->temporaryKeysPending.erase(iter);
            return;
        }
    }
}

static int64_t engineKeyId(const uint8_t *key) {
    uint8_t hash[SHA_DIGEST_LENGTH];
    SHA1(key, 256, hash);
    int64_t id;
    memcpy(&id, hash + 12, sizeof(id));
    return id;
}

static const char *const ENGINE_PRODUCTION_KEY = "-----BEGIN RSA PUBLIC KEY-----\n"
                                                 "MIIBCgKCAQEA6LszBcC1LGzyr992NzE0ieY+BSaOW622Aa9Bd4ZHLl+TuFQ4lo4g\n"
                                                 "5nKaMBwK/BIb9xUfg0Q29/2mgIR6Zr9krM7HjuIcCzFvDtr+L0GQjae9H0pRB2OO\n"
                                                 "62cECs5HKhT5DZ98K33vmWiLowc621dQuwKWSQKjWf50XYFw42h21P2KXUGyp2y/\n"
                                                 "+aEyZ+uVgLLQbRA1dEjSDZ2iGRy12Mk5gpYc397aYp438fsJoHIgJ2lgMv5h7WY9\n"
                                                 "t6N/byY9Nw9p21Og3AoXSL2q/2IJ1WRUhebgAdGVMlV1fkuOQoEzR7EdpqtQD9Cs\n"
                                                 "5+bfo3Nhmcyvk5ftB0WkJ9z6bNZ7yxrP8wIDAQAB\n"
                                                 "-----END RSA PUBLIC KEY-----";
static const char *const ENGINE_TEST_KEY = "-----BEGIN RSA PUBLIC KEY-----\n"
                                           "MIIBCgKCAQEAyMEdY1aR+sCR3ZSJrtztKTKqigvO/vBfqACJLZtS7QMgCGXJ6XIR\n"
                                           "yy7mx66W0/sOFa7/1mAZtEoIokDP3ShoqF4fVNb6XeqgQfaUHd8wJpDWHcR2OFwv\n"
                                           "plUUI1PLTktZ9uW2WE23b+ixNwJjJGwBDJPQEQFBE+vfmH0JP503wr5INS1poWg/\n"
                                           "j25sIWeYPHYeOrFp/eXaqhISP6G+q2IeTaWTXpwZj4LzXq5YOpk4bYEQ6mvRq7D1\n"
                                           "aHWfYmlEGepfaYR8Q0YqvvhYtMte3ITnuSJs171+GDqpdKcSwHnd6FudwGO4pcCO\n"
                                           "j4WcDuXc2CTHgH8gFTNhp/Y8/SpDOhvn9QIDAQAB\n"
                                           "-----END RSA PUBLIC KEY-----";

static inline uint64_t engineSessionKey(uint32_t datacenterId, uint32_t connectionType) {
    return ((uint64_t) datacenterId << 32) | connectionType;
}

static inline MTString engineString(const std::string &value) {
    return MTString{value.data(), value.size()};
}

static inline uint32_t engineDownloadSize(Request *request) {
    auto apiRequest = dynamic_cast<TL_api_request *>(request->rawRequest);
    return apiRequest != nullptr ? apiRequest->downloadSize : 0;
}

static bool isEngineTerminalError(const std::string &text) {
    return text.rfind("RESPONSE_UNPACK_FAILED", 0) == 0 || text.rfind("PROTOCOL_ERROR", 0) == 0;
}

struct EngineSetupStorage {
    std::deque<std::string> strings;
    std::vector<MTAddress> addresses;
    std::vector<MTString> publicKeys;
    MTEnvironment environment{};
    NativeByteBuffer *params = nullptr;
    std::vector<std::string> environmentStrings;

    ~EngineSetupStorage() {
        if (params != nullptr) {
            params->reuse();
        }
    }

    MTString keep(const std::string &value) {
        strings.push_back(value);
        return engineString(strings.back());
    }
};

void ConnectionsManager::setRustEngineRequested(bool value) {
    rustEngineRequested.store(value);
}

bool ConnectionsManager::isEngineMode() {
    return engineMode;
}

void ConnectionsManager::initEngine() {
    if (!rustEngineRequested.load() || engineMode) {
        return;
    }
    if (EngineHost::getInstance() == nullptr) {
        if (LOGS_ENABLED) DEBUG_E("account%d: mtproto-engine unavailable, tgnet sessions stay", instanceNum);
        return;
    }
    engineMode = true;
    engine = new EngineState();
    engineLoadTemporaryKeys();
    if (LOGS_ENABLED) DEBUG_D("account%d: sessions run on the Rust MTProto engine", instanceNum);
}

void ConnectionsManager::engineCollectAddresses(Datacenter *datacenter, bool media, uint32_t connectionType, EngineSetupStorage &storage) {
    uint8_t strategy = getIpStratagy();
    std::vector<TcpAddress> *lists[2] = {nullptr, nullptr};
    if (((connectionType & 0x0000ffff) == ConnectionTypeTemp || !datacenter->hasPermanentAuthKey()) && !datacenter->addressesIpv4Temp.empty()) {
        lists[0] = &datacenter->addressesIpv4Temp;
    } else {
        std::vector<TcpAddress> *ipv4 = media ? &datacenter->addressesIpv4Download : &datacenter->addressesIpv4;
        std::vector<TcpAddress> *ipv6 = media ? &datacenter->addressesIpv6Download : &datacenter->addressesIpv6;
        if (strategy == USE_IPV6_ONLY) {
            lists[0] = ipv6;
            lists[1] = ipv4;
        } else {
            lists[0] = ipv4;
            lists[1] = ipv6;
        }
    }
    bool viaProxy = !proxyAddress.empty();
    auto add = [&](TcpAddress &address, int32_t port) {
        for (auto &added : storage.addresses) {
            if (added.port == port && address.address.size() == added.host.length && memcmp(address.address.data(), added.host.data, added.host.length) == 0) {
                return;
            }
        }
        MTAddress value{};
        value.host = storage.keep(address.address);
        value.port = (uint16_t) port;
        if (!address.secret.empty()) {
            MTString secret = storage.keep(address.secret);
            value.secret = MTBytes{(const uint8_t *) secret.data, secret.length};
        }
        storage.addresses.push_back(value);
    };
    std::vector<std::pair<TcpAddress *, int32_t>> candidates[2];
    for (int family = 0; family < 2; family++) {
        std::vector<TcpAddress> *list = lists[family];
        if (list == nullptr) {
            continue;
        }
        for (int pass = 0; pass < 2; pass++) {
            bool staticPass = viaProxy ? pass == 0 : pass == 1;
            for (auto &address : *list) {
                if (((address.flags & TcpAddressFlagStatic) != 0) == staticPass) {
                    candidates[family].emplace_back(&address, address.port);
                }
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            bool staticPass = viaProxy ? pass == 0 : pass == 1;
            for (auto &address : *list) {
                if (((address.flags & TcpAddressFlagStatic) != 0) == staticPass && address.secret.empty()) {
                    candidates[family].emplace_back(&address, 443);
                    candidates[family].emplace_back(&address, 5222);
                }
            }
        }
    }
    for (size_t index = 0; index < std::max(candidates[0].size(), candidates[1].size()); index++) {
        for (auto &family : candidates) {
            if (index < family.size()) {
                add(*family[index].first, family[index].second);
            }
        }
    }
    auto working = engine->workingAddresses.find(engineKeyClass(datacenter->getDatacenterId(), media));
    if (working != engine->workingAddresses.end()) {
        for (size_t index = 1; index < storage.addresses.size(); index++) {
            MTAddress &address = storage.addresses[index];
            if (std::string(address.host.data, address.host.length) + ":" + std::to_string(address.port) == working->second) {
                std::rotate(storage.addresses.begin(), storage.addresses.begin() + index, storage.addresses.begin() + index + 1);
                break;
            }
        }
    }
    if (LOGS_ENABLED) {
        std::string text;
        for (auto &address : storage.addresses) {
            text += std::string(address.host.data, address.host.length) + ":" + std::to_string(address.port) + (address.secret.length != 0 ? "(s) " : " ");
        }
        DEBUG_D("account%d: engine addresses dc%u%s: %s", instanceNum, datacenter->getDatacenterId(), media ? " media" : "", text.c_str());
    }
}

static void engineFillProxy(MTProxy &proxy, const std::string &address, uint16_t port, const std::string &username, const std::string &password, const std::string &secret, EngineSetupStorage &storage) {
    proxy = MTProxy{};
    if (address.empty()) {
        proxy.kind = MTProxyKindNone;
        return;
    }
    proxy.host = storage.keep(address);
    proxy.port = port;
    if (!secret.empty()) {
        proxy.kind = MTProxyKindMTProxy;
        MTString bytes = storage.keep(secret);
        proxy.secret = MTBytes{(const uint8_t *) bytes.data, bytes.length};
    } else {
        proxy.kind = MTProxyKindSocks5;
        proxy.username = storage.keep(username);
        proxy.password = storage.keep(password);
    }
}

void ConnectionsManager::engineFillEnvironment(MTEnvironment &environment, std::vector<std::string> &strings, NativeByteBuffer **params, bool cdn) {
    strings.clear();
    strings.reserve(12);
    environment = MTEnvironment{};
    environment.layer = currentLayer;
    environment.api_id = currentApiId;
    strings.push_back(cdn || currentDeviceModel.empty() ? "n/a" : currentDeviceModel);
    environment.device_model = engineString(strings.back());
    strings.push_back(cdn || currentSystemVersion.empty() ? "n/a" : currentSystemVersion);
    environment.system_version = engineString(strings.back());
    strings.push_back(currentAppVersion.empty() ? "n/a" : currentAppVersion);
    environment.app_version = engineString(strings.back());
    strings.push_back(currentSystemLangCode);
    environment.system_lang_code = engineString(strings.back());
    strings.push_back("android");
    environment.lang_pack = engineString(strings.back());
    strings.push_back(currentLangCode.empty() ? "en" : currentLangCode);
    environment.lang_code = engineString(strings.back());
    if (!proxyAddress.empty() && !proxySecret.empty()) {
        environment.has_proxy = 1;
        strings.push_back(proxyAddress);
        environment.proxy_address = engineString(strings.back());
        environment.proxy_port = proxyPort;
    }
    std::unique_ptr<JSONValue> json(createInitParams());
    NativeByteBuffer *buffer = BuffersStorage::getInstance().getFreeBuffer(json->getObjectSize());
    json->serializeToStream(buffer);
    environment.has_params = 1;
    environment.params = MTBytes{buffer->bytes(), buffer->position()};
    *params = buffer;
    std::string hash = std::to_string(currentVersion) + "|" + std::to_string(currentLayer) + "|" + currentLangCode + "|" + currentSystemLangCode + "|" +
                       currentRegId + "|" + proxyAddress + ":" + std::to_string(proxyPort) + "|" + std::to_string(currentDeviceTimezone) + "|" +
                       std::to_string(currentPerformanceClass) + "|" + (cdn ? "cdn" : "");
    uint8_t digest[SHA256_DIGEST_LENGTH];
    SHA256((const uint8_t *) hash.data(), hash.size(), digest);
    char hex[17];
    for (int a = 0; a < 8; a++) {
        snprintf(hex + a * 2, 3, "%02x", digest[a]);
    }
    strings.push_back(std::string(hex, 16));
    environment.init_hash = engineString(strings.back());
}

EngineSession *ConnectionsManager::getEngineSession(Datacenter *datacenter, uint32_t connectionType) {
    uint32_t baseType = connectionType & 0x0000ffff;
    if (baseType == ConnectionTypePush || baseType == ConnectionTypeProxy || datacenter == nullptr || !datacenter->hasPermanentAuthKey()) {
        return nullptr;
    }
    uint32_t datacenterId = datacenter->getDatacenterId();
    bool main = baseType == ConnectionTypeGeneric && datacenterId == currentDatacenterId && movingToDatacenterId == DEFAULT_DATACENTER_ID;
    uint64_t key = engineSessionKey(datacenterId, connectionType);
    auto iter = engine->sessions.find(key);
    if (iter != engine->sessions.end()) {
        EngineSession &session = iter->second;
        if (session.main == main && session.permanentKeyId == datacenter->getPermanentAuthKeyId()) {
            return &session;
        }
        if (LOGS_ENABLED) DEBUG_D("account%d: engine session dc%u type 0x%x recreated (main %d -> %d)", instanceNum, datacenterId, connectionType, session.main, main);
        uint64_t handle = session.handle;
        for (auto &request : runningRequests) {
            if (request->engineSession == handle) {
                engine->requests.erase(request->engineRequestId);
                engine->retryingChained.erase(std::remove(engine->retryingChained.begin(), engine->retryingChained.end(), request->engineRequestId), engine->retryingChained.end());
                request->engineRequestId = 0;
                request->engineSession = 0;
                request->awaitingCaptchaCheck = false;
            }
        }
        engine->keysByHandle.erase(handle);
        engine->sessions.erase(iter);
        EngineHost::getInstance()->destroySession(handle);
    }

    bool cdn = datacenter->isCdnDatacenter;
    bool media = Connection::isMediaConnectionType((ConnectionType) baseType) && datacenter->hasMediaAddress();
    EngineSetupStorage storage;
    engineCollectAddresses(datacenter, media, connectionType, storage);
    if (storage.addresses.empty()) {
        if (LOGS_ENABLED) DEBUG_E("account%d: dc%u has no addresses for an engine session", instanceNum, datacenterId);
        return nullptr;
    }
    MTSessionSetup setup{};
    setup.datacenter_id = (int32_t) datacenterId;
    int16_t obfuscationId = (int16_t) (datacenterId + (testBackend ? 10000 : 0));
    setup.obfuscation_dc_id = media ? (int16_t) -obfuscationId : obfuscationId;
    setup.role = cdn ? MTSessionRoleCdn : (main ? MTSessionRoleMain : MTSessionRoleWorker);
    setup.framing = MTFramingAbridged;
    setup.addresses = storage.addresses.data();
    setup.address_count = storage.addresses.size();
    engineFillProxy(setup.proxy, proxyAddress, proxyPort, proxyUser, proxyPassword, proxySecret, storage);
    ByteArray *authKey = datacenter->authKeyPerm;
    auto madeAt = engine->permanentKeysMadeAt.find(datacenterId);
    bool youngKey = madeAt != engine->permanentKeysMadeAt.end() && getCurrentTimeMonotonicMillis() - madeAt->second < 60000;
    if (!youngKey) {
        setup.auth_key = MTBytes{authKey->bytes, authKey->length};
    }
    storage.publicKeys.push_back(storage.keep(testBackend ? ENGINE_TEST_KEY : ENGINE_PRODUCTION_KEY));
    setup.public_keys_pem = storage.publicKeys.data();
    setup.public_key_count = storage.publicKeys.size();
    MTTemporaryKey temporaryKey{};
    uint64_t pendingKeyClass = UINT64_MAX;
    if (!cdn) {
        setup.pfs_lifetime = ENGINE_TEMP_KEY_LIFETIME;
        setup.pfs_make_permanent_key = 0;
        uint64_t keyClass = engineKeyClass(datacenterId, media);
        auto shared = engine->temporaryKeys.find(keyClass);
        if (shared != engine->temporaryKeys.end() && (shared->second.boundTo != datacenter->getPermanentAuthKeyId() || shared->second.expiresAt < getCurrentTime() + ENGINE_TEMP_KEY_MIN_LEFT)) {
            engine->temporaryKeys.erase(shared);
            shared = engine->temporaryKeys.end();
            engineSaveTemporaryKeys();
        }
        if (shared != engine->temporaryKeys.end()) {
            EngineTemporaryKey &key = shared->second;
            temporaryKey.key = MTBytes{key.key.data(), key.key.size()};
            temporaryKey.expires_at = key.expiresAt;
            temporaryKey.bound_to = key.boundTo;
            temporaryKey.salts = key.salts.empty() ? nullptr : key.salts.data();
            temporaryKey.salt_count = key.salts.size();
            setup.pfs_temporary_key = &temporaryKey;
        } else {
            int64_t now = getCurrentTimeMonotonicMillis();
            auto pending = engine->temporaryKeysPending.find(keyClass);
            if (!main && pending != engine->temporaryKeysPending.end() && now - pending->second.first < ENGINE_TEMP_KEY_WAIT) {
                return nullptr;
            }
            pendingKeyClass = keyClass;
        }
    }
    engineFillEnvironment(storage.environment, storage.environmentStrings, &storage.params, cdn);
    setup.environment = &storage.environment;
    setup.time_difference = timeDifference;
    setup.online = (uint8_t) engine->online;
    setup.paused = (uint8_t) engineSessionSleeps(main);
    setup.keep_connected = (uint8_t) main;
    setup.idle_disconnect_after = main ? 0 : 60;
    setup.request_timeout = 5;

    uint64_t handle = EngineHost::getInstance()->createSession(instanceNum, setup);
    if (handle == 0) {
        if (LOGS_ENABLED) DEBUG_E("account%d: engine refused a session for dc%u type 0x%x", instanceNum, datacenterId, connectionType);
        return nullptr;
    }
    if (youngKey) {
        mt_session_set_auth_key(EngineHost::getInstance()->engine(), handle, MTBytes{authKey->bytes, authKey->length}, nullptr, 0, 0, MTString{nullptr, 0});
    }
    if (pendingKeyClass != UINT64_MAX) {
        engine->temporaryKeysPending[pendingKeyClass] = std::make_pair(getCurrentTimeMonotonicMillis(), handle);
    }
    EngineSession session;
    session.handle = handle;
    session.datacenterId = datacenterId;
    session.connectionType = connectionType;
    session.main = main;
    session.media = media;
    session.paused = setup.paused != 0;
    session.permanentKeyId = datacenter->getPermanentAuthKeyId();
    engineRememberAddresses(session, storage);
    engine->keysByHandle[handle] = key;
    if (LOGS_ENABLED) DEBUG_D("account%d: engine session %" PRIu64 " dc%u type 0x%x%s%s, %d addresses%s", instanceNum, handle, datacenterId, connectionType, main ? " main" : "", media ? " media" : "", (int32_t) storage.addresses.size(), setup.pfs_temporary_key != nullptr ? ", shared temporary key" : "");
    return &(engine->sessions[key] = session);
}

void ConnectionsManager::engineRememberAddresses(EngineSession &session, EngineSetupStorage &storage) {
    session.addresses.clear();
    for (auto &address : storage.addresses) {
        session.addresses.push_back(std::string(address.host.data, address.host.length) + ":" + std::to_string(address.port));
    }
}

void ConnectionsManager::engineMakeAuthKey(Datacenter *datacenter) {
    uint32_t datacenterId = datacenter->getDatacenterId();
    uint64_t key = engineSessionKey(datacenterId, ENGINE_KEY_MAKER_TYPE);
    if (engine->sessions.find(key) != engine->sessions.end() || datacenter->hasPermanentAuthKey()) {
        return;
    }
    std::string publicKey = testBackend ? ENGINE_TEST_KEY : ENGINE_PRODUCTION_KEY;
    if (datacenter->isCdnDatacenter) {
        auto cdnKey = engine->cdnKeys.find((int32_t) datacenterId);
        if (cdnKey == engine->cdnKeys.end()) {
            int64_t now = getCurrentTimeMonotonicMillis();
            if (!engine->loadingCdnKeys && (engine->lastCdnKeysRequest == 0 || now - engine->lastCdnKeysRequest >= 60000)) {
                engine->loadingCdnKeys = true;
                engine->lastCdnKeysRequest = now;
                sendRequest(new TL_help_getCdnConfig(), [this](TLObject *response, TL_error *error, int32_t networkType, int64_t responseTime, int64_t msgId, int32_t dcId) {
                    engine->loadingCdnKeys = false;
                    auto config = dynamic_cast<TL_cdnConfig *>(response);
                    if (config == nullptr) {
                        if (LOGS_ENABLED) DEBUG_E("account%d: engine: no CDN config", instanceNum);
                        return;
                    }
                    for (auto &key : config->public_keys) {
                        engine->cdnKeys[key->dc_id] = key->public_key;
                    }
                    if (LOGS_ENABLED) DEBUG_D("account%d: engine: %d CDN keys", instanceNum, (int32_t) config->public_keys.size());
                    processRequestQueue(AllConnectionTypes, 0);
                }, nullptr, nullptr, RequestFlagEnableUnauthorized | RequestFlagWithoutLogin, DEFAULT_DATACENTER_ID, ConnectionTypeGeneric, true);
            }
            return;
        }
        publicKey = cdnKey->second;
    }
    EngineSetupStorage storage;
    engineCollectAddresses(datacenter, false, ConnectionTypeGeneric, storage);
    if (storage.addresses.empty()) {
        return;
    }
    MTSessionSetup setup{};
    setup.datacenter_id = (int32_t) datacenterId;
    setup.obfuscation_dc_id = (int16_t) (datacenterId + (testBackend ? 10000 : 0));
    setup.role = MTSessionRoleWorker;
    setup.framing = MTFramingAbridged;
    setup.addresses = storage.addresses.data();
    setup.address_count = storage.addresses.size();
    engineFillProxy(setup.proxy, proxyAddress, proxyPort, proxyUser, proxyPassword, proxySecret, storage);
    setup.generate_key = 1;
    storage.publicKeys.push_back(storage.keep(publicKey));
    setup.public_keys_pem = storage.publicKeys.data();
    setup.public_key_count = storage.publicKeys.size();
    setup.time_difference = timeDifference;
    setup.online = 1;
    setup.keep_connected = 1;
    setup.request_timeout = 5;
    uint64_t handle = EngineHost::getInstance()->createSession(instanceNum, setup);
    if (handle == 0) {
        return;
    }
    EngineSession session;
    session.handle = handle;
    session.datacenterId = datacenterId;
    session.connectionType = ENGINE_KEY_MAKER_TYPE;
    session.keyMaker = true;
    engineRememberAddresses(session, storage);
    engine->sessions[key] = session;
    engine->keysByHandle[handle] = key;
    if (LOGS_ENABLED) DEBUG_D("account%d: engine makes the permanent key of dc%u (session %" PRIu64 ")", instanceNum, datacenterId, handle);
}

static PacketBuildStatus serializeEngineBody(TLObject *body, std::unique_ptr<NativeByteBuffer> &buffer) {
    uint32_t size = 0;
    try {
        if (body == nullptr || !body->getObjectSizeChecked(size) || size < 4 || (size & 3) != 0) {
            return PacketBuildStatus::InvalidSize;
        }
        buffer.reset(BuffersStorage::getInstance().getFreeBuffer(size));
        if (!buffer) return PacketBuildStatus::NoMemory;
        body->serializeToStream(buffer.get());
        if (buffer->hasWriteError() || buffer->position() != size) return PacketBuildStatus::InvalidSize;
    } catch (const std::bad_alloc &) {
        return PacketBuildStatus::NoMemory;
    }
    return PacketBuildStatus::Ready;
}

PacketBuildStatus ConnectionsManager::engineSendRequest(Request *request, EngineSession *session) {
    if (engine->paused) {
        networkPaused = false;
        lastMonotonicPauseTime = lastPauseTime = getCurrentTimeMonotonicMillis();
        lastSystemPauseTime = getCurrentTime();
        engineSetPaused(false);
    }
    std::unique_ptr<NativeByteBuffer> buffer;
    const auto status = serializeEngineBody(request->rpcRequest.get(), buffer);
    if (status != PacketBuildStatus::Ready) return status;

    MTRequest value{};
    value.id = EngineHost::getInstance()->nextRequestId();
    value.body = MTBytes{buffer->bytes(), buffer->position()};
    if (request->requestFlags & RequestFlagNeedQuickAck) {
        value.flags |= MTRequestFlagQuickAck;
    }
    if (!session->main) {
        value.flags |= MTRequestFlagWithoutUpdates;
    }
    value.expected_response_size = engineDownloadSize(request);
    bool invokeAfter = (request->requestFlags & RequestFlagInvokeAfter) != 0;
    if (invokeAfter) {
        value.flags |= MTRequestFlagDelegateRetryDecisions;
    }
    if (invokeAfter && engine->lastInvokeAfterRequest != 0 && engine->lastInvokeAfterSession == session->handle &&
        engine->requests.find(engine->lastInvokeAfterRequest) != engine->requests.end()) {
        value.invoke_after = engine->lastInvokeAfterRequest;
    }
    try {
        engine->requests.emplace(value.id, request->requestToken);
    } catch (const std::bad_alloc &) {
        return PacketBuildStatus::NoMemory;
    }
    mt_session_send(EngineHost::getInstance()->engine(), session->handle, &value);
    buffer.release()->reuse();

    if (invokeAfter) {
        engine->lastInvokeAfterRequest = value.id;
        engine->lastInvokeAfterSession = session->handle;
    }
    int64_t currentTimeMillis = getCurrentTimeMonotonicMillis();
    request->engineRequestId = value.id;
    request->engineSession = session->handle;
    request->messageId = 0;
    request->startTime = (int32_t) (currentTimeMillis / 1000);
    request->startTimeMillis = currentTimeMillis;
    if (LOGS_ENABLED) DEBUG_D("account%d: engine request %" PRIu64 " token %d - %s on session %" PRIu64 "%s", instanceNum, value.id, request->requestToken, typeid(*request->rawRequest).name(), session->handle, value.invoke_after != 0 ? " (after)" : "");

    uint32_t baseType = request->connectionType & 0x0000ffff;
    if (baseType == ConnectionTypeDownload || baseType == ConnectionTypeUpload) {
        request->onWriteToSocket();
    }
    return PacketBuildStatus::Ready;
}

void ConnectionsManager::engineCancelRequest(Request *request) {
    if (request->engineRequestId == 0) {
        return;
    }
    mt_session_cancel(EngineHost::getInstance()->engine(), request->engineSession, request->engineRequestId);
    engine->requests.erase(request->engineRequestId);
    engine->retryingChained.erase(std::remove(engine->retryingChained.begin(), engine->retryingChained.end(), request->engineRequestId), engine->retryingChained.end());
    if (engine->lastInvokeAfterRequest == request->engineRequestId) {
        engine->lastInvokeAfterRequest = 0;
    }
    request->engineRequestId = 0;
    request->engineSession = 0;
}

void ConnectionsManager::engineDestroySessions(int32_t datacenterId) {
    if (datacenterId == -1 || static_cast<uint32_t>(datacenterId) == currentDatacenterId) mainConnectionRtt.reset();
    for (auto iter = engine->sessions.begin(); iter != engine->sessions.end();) {
        EngineSession &session = iter->second;
        if (datacenterId != -1 && session.datacenterId != (uint32_t) datacenterId) {
            iter++;
            continue;
        }
        uint64_t handle = session.handle;
        for (auto &request : runningRequests) {
            if (request->engineSession == handle) {
                engine->requests.erase(request->engineRequestId);
                engine->retryingChained.erase(std::remove(engine->retryingChained.begin(), engine->retryingChained.end(), request->engineRequestId), engine->retryingChained.end());
                request->engineRequestId = 0;
                request->engineSession = 0;
                request->awaitingCaptchaCheck = false;
            }
        }
        engine->keysByHandle.erase(handle);
        engineDropPendingKey(engine, handle);
        EngineHost::getInstance()->destroySession(handle);
        iter = engine->sessions.erase(iter);
    }
    if (datacenterId == -1) {
        engine->lastInvokeAfterRequest = 0;
    }
}

void ConnectionsManager::engineDestroyMainSessions() {
    mainConnectionRtt.reset();
    for (auto iter = engine->sessions.begin(); iter != engine->sessions.end();) {
        EngineSession &session = iter->second;
        bool generic = !session.keyMaker && (session.connectionType & 0x0000ffff) == ConnectionTypeGeneric;
        if (!session.main && !(generic && session.datacenterId == currentDatacenterId)) {
            iter++;
            continue;
        }
        uint64_t handle = session.handle;
        for (auto &request : runningRequests) {
            if (request->engineSession == handle) {
                engine->requests.erase(request->engineRequestId);
                engine->retryingChained.erase(std::remove(engine->retryingChained.begin(), engine->retryingChained.end(), request->engineRequestId), engine->retryingChained.end());
                request->engineRequestId = 0;
                request->engineSession = 0;
                request->awaitingCaptchaCheck = false;
            }
        }
        engine->keysByHandle.erase(handle);
        engineDropPendingKey(engine, handle);
        EngineHost::getInstance()->destroySession(handle);
        iter = engine->sessions.erase(iter);
    }
}

void ConnectionsManager::engineApplyAddresses(uint32_t datacenterId) {
    for (auto &iter : engine->sessions) {
        EngineSession &session = iter.second;
        if (datacenterId != DEFAULT_DATACENTER_ID && session.datacenterId != datacenterId) {
            continue;
        }
        Datacenter *datacenter = getDatacenterWithId(session.datacenterId);
        if (datacenter == nullptr) {
            continue;
        }
        EngineSetupStorage storage;
        uint32_t type = session.keyMaker ? ConnectionTypeGeneric : session.connectionType;
        engineCollectAddresses(datacenter, session.media, type, storage);
        if (!storage.addresses.empty()) {
            std::vector<std::string> kept = session.addresses;
            std::vector<std::string> previous = kept;
            engineRememberAddresses(session, storage);
            std::vector<std::string> current = session.addresses;
            std::sort(previous.begin(), previous.end());
            std::sort(current.begin(), current.end());
            if (previous == current) {
                session.addresses = std::move(kept);
                continue;
            }
            mt_session_set_addresses(EngineHost::getInstance()->engine(), session.handle, storage.addresses.data(), storage.addresses.size());
        }
    }
}

void ConnectionsManager::engineApplyProxy() {
    mainConnectionRtt.reset();
    for (auto &iter : engine->sessions) {
        EngineSetupStorage storage;
        MTProxy proxy;
        engineFillProxy(proxy, proxyAddress, proxyPort, proxyUser, proxyPassword, proxySecret, storage);
        mt_session_set_proxy(EngineHost::getInstance()->engine(), iter.second.handle, &proxy);
    }
    engine->workingAddresses.clear();
    engineApplyAddresses(DEFAULT_DATACENTER_ID);
    engineApplyEnvironment();
}

void ConnectionsManager::engineApplyEnvironment() {
    if (LOGS_ENABLED) DEBUG_D("account%d: engine environment updated (lang %s, system %s)", instanceNum, currentLangCode.c_str(), currentSystemLangCode.c_str());
    for (auto &iter : engine->sessions) {
        EngineSession &session = iter.second;
        if (session.keyMaker) {
            continue;
        }
        Datacenter *datacenter = getDatacenterWithId(session.datacenterId);
        bool cdn = datacenter != nullptr && datacenter->isCdnDatacenter;
        EngineSetupStorage storage;
        engineFillEnvironment(storage.environment, storage.environmentStrings, &storage.params, cdn);
        auto noop = std::make_unique<TL_help_getConfig>();
        NativeByteBuffer *buffer = BuffersStorage::getInstance().getFreeBuffer(noop->getObjectSize());
        noop->serializeToStream(buffer);
        MTRequest request{};
        request.id = EngineHost::getInstance()->nextRequestId();
        request.body = MTBytes{buffer->bytes(), buffer->position()};
        request.flags = MTRequestFlagAutomaticFloodWait | MTRequestFlagRetryServerErrors | (session.main ? 0 : MTRequestFlagWithoutUpdates);
        mt_session_update_environment(EngineHost::getInstance()->engine(), session.handle, &storage.environment, &request);
        buffer->reuse();
    }
}

void ConnectionsManager::engineSetOnline(bool online) {
    if (engine->online == online) {
        return;
    }
    engine->online = online;
    for (auto &iter : engine->sessions) {
        mt_session_set_online(EngineHost::getInstance()->engine(), iter.second.handle, (uint8_t) online);
    }
}

bool ConnectionsManager::engineSessionSleeps(bool main) {
    return engine->paused && !(main && pushConnectionEnabled && currentUserId != 0);
}

void ConnectionsManager::engineSetPaused(bool paused) {
    if (engine->paused == paused) {
        return;
    }
    engine->paused = paused;
    if (LOGS_ENABLED) DEBUG_D("account%d: engine sessions %s", instanceNum, paused ? "paused" : "resumed");
    engine->connectingSince = 0;
    if (!paused && engine->mainStateFlags >= 0) {
        engineApplyConnectionState((uint32_t) engine->mainStateFlags);
    }
    if (paused && !engineSessionSleeps(true)) {
        getEngineSession(getDatacenterWithId(currentDatacenterId), ConnectionTypeGeneric);
    }
    engineApplyPause();
}

void ConnectionsManager::engineApplyPause() {
    for (auto &iter : engine->sessions) {
        EngineSession &session = iter.second;
        bool sleeps = engineSessionSleeps(session.main);
        if (session.paused != sleeps) {
            session.paused = sleeps;
            mt_session_set_paused(EngineHost::getInstance()->engine(), session.handle, (uint8_t) sleeps);
        }
    }
}

void ConnectionsManager::engineNetworkChanged(bool available, int32_t type) {
    if (!available || type != currentNetworkType) mainConnectionRtt.reset();
    engine->connectingSince = 0;
    if (type != currentNetworkType) {
        engine->workingAddresses.clear();
    }
    EngineHost::getInstance()->setNetwork(available, type);
}

bool ConnectionsManager::engineResolveCaptcha(int32_t requestToken, int32_t generation, std::string &token) {
    for (auto &runningRequest : runningRequests) {
        Request *request = runningRequest.get();
        if (request->requestToken != requestToken) {
            continue;
        }
        if (request->cancelled || request->completed || !request->awaitingCaptchaCheck || request->captchaCheckGeneration != generation || request->engineRequestId == 0) {
            return true;
        }
        request->awaitingCaptchaCheck = false;
        mt_session_resolve_recaptcha(EngineHost::getInstance()->engine(), request->engineSession, request->engineRequestId, engineString(token));
        if (LOGS_ENABLED) DEBUG_D("account%d: captcha result for engine request %" PRIu64 ", generation %d", instanceNum, request->engineRequestId, generation);
        return true;
    }
    return true;
}

static const uint32_t ENGINE_TEMP_KEYS_VERSION = 2;

void ConnectionsManager::engineLoadTemporaryKeys() {
    engine->temporaryKeysFile = new Config(instanceNum, "tgnet_engine.dat");
    NativeByteBuffer *buffer = engine->temporaryKeysFile->readConfig();
    if (buffer == nullptr) {
        return;
    }
    bool error = false;
    uint32_t version = buffer->readUint32(&error);
    if ((version == 1 || version == 2) && !error) {
        uint32_t count = buffer->readUint32(&error);
        for (uint32_t a = 0; a < count && !error && a < 64; a++) {
            uint64_t keyClass = buffer->readUint64(&error);
            EngineTemporaryKey key;
            ByteArray *bytes = buffer->readByteArray(&error);
            if (bytes != nullptr) {
                key.key.assign(bytes->bytes, bytes->bytes + bytes->length);
                delete bytes;
            }
            key.keyId = buffer->readInt64(&error);
            key.expiresAt = buffer->readInt32(&error);
            key.boundTo = buffer->readInt64(&error);
            uint32_t saltCount = buffer->readUint32(&error);
            for (uint32_t b = 0; b < saltCount && !error && b < 64; b++) {
                MTSaltEntry salt{};
                salt.salt = buffer->readInt64(&error);
                salt.valid_since = buffer->readInt64(&error) / 1000.0;
                salt.valid_until = buffer->readInt64(&error) / 1000.0;
                key.salts.push_back(salt);
            }
            if (!error && key.key.size() == 256 && engineKeyId(key.key.data()) == key.keyId) {
                engine->temporaryKeys[keyClass] = std::move(key);
            }
        }
        if (version >= 2 && !error) {
            int32_t networkType = buffer->readInt32(&error);
            uint32_t addressCount = buffer->readUint32(&error);
            for (uint32_t a = 0; a < addressCount && !error && a < 64; a++) {
                uint64_t keyClass = buffer->readUint64(&error);
                std::string address = buffer->readString(&error);
                if (!error && networkType == currentNetworkType) {
                    engine->workingAddresses[keyClass] = address;
                }
            }
        }
    }
    buffer->reuse();
    if (LOGS_ENABLED) DEBUG_D("account%d: engine loaded %d temporary keys", instanceNum, (int32_t) engine->temporaryKeys.size());
}

void ConnectionsManager::engineSaveTemporaryKeys() {
    if (engine->temporaryKeysFile == nullptr) {
        return;
    }
    uint32_t size = 16;
    for (auto &iter : engine->workingAddresses) {
        size += 8 + 4 + (uint32_t) iter.second.size() + 4;
    }
    for (auto &iter : engine->temporaryKeys) {
        size += 8 + 260 + 8 + 4 + 8 + 4 + (uint32_t) std::min<size_t>(iter.second.salts.size(), 64) * 24;
    }
    NativeByteBuffer *buffer = BuffersStorage::getInstance().getFreeBuffer(size);
    buffer->writeInt32((int32_t) ENGINE_TEMP_KEYS_VERSION);
    buffer->writeInt32((int32_t) engine->temporaryKeys.size());
    for (auto &iter : engine->temporaryKeys) {
        EngineTemporaryKey &key = iter.second;
        buffer->writeInt64((int64_t) iter.first);
        buffer->writeByteArray(key.key.data(), (uint32_t) key.key.size());
        buffer->writeInt64(key.keyId);
        buffer->writeInt32(key.expiresAt);
        buffer->writeInt64(key.boundTo);
        size_t saltCount = std::min<size_t>(key.salts.size(), 64);
        buffer->writeInt32((int32_t) saltCount);
        for (size_t b = 0; b < saltCount; b++) {
            MTSaltEntry &salt = key.salts[b];
            buffer->writeInt64(salt.salt);
            buffer->writeInt64((int64_t) llround(salt.valid_since * 1000));
            buffer->writeInt64((int64_t) llround(salt.valid_until * 1000));
        }
    }
    buffer->writeInt32(currentNetworkType);
    buffer->writeInt32((int32_t) engine->workingAddresses.size());
    for (auto &iter : engine->workingAddresses) {
        buffer->writeInt64((int64_t) iter.first);
        buffer->writeString(iter.second);
    }
    buffer->limit(buffer->position());
    engine->temporaryKeysFile->writeConfig(buffer);
    buffer->reuse();
}

void ConnectionsManager::engineShareTemporaryKey(EngineSession &session, int64_t keyId, int32_t expiresAt, int64_t boundTo) {
    uint64_t keyClass = engineKeyClass(session.datacenterId, session.media);
    EngineTemporaryKey key;
    key.key = std::move(session.madeTemporaryKey);
    session.madeTemporaryKey.clear();
    key.keyId = keyId;
    key.expiresAt = expiresAt;
    key.boundTo = boundTo;
    key.salts = session.salts;
    engine->temporaryKeysPending.erase(keyClass);
    auto current = engine->temporaryKeys.find(keyClass);
    if (current != engine->temporaryKeys.end() && current->second.boundTo == boundTo && current->second.expiresAt >= expiresAt) {
        return;
    }
    MTTemporaryKey offer{};
    offer.key = MTBytes{key.key.data(), key.key.size()};
    offer.expires_at = key.expiresAt;
    offer.bound_to = key.boundTo;
    offer.salts = key.salts.empty() ? nullptr : key.salts.data();
    offer.salt_count = key.salts.size();
    int32_t offered = 0;
    for (auto &iter : engine->sessions) {
        EngineSession &sibling = iter.second;
        if (sibling.handle == session.handle || sibling.keyMaker || sibling.datacenterId != session.datacenterId || sibling.media != session.media || sibling.permanentKeyId != boundTo) {
            continue;
        }
        mt_session_offer_temporary_key(EngineHost::getInstance()->engine(), sibling.handle, &offer);
        offered++;
    }
    if (LOGS_ENABLED) DEBUG_D("account%d: engine temporary key 0x%" PRIx64 " of dc%u%s shared, offered to %d sessions", instanceNum, keyId, session.datacenterId, session.media ? " media" : "", offered);
    engine->temporaryKeys[keyClass] = std::move(key);
    engineSaveTemporaryKeys();
}

static const int64_t ENGINE_PROXY_CHECK_TIMEOUT = 10000;

void ConnectionsManager::engineCheckProxy(ProxyCheckInfo *proxyCheckInfo) {
    std::unique_ptr<ProxyCheckInfo> info(proxyCheckInfo);
    Datacenter *datacenter = getDatacenterWithId(DEFAULT_DATACENTER_ID);
    if (datacenter == nullptr || !datacenter->hasPermanentAuthKey()) {
        info->onRequestTime(-1);
        return;
    }
    EngineSetupStorage storage;
    engineCollectAddresses(datacenter, false, ConnectionTypeGeneric, storage);
    if (storage.addresses.empty()) {
        info->onRequestTime(-1);
        return;
    }
    uint32_t datacenterId = datacenter->getDatacenterId();
    MTSessionSetup setup{};
    setup.datacenter_id = (int32_t) datacenterId;
    setup.obfuscation_dc_id = (int16_t) (datacenterId + (testBackend ? 10000 : 0));
    setup.role = MTSessionRoleWorker;
    setup.framing = MTFramingAbridged;
    setup.addresses = storage.addresses.data();
    setup.address_count = storage.addresses.size();
    engineFillProxy(setup.proxy, info->address, info->port, info->username, info->password, info->secret, storage);
    ByteArray *authKey = datacenter->authKeyPerm;
    setup.auth_key = MTBytes{authKey->bytes, authKey->length};
    storage.publicKeys.push_back(storage.keep(testBackend ? ENGINE_TEST_KEY : ENGINE_PRODUCTION_KEY));
    setup.public_keys_pem = storage.publicKeys.data();
    setup.public_key_count = storage.publicKeys.size();
    setup.pfs_lifetime = ENGINE_TEMP_KEY_LIFETIME;
    engineFillEnvironment(storage.environment, storage.environmentStrings, &storage.params, false);
    setup.environment = &storage.environment;
    setup.time_difference = timeDifference;
    setup.online = 1;
    setup.keep_connected = 1;
    setup.request_timeout = 5;
    EngineHost *host = EngineHost::getInstance();
    uint64_t handle = host->createSession(instanceNum, setup);
    if (handle == 0) {
        info->onRequestTime(-1);
        return;
    }
    TL_help_getConfig request;
    NativeByteBuffer *buffer = BuffersStorage::getInstance().getFreeBuffer(request.getObjectSize());
    request.serializeToStream(buffer);
    MTRequest value{};
    value.id = host->nextRequestId();
    value.body = MTBytes{buffer->bytes(), buffer->position()};
    value.flags = MTRequestFlagWithoutUpdates;
    mt_session_send(host->engine(), handle, &value);
    buffer->reuse();
    EngineProxyCheck &check = engine->proxyChecks[handle];
    check.info = std::move(info);
    check.requestId = value.id;
    check.startTime = getCurrentTimeMonotonicMillis();
    if (LOGS_ENABLED) DEBUG_D("account%d: engine proxy check %" PRId64 " on session %" PRIu64, instanceNum, check.info->pingId, handle);
}

void ConnectionsManager::engineCheckProxyTimeouts() {
    int64_t now = getCurrentTimeMonotonicMillis();
    for (auto iter = engine->proxyChecks.begin(); iter != engine->proxyChecks.end();) {
        if (now - iter->second.startTime < ENGINE_PROXY_CHECK_TIMEOUT) {
            iter++;
            continue;
        }
        if (LOGS_ENABLED) DEBUG_D("account%d: engine proxy check %" PRId64 " timed out", instanceNum, iter->second.info->pingId);
        iter->second.info->onRequestTime(-1);
        EngineHost::getInstance()->destroySession(iter->first);
        iter = engine->proxyChecks.erase(iter);
    }
}

void ConnectionsManager::engineApplyConnectionState(uint32_t flags) {
    ConnectionState state;
    if ((flags & MTConnectionStateNetworkAvailable) == 0) {
        state = ConnectionStateWaitingForNetwork;
    } else if (flags & MTConnectionStateConnected) {
        state = ConnectionStateConnected;
    } else {
        state = proxyAddress.empty() ? ConnectionStateConnecting : ConnectionStateConnectingViaProxy;
    }
    if (state == ConnectionStateWaitingForNetwork) {
        engine->connectingSince = 0;
    } else if (state != ConnectionStateConnected && engine->connectingSince == 0) {
        engine->connectingSince = getCurrentTimeMonotonicMillis();
    }
    if (state != connectionState) {
        if (LOGS_ENABLED) DEBUG_D("account%d: engine connection state %d -> %d (flags 0x%x)", instanceNum, connectionState, state, flags);
        connectionState = state;
        if (delegate != nullptr) {
            delegate->onConnectionStateChanged(connectionState, instanceNum);
        }
    }
}

void ConnectionsManager::engineHeardFromServer(EngineSession &session) {
    if (session.main || (session.keyMaker && session.datacenterId == currentDatacenterId)) {
        engine->connectingSince = 0;
    }
}

void ConnectionsManager::engineCheckReachability() {
    if (engine->connectingSince == 0 || engine->paused || !networkAvailable || !proxyAddress.empty() || delegate == nullptr) {
        return;
    }
    int64_t now = getCurrentTimeMonotonicMillis();
    int64_t limit = clientBlocked ? 5000 : 20000;
    if (now - engine->connectingSince < limit) {
        return;
    }
    engine->connectingSince = now;
    requestingSecondAddressByTlsHashMismatch = false;
    requestingSecondAddress = 0;
    if (LOGS_ENABLED) DEBUG_D("account%d: engine main session connecting for %d s, requesting backup addresses", instanceNum, (int32_t) (limit / 1000));
    delegate->onRequestNewServerIpAndPort(requestingSecondAddress, instanceNum);
}

void ConnectionsManager::processRequestQueueEngine() {
    engineCheckProxyTimeouts();
    if (getCurrentTimeMonotonicMillis() < packetRetryNotBefore) return;
    auto retireOrDefer = [&](requestsList &queue, requestsIter iter, PacketBuildStatus status) {
        if (status == PacketBuildStatus::NoMemory) {
            notePacketFailure(status);
            return;
        }
        auto failed = std::move(*iter);
        queue.erase(iter);
        removeRequestFromGuid(failed->requestToken);
        TL_error error;
        error.code = -1000;
        error.text = "LOCAL_SIZE";
        const int32_t dc = failed->datacenterId == DEFAULT_DATACENTER_ID ? currentDatacenterId : failed->datacenterId;
        failed->onComplete(nullptr, &error, currentNetworkType, 0, failed->messageId, dc);
    };
    std::map<uint32_t, uint32_t> downloadRunning;
    std::map<uint32_t, uint32_t> downloadCancelRunning;
    std::vector<uint32_t> unknownDatacenters;
    std::vector<Datacenter *> keylessDatacenters;
    std::vector<Datacenter *> unauthorized;

    int64_t currentTimeMillis = getCurrentTimeMonotonicMillis();
    auto currentTime = (int32_t) (currentTimeMillis / 1000);
    uint32_t genericRunning = 0;
    uint32_t uploadRunning = 0;

    auto admit = [&](Request *request, uint32_t datacenterId) -> Datacenter * {
        Datacenter *datacenter = getDatacenterWithId(datacenterId);
        if (datacenter == nullptr) {
            if (std::find(unknownDatacenters.begin(), unknownDatacenters.end(), datacenterId) == unknownDatacenters.end()) {
                unknownDatacenters.push_back(datacenterId);
            }
            return nullptr;
        }
        if (datacenter->isCdnDatacenter) {
            request->requestFlags |= RequestFlagEnableUnauthorized;
        }
        if (!datacenter->hasPermanentAuthKey()) {
            if (std::find(keylessDatacenters.begin(), keylessDatacenters.end(), datacenter) == keylessDatacenters.end()) {
                keylessDatacenters.push_back(datacenter);
            }
            return nullptr;
        }
        if (!(request->requestFlags & RequestFlagEnableUnauthorized) && !datacenter->authorized && request->datacenterId != DEFAULT_DATACENTER_ID && request->datacenterId != currentDatacenterId) {
            if (std::find(unauthorized.begin(), unauthorized.end(), datacenter) == unauthorized.end()) {
                unauthorized.push_back(datacenter);
            }
            return nullptr;
        }
        return datacenter;
    };

    for (auto iter = runningRequests.begin(); iter != runningRequests.end();) {
        Request *request = iter->get();
        if (request->cancelled) {
            if (request->doNotClearOnDrop && currentTime > request->clearAfter) {
                iter = runningRequests.erase(iter);
            } else {
                iter++;
            }
            continue;
        }
        uint32_t datacenterId = request->datacenterId;
        if (datacenterId == DEFAULT_DATACENTER_ID) {
            if (movingToDatacenterId != DEFAULT_DATACENTER_ID) {
                iter++;
                continue;
            }
            datacenterId = currentDatacenterId;
        }
        switch (request->connectionType & 0x0000ffff) {
            case ConnectionTypeGeneric:
                if (!request->failedByFloodWait) {
                    genericRunning++;
                }
                break;
            case ConnectionTypeDownload: {
                auto &map = request->isCancelRequest() ? downloadCancelRunning : downloadRunning;
                map[datacenterId]++;
                break;
            }
            case ConnectionTypeUpload:
                uploadRunning++;
                break;
            default:
                break;
        }

        if (request->requestFlags & RequestFlagTryDifferentDc) {
            int32_t requestStartTime = request->startTime;
            int32_t timeout = 30;
            if (updatingDcSettings && dynamic_cast<TL_help_getConfig *>(request->rawRequest)) {
                requestStartTime = updatingDcStartTime;
                updatingDcStartTime = currentTime;
                timeout = 60;
            }
            if (request->startTime != 0 && abs(currentTime - requestStartTime) >= timeout) {
                if (LOGS_ENABLED) DEBUG_D("move %s to requestsQueue", typeid(*request->rawRequest).name());
                engineCancelRequest(request);
                requestsQueue.push_back(std::move(*iter));
                iter = runningRequests.erase(iter);
                continue;
            }
        }

        if (request->engineRequestId != 0 || request->awaitingIntegrityCheck || request->awaitingCaptchaCheck || currentTime < request->minStartTime) {
            iter++;
            continue;
        }

        Datacenter *datacenter = admit(request, datacenterId);
        EngineSession *session = datacenter != nullptr ? getEngineSession(datacenter, request->connectionType) : nullptr;
        if (session != nullptr) {
            request->retryCount++;
            if ((request->connectionType & ConnectionTypeDownload) && !request->premiumFloodWait && !request->failedByFloodWait &&
                request->retryCount >= ((request->requestFlags & RequestFlagForceDownload) ? 10u : 6u)) {
                TL_error error;
                error.code = -123;
                error.text = "RETRY_LIMIT";
                int32_t dcId = request->datacenterId != DEFAULT_DATACENTER_ID ? request->datacenterId : currentDatacenterId;
                request->onComplete(nullptr, &error, currentNetworkType, 0, 0, dcId);
                iter = runningRequests.erase(iter);
                continue;
            }
            const auto sent = engineSendRequest(request, session);
            if (sent != PacketBuildStatus::Ready) {
                --request->retryCount;
                retireOrDefer(runningRequests, iter, sent);
                return;
            }
        }
        iter++;
    }

    DownloadRequestBudget downloadBudget(currentUserPremium);
    for (const auto &request : runningRequests) {
        if (!request->cancelled && (request->connectionType & 0xffff) == ConnectionTypeDownload) {
            uint32_t datacenterId = request->datacenterId == DEFAULT_DATACENTER_ID ? currentDatacenterId : request->datacenterId;
            downloadBudget.account(datacenterId, (request->requestFlags & RequestFlagSmallDownload) != 0, engineDownloadSize(request.get()));
        }
    }

    for (auto iter = requestsQueue.begin(); iter != requestsQueue.end();) {
        Request *request = iter->get();
        if (request->cancelled) {
            iter = requestsQueue.erase(iter);
            continue;
        }
        uint32_t datacenterId = request->datacenterId;
        if (datacenterId == DEFAULT_DATACENTER_ID) {
            if (movingToDatacenterId != DEFAULT_DATACENTER_ID) {
                iter++;
                continue;
            }
            datacenterId = currentDatacenterId;
        }

        if (request->requestFlags & RequestFlagTryDifferentDc) {
            int32_t requestStartTime = request->startTime;
            int32_t timeout = 30;
            if (updatingDcSettings && dynamic_cast<TL_help_getConfig *>(request->rawRequest)) {
                requestStartTime = updatingDcStartTime;
                timeout = 60;
            } else {
                request->startTime = 0;
                request->startTimeMillis = 0;
            }
            if (requestStartTime != 0 && abs(currentTime - requestStartTime) >= timeout) {
                std::vector<uint32_t> allDc;
                for (auto &datacenter : datacenters) {
                    if (datacenter.first == datacenterId || datacenter.second->isCdnDatacenter) {
                        continue;
                    }
                    allDc.push_back(datacenter.first);
                }
                if (!allDc.empty()) {
                    uint8_t index;
                    RAND_bytes(&index, 1);
                    datacenterId = allDc[index % allDc.size()];
                    if (dynamic_cast<TL_help_getConfig *>(request->rawRequest)) {
                        updatingDcStartTime = currentTime;
                        request->datacenterId = datacenterId;
                    } else {
                        currentDatacenterId = datacenterId;
                        engineDestroyMainSessions();
                    }
                }
            }
        }

        if ((request->requestFlags & RequestFlagInvokeAfter) && !engine->retryingChained.empty()) {
            iter++;
            continue;
        }
        Datacenter *datacenter = admit(request, datacenterId);
        if (datacenter == nullptr) {
            iter++;
            continue;
        }

        switch (request->connectionType & 0x0000ffff) {
            case ConnectionTypeGeneric:
            case ConnectionTypeGenericMedia:
                if (genericRunning >= MAX_GENERAL_REQUESTS) {
                    iter++;
                    continue;
                }
                genericRunning++;
                break;
            case ConnectionTypeDownload: {
                if (!networkAvailable) {
                    iter++;
                    continue;
                }
                uint32_t bytes = engineDownloadSize(request);
                if (bytes != 0) {
                    if (!downloadBudget.acquire(datacenterId, (request->requestFlags & RequestFlagSmallDownload) != 0, bytes)) {
                        iter++;
                        continue;
                    }
                    break;
                }
                auto &map = request->isCancelRequest() ? downloadCancelRunning : downloadRunning;
                uint32_t max = request->isCancelRequest() ? MAX_DOWNLOAD_REQUESTS_CANCELS : (currentUserPremium ? MAX_DOWNLOAD_REQUESTS_PREMIUM : MAX_DOWNLOAD_REQUESTS);
                if (map[datacenterId] >= max) {
                    iter++;
                    continue;
                }
                map[datacenterId]++;
                break;
            }
            case ConnectionTypeUpload:
                if (!networkAvailable || uploadRunning >= MAX_UPLOAD_REQUESTS) {
                    iter++;
                    continue;
                }
                uploadRunning++;
                break;
            case ConnectionTypeTemp:
                if (!networkAvailable) {
                    iter++;
                    continue;
                }
                break;
            default:
                break;
        }

        EngineSession *session = getEngineSession(datacenter, request->connectionType);
        if (session == nullptr) {
            iter++;
            continue;
        }
        const auto sent = engineSendRequest(request, session);
        if (sent != PacketBuildStatus::Ready) {
            retireOrDefer(requestsQueue, iter, sent);
            return;
        }
        auto admitted = iter++;
        runningRequests.splice(runningRequests.end(), requestsQueue, admitted);
    }

    if (!unknownDatacenters.empty()) {
        updateDcSettings(0, false, false);
    }
    for (auto datacenter : keylessDatacenters) {
        engineMakeAuthKey(datacenter);
    }
    if (currentUserId) {
        for (auto datacenter : unauthorized) {
            uint32_t id = datacenter->getDatacenterId();
            if (id != currentDatacenterId && id != movingToDatacenterId && !datacenter->isExportingAuthorization()) {
                datacenter->exportAuthorization();
            }
        }
    }
}

void ConnectionsManager::onEngineEvent(uint64_t handle, EngineEvent &event) {
    if (!engineMode) {
        return;
    }
    auto checkIter = engine->proxyChecks.find(handle);
    if (checkIter != engine->proxyChecks.end()) {
        EngineProxyCheck &check = checkIter->second;
        if ((event.kind == MTEventKindCompleted || event.kind == MTEventKindFailed) && event.requestId == check.requestId) {
            int64_t time = event.kind == MTEventKindCompleted ? std::max<int64_t>(1, (int64_t) (event.value2 * 1000)) : -1;
            if (LOGS_ENABLED) DEBUG_D("account%d: engine proxy check %" PRId64 ": %" PRId64 " ms", instanceNum, check.info->pingId, time);
            check.info->onRequestTime(time);
            EngineHost::getInstance()->destroySession(handle);
            engine->proxyChecks.erase(checkIter);
        }
        return;
    }
    auto keyIter = engine->keysByHandle.find(handle);
    if (keyIter == engine->keysByHandle.end()) {
        return;
    }
    auto sessionIter = engine->sessions.find(keyIter->second);
    if (sessionIter == engine->sessions.end()) {
        return;
    }
    EngineSession &session = sessionIter->second;

    switch (event.kind) {
        case MTEventKindCompleted:
        case MTEventKindFailed:
        case MTEventKindAcknowledged:
        case MTEventKindVerificationRequired:
        case MTEventKindRetryDecisionRequired:
            if (event.kind != MTEventKindFailed || event.code > 0) {
                engineHeardFromServer(session);
            }
            onEngineRequestEvent(session, event);
            break;
        case MTEventKindUpdate: {
            engineHeardFromServer(session);
            size_t length = event.payloadLength();
            if (!session.main || length < 4 || delegate == nullptr) {
                break;
            }
            auto data = (uint8_t *) event.payloadData();
            uint32_t constructor = (uint32_t) data[0] | ((uint32_t) data[1] << 8) | ((uint32_t) data[2] << 16) | ((uint32_t) data[3] << 24);
            if (session.skipNextUpdatesTooLong && constructor == ENGINE_UPDATES_TOO_LONG) {
                session.skipNextUpdatesTooLong = false;
                break;
            }
            session.skipNextUpdatesTooLong = false;
            if (networkPaused) {
                int64_t now = getCurrentTimeMonotonicMillis();
                if (engine->lastUpdateWake == 0 || now - engine->lastUpdateWake >= 30000) {
                    engine->lastUpdateWake = now;
                    lastPauseTime = now;
                    if (LOGS_ENABLED) DEBUG_D("account%d: engine update while sleeping: internal push", instanceNum);
                    delegate->onInternalPushReceived(instanceNum);
                }
            }
            NativeByteBuffer buffer(data, (uint32_t) length);
            delegate->onUnparsedMessageReceived(0, &buffer, ConnectionTypeGeneric, instanceNum);
            break;
        }
        case MTEventKindUpdatesReset:
            if (session.main) {
                session.skipNextUpdatesTooLong = (event.flags & MTUpdatesResetPending) == 0;
                if (LOGS_ENABLED) DEBUG_D("account%d: engine updates reset on dc%u (flags %u)", instanceNum, session.datacenterId, event.flags);
                if (currentUserId && delegate != nullptr) {
                    delegate->onSessionCreated(instanceNum);
                }
            }
            break;
        case MTEventKindTimeDifferenceUpdated: {
            auto difference = (int32_t) lround(event.value1);
            if (difference != timeDifference) {
                if (LOGS_ENABLED) DEBUG_D("account%d: engine time difference %d -> %d", instanceNum, timeDifference, difference);
                timeDifference = difference;
                saveConfig();
            }
            break;
        }
        case MTEventKindConnectionState: {
            bool homeKeyMaker = session.keyMaker && session.datacenterId == currentDatacenterId;
            if (!session.main && !homeKeyMaker) {
                break;
            }
            if (session.main && session.datacenterId == currentDatacenterId && !(event.flags & MTConnectionStateConnected)) {
                mainConnectionRtt.reset();
            }
            engine->mainStateFlags = event.flags;
            if (!engine->paused) {
                engineApplyConnectionState(event.flags);
            }
            break;
        }
        case MTEventKindPong:
            engineHeardFromServer(session);
            if (session.main && session.datacenterId == currentDatacenterId &&
                    (engine->mainStateFlags & MTConnectionStateConnected) && event.value1 > 0 &&
                    event.value1 <= std::numeric_limits<int32_t>::max() / 1000.0) {
                auto rtt = (int32_t) lround(event.value1 * 1000);
                mainConnectionRtt.receivedEnginePong(session.handle, session.datacenterId, rtt, getCurrentTimeMonotonicMillis());
                currentPingTimeLive = currentPingTimeLive == 0 ? rtt : (int32_t) ((int64_t(rtt) + currentPingTimeLive) / 2);
            }
            break;
        case MTEventKindNetworkUsage:
            if (delegate != nullptr) {
                if (event.integer2 > 0) {
                    delegate->onBytesSent((int32_t) event.integer2, currentNetworkType, instanceNum);
                }
                if (event.integer1 > 0) {
                    delegate->onBytesReceived((int32_t) event.integer1, currentNetworkType, instanceNum);
                }
            }
            break;
        case MTEventKindAuthKeyCreated: {
            engineHeardFromServer(session);
            if (!session.keyMaker && (event.flags & MTAuthKeyCreatedTemporary) != 0 && event.payloadLength() == 256) {
                session.madeTemporaryKey.assign(event.payloadData(), event.payloadData() + 256);
                session.madeTemporaryKeyExpiresAt = (int32_t) event.integer2;
                break;
            }
            if (!session.keyMaker || (event.flags & MTAuthKeyCreatedPermanent) == 0 || event.payloadLength() != 256) {
                break;
            }
            uint32_t datacenterId = session.datacenterId;
            Datacenter *datacenter = getDatacenterWithId(datacenterId);
            uint64_t makerHandle = session.handle;
            engine->keysByHandle.erase(makerHandle);
            engine->sessions.erase(sessionIter);
            EngineHost::getInstance()->destroySession(makerHandle);
            if (datacenter == nullptr || datacenter->hasPermanentAuthKey()) {
                break;
            }
            uint8_t hash[SHA_DIGEST_LENGTH];
            SHA1(event.payloadData(), 256, hash);
            datacenter->authKeyPerm = new ByteArray((uint8_t *) event.payloadData(), 256);
            datacenter->authKeyPermId = *((int64_t *) (hash + 12));
            engine->permanentKeysMadeAt[datacenterId] = getCurrentTimeMonotonicMillis();
            if (datacenterId == currentDatacenterId || engine->sessions.empty()) {
                timeDifference = (int32_t) lround(event.value1);
            }
            saveConfig();
            if (LOGS_ENABLED) DEBUG_D("account%d: engine made the permanent key 0x%" PRIx64 " of dc%u", instanceNum, datacenter->authKeyPermId, datacenterId);
            processRequestQueue(AllConnectionTypes, datacenterId);
            break;
        }
        case MTEventKindAddressResult: {
            auto index = (size_t) event.integer1;
            if (index >= session.addresses.size()) {
                break;
            }
            uint64_t keyClass = engineKeyClass(session.datacenterId, session.media);
            auto working = engine->workingAddresses.find(keyClass);
            if (event.code != 0) {
                if (working == engine->workingAddresses.end() || working->second != session.addresses[index]) {
                    engine->workingAddresses[keyClass] = session.addresses[index];
                    engineSaveTemporaryKeys();
                }
            } else if (working != engine->workingAddresses.end() && working->second == session.addresses[index]) {
                engine->workingAddresses.erase(working);
                engineSaveTemporaryKeys();
            }
            break;
        }
        case MTEventKindTemporaryKeyInUse: {
            session.temporaryKeyId = event.integer1;
            bool madeHere = (event.flags & 1) == 0;
            if (madeHere && session.madeTemporaryKey.size() == 256 && engineKeyId(session.madeTemporaryKey.data()) == event.integer1) {
                engineShareTemporaryKey(session, event.integer1, (int32_t) event.integer2, (int64_t) event.requestId);
                processRequestQueue(0, 0);
            }
            break;
        }
        case MTEventKindTemporaryKeyDropped: {
            for (auto iter = engine->temporaryKeys.begin(); iter != engine->temporaryKeys.end(); iter++) {
                if (iter->second.keyId == event.integer1) {
                    engine->temporaryKeys.erase(iter);
                    engineSaveTemporaryKeys();
                    break;
                }
            }
            break;
        }
        case MTEventKindSaltsUpdated: {
            session.salts = event.salts;
            auto shared = engine->temporaryKeys.find(engineKeyClass(session.datacenterId, session.media));
            if (shared != engine->temporaryKeys.end() && shared->second.keyId == session.temporaryKeyId) {
                shared->second.salts = event.salts;
                engineSaveTemporaryKeys();
            }
            break;
        }
        case MTEventKindAuthKeyCreationFailed:
            engineDropPendingKey(engine, session.handle);
            if (session.keyMaker) {
                Datacenter *datacenter = getDatacenterWithId(session.datacenterId);
                if (datacenter != nullptr && datacenter->isCdnDatacenter) {
                    engine->cdnKeys.erase((int32_t) session.datacenterId);
                }
            }
            if (LOGS_ENABLED) DEBUG_E("account%d: engine key exchange with dc%u failed: %s", instanceNum, session.datacenterId, event.text.c_str());
            break;
        case MTEventKindAuthorizationRequired:
        case MTEventKindSoftAuthReset:
            if (LOGS_ENABLED) DEBUG_D("account%d: engine dc%u kind %d %s", instanceNum, session.datacenterId, event.kind, event.text.c_str());
            break;
        case MTEventKindPermanentKeyInvalid: {
            uint32_t datacenterId = session.datacenterId;
            bool home = datacenterId == currentDatacenterId;
            auto &refused = engine->refusedPermanentKeys;
            if (std::find(refused.begin(), refused.end(), session.permanentKeyId) != refused.end()) {
                break;
            }
            refused.push_back(session.permanentKeyId);
            if (LOGS_ENABLED) DEBUG_E("account%d: engine: dc%u does not know permanent key 0x%" PRIx64 "%s", instanceNum, datacenterId, session.permanentKeyId, home && currentUserId ? ", logging out" : ", making a new one");
            if (home && currentUserId && delegate != nullptr) {
                delegate->onLogout(instanceNum);
                cleanUp(true, -1);
            } else {
                cleanUp(true, (int32_t) datacenterId);
            }
            break;
        }
        case MTEventKindAuthKeyInvalid:
        case MTEventKindTemporaryKeyRejected:
        case MTEventKindTemporaryKeyBindFailed:
            engineDropPendingKey(engine, session.handle);
        case MTEventKindConnectionDropped:
            if (LOGS_ENABLED) DEBUG_W("account%d: engine dc%u type 0x%x event %d code %d %s", instanceNum, session.datacenterId, session.connectionType, event.kind, event.code, event.text.c_str());
            break;
        default:
            break;
    }
}

void ConnectionsManager::onEngineRequestEvent(EngineSession &session, EngineEvent &event) {
    MTEngine *mtEngine = EngineHost::getInstance()->engine();
    auto mapped = engine->requests.find(event.requestId);
    if (mapped == engine->requests.end()) {
        if (event.kind == MTEventKindVerificationRequired || event.kind == MTEventKindRetryDecisionRequired) {
            mt_session_fail_request(mtEngine, session.handle, event.requestId, -2000, engineString("CANCELLED_REQUEST"));
        }
        return;
    }
    int32_t token = mapped->second;
    auto iter = runningRequests.begin();
    for (; iter != runningRequests.end(); iter++) {
        if (iter->get()->requestToken == token && iter->get()->engineRequestId == event.requestId) {
            break;
        }
    }
    if (iter == runningRequests.end()) {
        engine->requests.erase(mapped);
        return;
    }
    Request *request = iter->get();
    if (request->engineSession != session.handle) return;

    switch (event.kind) {
        case MTEventKindAcknowledged:
            request->onQuickAck();
            return;
        case MTEventKindRetryDecisionRequired: {
            uint32_t flags = request->requestFlags;
            bool retryServerErrors = (flags & RequestFlagFailOnServerErrors) == 0 || event.text.find("AUTH_RESTART") != std::string::npos;
            bool retry;
            if (event.code == 420) {
                retry = (retryServerErrors || (flags & RequestFlagFailOnServerErrorsExceptFloodWait) != 0) && (flags & RequestFlagIgnoreFloodWait) == 0 &&
                        event.text.find("STORY_SEND_FLOOD") == std::string::npos;
                if (retry && event.text.find("FLOOD_PREMIUM_WAIT_") != std::string::npos && delegate != nullptr) {
                    delegate->onPremiumFloodWait(instanceNum, token, (request->connectionType & ConnectionTypeUpload) != 0);
                }
            } else {
                retry = retryServerErrors;
            }
            if (LOGS_ENABLED) DEBUG_D("account%d: engine request %" PRIu64 " token %d %d %s: %s", instanceNum, event.requestId, token, event.code, event.text.c_str(), retry ? "retry" : "fail");
            if (retry && std::find(engine->retryingChained.begin(), engine->retryingChained.end(), event.requestId) == engine->retryingChained.end()) {
                engine->retryingChained.push_back(event.requestId);
            }
            mt_session_decide_retry(mtEngine, session.handle, event.requestId, (uint8_t) retry);
            return;
        }
        case MTEventKindVerificationRequired:
            if (event.code == MTVerificationKindRecaptcha && delegate != nullptr && request->captchaCheckGeneration < MAX_CAPTCHA_CHECKS) {
                request->awaitingIntegrityCheck = false;
                request->awaitingCaptchaCheck = true;
                request->captchaCheckGeneration++;
                if (LOGS_ENABLED) DEBUG_D("account%d: engine request %" PRIu64 " needs a captcha (%s), generation %d", instanceNum, event.requestId, event.text.c_str(), request->captchaCheckGeneration);
                delegate->onCaptchaCheck(instanceNum, token, request->captchaCheckGeneration, event.text, event.text2);
            } else {
                mt_session_fail_request(mtEngine, session.handle, event.requestId, 403, engineString(event.code == MTVerificationKindRecaptcha ? "RECAPTCHA_CHECK_FAILED" : "APNS_VERIFY_UNSUPPORTED"));
            }
            return;
        default:
            break;
    }

    engine->requests.erase(mapped);
    engine->retryingChained.erase(std::remove(engine->retryingChained.begin(), engine->retryingChained.end(), event.requestId), engine->retryingChained.end());
    if (engine->lastInvokeAfterRequest == event.requestId) {
        engine->lastInvokeAfterRequest = 0;
    }
    request->engineRequestId = 0;
    request->engineSession = 0;
    request->awaitingCaptchaCheck = false;

    Datacenter *datacenter = getDatacenterWithId(session.datacenterId);
    if (datacenter == nullptr) {
        return;
    }
    auto timeMessage = (int64_t) (event.value1 * 1000);

    std::unique_ptr<TLObject> result;
    NativeByteBuffer *data = nullptr;
    if (event.kind == MTEventKindCompleted) {
        size_t length = event.payloadLength();
        request->messageId = event.integer1;
        if (length >= 4) {
            data = new NativeByteBuffer((uint8_t *) event.payloadData(), (uint32_t) length);
            result.reset(TLdeserialize(request->rawRequest, (uint32_t) length, data));
        }
        if (LOGS_ENABLED) DEBUG_D("account%d: engine request %" PRIu64 " token %d completed, %u bytes%s", instanceNum, event.requestId, token, (uint32_t) length, result == nullptr ? " (unparsed)" : "");
    } else {
        if (LOGS_ENABLED) DEBUG_E("account%d: engine request %" PRIu64 " token %d - %s failed %d: %s", instanceNum, event.requestId, token, typeid(*request->rawRequest).name(), event.code, event.text.c_str());
        if (event.code == 500 && event.text == "TEMP_KEY_ROTATED") {
            request->minStartTime = 0;
            processRequestQueue(0, 0);
            return;
        }
        if (isEngineTerminalError(event.text)) {
            TL_error error;
            error.code = event.code;
            error.text = event.text;
            int32_t dcId = request->datacenterId != DEFAULT_DATACENTER_ID ? request->datacenterId : currentDatacenterId;
            request->onComplete(nullptr, &error, currentNetworkType, timeMessage, 0, dcId);
            request->completed = true;
            removeRequestFromGuid(token);
            runningRequests.erase(iter);
            processRequestQueue(0, 0);
            return;
        }
        if (event.code == 303) {
            uint32_t migrateTo = parseMigrateError(event.text);
            if (migrateTo != DEFAULT_DATACENTER_ID && acceptsMigrateError(session.datacenterId, migrateTo)) {
                moveToDatacenter(migrateTo);
                processRequestQueue(0, 0);
                return;
            }
        }
        auto error = new TL_rpc_error();
        error->error_code = event.code;
        error->error_message = event.text;
        result.reset(error);
    }

    uint32_t retryRequestsFromDatacenter = DEFAULT_DATACENTER_ID - 1;
    uint32_t retryRequestsConnections = 0;
    if (processRequestResult(request, result, datacenter, session.media, currentNetworkType, timeMessage, retryRequestsFromDatacenter, retryRequestsConnections)) {
        runningRequests.erase(iter);
    }
    result.reset();
    delete data;
    processRequestQueue(0, 0);
}
