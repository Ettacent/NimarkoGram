/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of tgnet library v. 1.1
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2015-2018.
 */

#ifndef DATACENTER_H
#define DATACENTER_H

#include <stdint.h>
#include <vector>
#include "Defines.h"

class NativeByteBuffer;
class TL_help_configSimple;
class ByteArray;

class Datacenter {

public:
    Datacenter(int32_t instance, uint32_t id);
    Datacenter(int32_t instance, NativeByteBuffer *data);
    uint32_t getDatacenterId();
    void addAddressAndPort(std::string address, uint32_t port, uint32_t flags, std::string secret);
    void replaceAddresses(std::vector<TcpAddress> &newAddresses, uint32_t flags);
    void serializeToStream(NativeByteBuffer *stream);
    void clearAuthKey();
    bool hasPermanentAuthKey();
    int64_t getPermanentAuthKeyId();
    bool isExportingAuthorization();
    bool hasMediaAddress();

private:
    int32_t instanceNum;
    uint32_t datacenterId;
    bool authorized = false;

    std::vector<TcpAddress> addressesIpv4;
    std::vector<TcpAddress> addressesIpv6;
    std::vector<TcpAddress> addressesIpv4Download;
    std::vector<TcpAddress> addressesIpv6Download;
    std::vector<TcpAddress> addressesIpv4Temp;
    ByteArray *authKeyPerm = nullptr;
    int64_t authKeyPermId = 0;
    bool isCdnDatacenter = false;

    const uint32_t configVersion = 13;

    bool exportingAuthorization = false;
    uint32_t exportAuthorizationFailures = 0;
    int64_t nextExportAuthorizationTime = 0;
    void exportAuthorization();
    void onExportAuthorizationFailed();
    void resetExportAuthorizationPause();
    uint32_t authorizationGeneration = 0;
    void onLoggedOut();

    static TL_help_configSimple *decodeSimpleConfig(NativeByteBuffer *buffer);

    friend class ConnectionsManager;
};

#endif
