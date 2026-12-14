#pragma once

#include <cstdint>
#include <string>

namespace qtalk::screen {

struct Endpoint {
    uint32_t ipv4 = 0; // Network byte order
    uint16_t port = 0; // Host byte order

    bool operator==(const Endpoint& other) const {
        return ipv4 == other.ipv4 && port == other.port;
    }
    bool operator<(const Endpoint& other) const {
        return ipv4 < other.ipv4 || (ipv4 == other.ipv4 && port < other.port);
    }
    std::string toString() const;
};

class UdpSocket {
public:
    UdpSocket();
    ~UdpSocket();

    UdpSocket(const UdpSocket&) = delete;
    UdpSocket& operator=(const UdpSocket&) = delete;

    bool bindAny(uint16_t port = 0);
    void close();
    bool isOpen() const;
    uint16_t localPort() const { return localPort_; }

    bool setRecvTimeoutMs(int timeoutMs);
    bool setBufferSizes(int sendBytes, int recvBytes);

    int sendTo(const uint8_t* data, size_t len, const Endpoint& dst) const;
    // Returns bytes received (>0), 0 on timeout, -1 on error/closed.
    int recvFrom(uint8_t* buf, size_t maxLen, Endpoint& src) const;

    static bool resolveIpv4(const std::string& host, uint16_t port, Endpoint& out);

private:
#ifdef _WIN32
    uintptr_t fd_ = ~static_cast<uintptr_t>(0);
#else
    int fd_ = -1;
#endif
    uint16_t localPort_ = 0;
};

} // namespace qtalk::screen
