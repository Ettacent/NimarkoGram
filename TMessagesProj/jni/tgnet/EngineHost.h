/*
 * This is the source code of tgnet library v. 1.1
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 */

#ifndef ENGINEHOST_H
#define ENGINEHOST_H

#include <cstdint>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>
#include "mtproto_engine/mtproto_engine.h"
#include "ProxyCheckInfo.h"

class Config;


struct EngineEvent {
    int32_t kind = 0;
    uint64_t requestId = 0;
    int32_t code = 0;
    uint32_t flags = 0;
    std::string text;
    std::string text2;
    MTBuffer *payload = nullptr;
    double value1 = 0;
    double value2 = 0;
    int64_t integer1 = 0;
    int64_t integer2 = 0;
    std::vector<MTSaltEntry> salts;

    ~EngineEvent();
    const uint8_t *payloadData() const;
    size_t payloadLength() const;
};

class EngineHost {

public:
    static EngineHost *getInstance();

    MTEngine *engine() { return mtEngine; }
    uint64_t createSession(int32_t instanceNum, const MTSessionSetup &setup);
    void destroySession(uint64_t session);
    uint64_t nextRequestId();
    void setNetwork(bool available, int32_t type);

private:
    EngineHost();
    static void onEvent(void *context, MTSessionHandle session, const MTEvent *event);
    static void onLog(void *context, int32_t level, MTString message);

    MTEngine *mtEngine = nullptr;
    std::recursive_mutex mutex;
    std::unordered_map<uint64_t, int32_t> owners;
    bool networkKnown = false;
    bool networkAvailable = false;
    int32_t networkType = -1;
};

struct EngineTemporaryKey {
    std::vector<uint8_t> key;
    int64_t keyId = 0;
    int32_t expiresAt = 0;
    int64_t boundTo = 0;
    std::vector<MTSaltEntry> salts;
};

struct EngineSession {
    uint64_t handle = 0;
    uint32_t datacenterId = 0;
    uint32_t connectionType = 0;
    bool main = false;
    bool media = false;
    bool keyMaker = false;
    int64_t permanentKeyId = 0;
    bool skipNextUpdatesTooLong = false;
    bool paused = false;
    int64_t temporaryKeyId = 0;
    std::vector<uint8_t> madeTemporaryKey;
    int32_t madeTemporaryKeyExpiresAt = 0;
    std::vector<MTSaltEntry> salts;
    std::vector<std::string> addresses;
};

struct EngineProxyCheck {
    std::unique_ptr<ProxyCheckInfo> info;
    uint64_t requestId = 0;
    int64_t startTime = 0;
};

struct EngineState {
    std::map<uint64_t, EngineSession> sessions;
    std::map<uint64_t, uint64_t> keysByHandle;
    std::map<uint64_t, int32_t> requests;
    uint64_t lastInvokeAfterRequest = 0;
    uint64_t lastInvokeAfterSession = 0;
    std::map<uint64_t, std::string> workingAddresses;
    std::map<uint64_t, EngineTemporaryKey> temporaryKeys;
    std::map<uint64_t, std::pair<int64_t, uint64_t>> temporaryKeysPending;
    std::vector<uint64_t> retryingChained;
    std::map<uint64_t, EngineProxyCheck> proxyChecks;
    std::map<int32_t, std::string> cdnKeys;
    bool loadingCdnKeys = false;
    int64_t lastCdnKeysRequest = 0;
    Config *temporaryKeysFile = nullptr;
    std::vector<int64_t> refusedPermanentKeys;
    bool online = true;
    bool paused = false;
    std::map<uint32_t, int64_t> permanentKeysMadeAt;
    int64_t connectingSince = 0;
    int64_t mainStateFlags = -1;
    int64_t lastUpdateWake = 0;
};

#endif
