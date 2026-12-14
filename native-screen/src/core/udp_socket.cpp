#include "udp_socket.h"

#include <cstring>
#include <sstream>

#ifdef _WIN32
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <winsock2.h>
#include <ws2tcpip.h>
#else
#include <arpa/inet.h>
#include <cerrno>
#include <netdb.h>
#include <netinet/in.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>
#endif

namespace qtalk::screen {

namespace {
#ifdef _WIN32
struct WinsockInit {
    WinsockInit() {
        WSADATA wsa{};
        WSAStartup(MAKEWORD(2, 2), &wsa);
    }
};
void ensureWinsock() {
    static WinsockInit init;
    (void)init;
}
#endif
} // namespace

std::string Endpoint::toString() const {
    char ipBuf[INET_ADDRSTRLEN] = {};
    in_addr addr{};
    addr.s_addr = ipv4;
    inet_ntop(AF_INET, &addr, ipBuf, sizeof(ipBuf));
    std::ostringstream oss;
    oss << ipBuf << ":" << port;
    return oss.str();
}

UdpSocket::UdpSocket() {
#ifdef _WIN32
    ensureWinsock();
#endif
}

UdpSocket::~UdpSocket() {
    close();
}

bool UdpSocket::isOpen() const {
#ifdef _WIN32
    return fd_ != static_cast<uintptr_t>(INVALID_SOCKET);
#else
    return fd_ >= 0;
#endif
}

bool UdpSocket::bindAny(uint16_t port) {
    close();
#ifdef _WIN32
    SOCKET s = ::socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (s == INVALID_SOCKET) return false;
    fd_ = static_cast<uintptr_t>(s);
#else
    int s = ::socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (s < 0) return false;
    fd_ = s;
#endif

    setBufferSizes(2 * 1024 * 1024, 2 * 1024 * 1024);

    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = htons(port);

#ifdef _WIN32
    if (::bind(static_cast<SOCKET>(fd_), reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) == SOCKET_ERROR) {
        close();
        return false;
    }
    int addrLen = sizeof(addr);
    if (::getsockname(static_cast<SOCKET>(fd_), reinterpret_cast<sockaddr*>(&addr), &addrLen) == 0) {
        localPort_ = ntohs(addr.sin_port);
    }
#else
    if (::bind(fd_, reinterpret_cast<sockaddr*>(&addr), sizeof(addr)) < 0) {
        close();
        return false;
    }
    socklen_t addrLen = sizeof(addr);
    if (::getsockname(fd_, reinterpret_cast<sockaddr*>(&addr), &addrLen) == 0) {
        localPort_ = ntohs(addr.sin_port);
    }
#endif
    return true;
}

void UdpSocket::close() {
    if (!isOpen()) return;
#ifdef _WIN32
    ::closesocket(static_cast<SOCKET>(fd_));
    fd_ = static_cast<uintptr_t>(INVALID_SOCKET);
#else
    ::close(fd_);
    fd_ = -1;
#endif
    localPort_ = 0;
}

bool UdpSocket::setRecvTimeoutMs(int timeoutMs) {
    if (!isOpen()) return false;
#ifdef _WIN32
    DWORD tv = static_cast<DWORD>(timeoutMs);
    return ::setsockopt(static_cast<SOCKET>(fd_), SOL_SOCKET, SO_RCVTIMEO,
                        reinterpret_cast<const char*>(&tv), sizeof(tv)) == 0;
#else
    timeval tv{};
    tv.tv_sec = timeoutMs / 1000;
    tv.tv_usec = (timeoutMs % 1000) * 1000;
    return ::setsockopt(fd_, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv)) == 0;
#endif
}

bool UdpSocket::setBufferSizes(int sendBytes, int recvBytes) {
    if (!isOpen()) return false;
#ifdef _WIN32
    ::setsockopt(static_cast<SOCKET>(fd_), SOL_SOCKET, SO_SNDBUF,
                 reinterpret_cast<const char*>(&sendBytes), sizeof(sendBytes));
    ::setsockopt(static_cast<SOCKET>(fd_), SOL_SOCKET, SO_RCVBUF,
                 reinterpret_cast<const char*>(&recvBytes), sizeof(recvBytes));
#else
    ::setsockopt(fd_, SOL_SOCKET, SO_SNDBUF, &sendBytes, sizeof(sendBytes));
    ::setsockopt(fd_, SOL_SOCKET, SO_RCVBUF, &recvBytes, sizeof(recvBytes));
#endif
    return true;
}

int UdpSocket::sendTo(const uint8_t* data, size_t len, const Endpoint& dst) const {
    if (!isOpen()) return -1;
    sockaddr_in addr{};
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = dst.ipv4;
    addr.sin_port = htons(dst.port);
#ifdef _WIN32
    int sent = ::sendto(static_cast<SOCKET>(fd_), reinterpret_cast<const char*>(data),
                        static_cast<int>(len), 0, reinterpret_cast<const sockaddr*>(&addr), sizeof(addr));
    return sent == SOCKET_ERROR ? -1 : sent;
#else
    ssize_t sent = ::sendto(fd_, data, len, 0, reinterpret_cast<const sockaddr*>(&addr), sizeof(addr));
    return sent < 0 ? -1 : static_cast<int>(sent);
#endif
}

int UdpSocket::recvFrom(uint8_t* buf, size_t maxLen, Endpoint& src) const {
    if (!isOpen()) return -1;
    sockaddr_in addr{};
#ifdef _WIN32
    int addrLen = sizeof(addr);
    int recvd = ::recvfrom(static_cast<SOCKET>(fd_), reinterpret_cast<char*>(buf),
                           static_cast<int>(maxLen), 0, reinterpret_cast<sockaddr*>(&addr), &addrLen);
    if (recvd == SOCKET_ERROR) {
        int err = WSAGetLastError();
        if (err == WSAETIMEDOUT || err == WSAEWOULDBLOCK || err == WSAECONNRESET) return 0;
        return -1;
    }
#else
    socklen_t addrLen = sizeof(addr);
    ssize_t recvd = ::recvfrom(fd_, buf, maxLen, 0, reinterpret_cast<sockaddr*>(&addr), &addrLen);
    if (recvd < 0) {
        if (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) return 0;
        return -1;
    }
#endif
    src.ipv4 = addr.sin_addr.s_addr;
    src.port = ntohs(addr.sin_port);
    return static_cast<int>(recvd);
}

bool UdpSocket::resolveIpv4(const std::string& host, uint16_t port, Endpoint& out) {
#ifdef _WIN32
    ensureWinsock();
#endif
    in_addr addr{};
    if (inet_pton(AF_INET, host.c_str(), &addr) == 1) {
        out.ipv4 = addr.s_addr;
        out.port = port;
        return true;
    }
    addrinfo hints{};
    hints.ai_family = AF_INET;
    hints.ai_socktype = SOCK_DGRAM;
    addrinfo* res = nullptr;
    if (::getaddrinfo(host.c_str(), nullptr, &hints, &res) != 0 || !res) {
        return false;
    }
    auto* sin = reinterpret_cast<sockaddr_in*>(res->ai_addr);
    out.ipv4 = sin->sin_addr.s_addr;
    out.port = port;
    ::freeaddrinfo(res);
    return true;
}

} // namespace qtalk::screen
