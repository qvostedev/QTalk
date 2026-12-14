#pragma once

#include "protocol.h"
#include "reassembler.h"
#include "udp_socket.h"

#include <atomic>
#include <chrono>
#include <cstdint>
#include <functional>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace qtalk::screen {

uint64_t steadyNowUs();

class UdpVideoHost {
public:
    using PliCallback = std::function<void()>;

    UdpVideoHost() = default;
    ~UdpVideoHost();

    UdpVideoHost(const UdpVideoHost&) = delete;
    UdpVideoHost& operator=(const UdpVideoHost&) = delete;

    bool start(uint16_t bindPort = 0, PliCallback onPli = {});
    void stop();

    uint16_t port() const { return socket_.localPort(); }
    uint32_t viewerCount() const;
    uint32_t pliCount() const { return pliCount_.load(); }
    uint64_t consumeSentBytes() { return sentBytes_.exchange(0); }

    // Fragment frame + XOR FEC and send to all active viewers.
    // Returns number of viewers sent to.
    uint32_t sendFrame(
        const uint8_t* data,
        size_t len,
        uint16_t width,
        uint16_t height,
        bool isKeyframe,
        uint64_t timestampUs
    );

private:
    void controlLoop();
    void pruneStaleViewersLocked(uint64_t nowUs);

    UdpSocket socket_;
    PliCallback onPli_;
    std::atomic<bool> running_{false};
    std::thread controlThread_;

    mutable std::mutex viewersMutex_;
    std::map<Endpoint, uint64_t> viewers_; // endpoint -> lastSeenUs

    std::atomic<uint32_t> frameId_{1};
    std::atomic<uint32_t> pliCount_{0};
    std::atomic<uint64_t> sentBytes_{0};
};

class UdpVideoViewer {
public:
    using FrameCallback = std::function<void(AssembledFrame&&)>;

    UdpVideoViewer() = default;
    ~UdpVideoViewer();

    UdpVideoViewer(const UdpVideoViewer&) = delete;
    UdpVideoViewer& operator=(const UdpVideoViewer&) = delete;

    bool start(const std::string& hostIp, uint16_t hostPort, FrameCallback onFrame);
    void stop();

    void requestKeyframe();

    uint32_t rttMs() const { return rttMs_.load(); }
    uint32_t fecRecoveredCount() const { return fecRecoveredCount_.load(); }
    uint32_t droppedFramesCount() const { return droppedFramesCount_.load(); }
    uint32_t pliSentCount() const { return pliSentCount_.load(); }
    uint64_t consumeRecvBytes() { return recvBytes_.exchange(0); }

private:
    void recvLoop();
    void sendControl(PacketType type, uint64_t timestampUs = 0);

    UdpSocket socket_;
    Endpoint hostEndpoint_{};
    FrameCallback onFrame_;
    FrameReassembler reassembler_;

    std::atomic<bool> running_{false};
    std::thread recvThread_;

    std::atomic<uint64_t> lastPliUs_{0};
    std::atomic<uint32_t> rttMs_{0};
    std::atomic<uint32_t> fecRecoveredCount_{0};
    std::atomic<uint32_t> droppedFramesCount_{0};
    std::atomic<uint32_t> pliSentCount_{0};
    std::atomic<uint64_t> recvBytes_{0};
};

} // namespace qtalk::screen
