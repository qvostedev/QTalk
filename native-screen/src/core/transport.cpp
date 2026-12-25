#include "transport.h"
#include "fec.h"

#include <algorithm>
#include <cstring>

namespace qtalk::screen {

uint64_t steadyNowUs() {
    using namespace std::chrono;
    return static_cast<uint64_t>(
        duration_cast<microseconds>(steady_clock::now().time_since_epoch()).count()
    );
}

// ======================= UdpVideoHost =======================

UdpVideoHost::~UdpVideoHost() {
    stop();
}

bool UdpVideoHost::start(uint16_t bindPort, PliCallback onPli) {
    stop();
    if (!socket_.bindAny(bindPort)) return false;
    socket_.setRecvTimeoutMs(100);
    onPli_ = std::move(onPli);
    running_.store(true);
    controlThread_ = std::thread([this] { controlLoop(); });
    return true;
}

void UdpVideoHost::stop() {
    running_.store(false);
    socket_.close();
    if (controlThread_.joinable()) {
        controlThread_.join();
    }
    std::lock_guard<std::mutex> lock(viewersMutex_);
    viewers_.clear();
}

uint32_t UdpVideoHost::viewerCount() const {
    std::lock_guard<std::mutex> lock(viewersMutex_);
    return static_cast<uint32_t>(viewers_.size());
}

void UdpVideoHost::pruneStaleViewersLocked(uint64_t nowUs) {
    constexpr uint64_t VIEWER_TIMEOUT_US = 4'000'000ULL;
    for (auto it = viewers_.begin(); it != viewers_.end();) {
        if (nowUs > it->second && (nowUs - it->second) > VIEWER_TIMEOUT_US) {
            it = viewers_.erase(it);
        } else {
            ++it;
        }
    }
}

void UdpVideoHost::controlLoop() {
    uint8_t buf[256];
    while (running_.load()) {
        Endpoint src{};
        int n = socket_.recvFrom(buf, sizeof(buf), src);
        if (n <= 0) {
            std::lock_guard<std::mutex> lock(viewersMutex_);
            pruneStaleViewersLocked(steadyNowUs());
            continue;
        }
        PacketHeader hdr{};
        if (!decodeHeader(buf, static_cast<size_t>(n), hdr)) continue;

        const uint64_t nowUs = steadyNowUs();
        const auto ptype = static_cast<PacketType>(hdr.type);
        bool triggerPli = false;

        switch (ptype) {
            case PacketType::HELLO: {
                std::lock_guard<std::mutex> lock(viewersMutex_);
                viewers_[src] = nowUs;
                triggerPli = true;
                break;
            }
            case PacketType::KEEPALIVE: {
                std::lock_guard<std::mutex> lock(viewersMutex_);
                bool isNew = (viewers_.find(src) == viewers_.end());
                viewers_[src] = nowUs;
                if (isNew) triggerPli = true;
                break;
            }
            case PacketType::PLI: {
                std::lock_guard<std::mutex> lock(viewersMutex_);
                viewers_[src] = nowUs;
                triggerPli = true;
                break;
            }
            case PacketType::BYE: {
                std::lock_guard<std::mutex> lock(viewersMutex_);
                viewers_.erase(src);
                break;
            }
            case PacketType::PING: {
                PacketHeader pong{};
                pong.type = static_cast<uint8_t>(PacketType::PONG);
                pong.timestampUs = hdr.timestampUs;
                uint8_t out[QVS1_HEADER_SIZE];
                encodeHeader(pong, out);
                socket_.sendTo(out, sizeof(out), src);
                break;
            }
            default:
                break;
        }

        if (triggerPli) {
            pliCount_.fetch_add(1);
            if (onPli_) onPli_();
        }
    }
}

uint32_t UdpVideoHost::sendFrame(
    const uint8_t* data,
    size_t len,
    uint16_t width,
    uint16_t height,
    bool isKeyframe,
    uint64_t timestampUs
) {
    if (!running_.load() || !data || len == 0) return 0;

    std::vector<Endpoint> targets;
    {
        std::lock_guard<std::mutex> lock(viewersMutex_);
        pruneStaleViewersLocked(steadyNowUs());
        if (viewers_.empty()) return 0;
        targets.reserve(viewers_.size());
        for (const auto& [ep, _] : viewers_) {
            targets.push_back(ep);
        }
    }

    const uint32_t fid = frameId_.fetch_add(1);
    const size_t pktCountSz = (len + QVS1_MAX_PAYLOAD - 1) / QVS1_MAX_PAYLOAD;
    if (pktCountSz == 0 || pktCountSz > FrameReassembler::MAX_PACKETS_PER_FRAME) {
        return 0;
    }
    const uint16_t pktCount = static_cast<uint16_t>(pktCountSz);
    const uint8_t fecGroup = QVS1_DEFAULT_FEC_GROUP;
    const uint8_t flags = isKeyframe ? (FLAG_KEYFRAME | FLAG_SPS_PPS) : FLAG_NONE;

    uint8_t datagram[QVS1_MAX_DATAGRAM + 2];
    std::vector<const uint8_t*> groupPtrs;
    std::vector<size_t> groupLens;
    groupPtrs.reserve(fecGroup);
    groupLens.reserve(fecGroup);

    uint16_t groupIdx = 0;
    uint64_t bytesThisFrame = 0;

    for (uint16_t i = 0; i < pktCount; ++i) {
        const size_t off = static_cast<size_t>(i) * QVS1_MAX_PAYLOAD;
        const size_t chunkLen = std::min<size_t>(QVS1_MAX_PAYLOAD, len - off);

        PacketHeader hdr{};
        hdr.type = static_cast<uint8_t>(PacketType::VIDEO_DATA);
        hdr.flags = flags;
        hdr.fecGroupSize = fecGroup;
        hdr.frameId = fid;
        hdr.pktIdx = i;
        hdr.pktCount = pktCount;
        hdr.width = width;
        hdr.height = height;
        hdr.timestampUs = timestampUs;

        encodeHeader(hdr, datagram);
        std::memcpy(datagram + QVS1_HEADER_SIZE, data + off, chunkLen);
        const size_t dgramLen = QVS1_HEADER_SIZE + chunkLen;

        for (const auto& ep : targets) {
            int sent = socket_.sendTo(datagram, dgramLen, ep);
            if (sent > 0) bytesThisFrame += static_cast<uint64_t>(sent);
        }

        groupPtrs.push_back(data + off);
        groupLens.push_back(chunkLen);

        const bool groupFull = (groupPtrs.size() == fecGroup);
        const bool lastPacket = (i + 1 == pktCount);
        if ((groupFull || lastPacket) && groupPtrs.size() >= 2) {
            auto parity = XorFec::encodeParity(groupPtrs, groupLens);
            PacketHeader fecHdr = hdr;
            fecHdr.type = static_cast<uint8_t>(PacketType::VIDEO_FEC);
            fecHdr.pktIdx = groupIdx;
            encodeHeader(fecHdr, datagram);
            std::memcpy(datagram + QVS1_HEADER_SIZE, parity.data(), parity.size());
            const size_t fecLen = QVS1_HEADER_SIZE + parity.size();
            for (const auto& ep : targets) {
                int sent = socket_.sendTo(datagram, fecLen, ep);
                if (sent > 0) bytesThisFrame += static_cast<uint64_t>(sent);
            }
            groupPtrs.clear();
            groupLens.clear();
            groupIdx++;
        } else if (lastPacket) {
            groupPtrs.clear();
            groupLens.clear();
        }
    }

    sentBytes_.fetch_add(bytesThisFrame);
    return static_cast<uint32_t>(targets.size());
}

// ======================= UdpVideoViewer =======================

UdpVideoViewer::~UdpVideoViewer() {
    stop();
}

bool UdpVideoViewer::start(const std::string& hostIp, uint16_t hostPort, FrameCallback onFrame) {
    stop();
    if (!UdpSocket::resolveIpv4(hostIp, hostPort, hostEndpoint_)) return false;
    if (!socket_.bindAny(0)) return false;
    socket_.setRecvTimeoutMs(100);
    onFrame_ = std::move(onFrame);
    reassembler_.reset();
    running_.store(true);

    sendControl(PacketType::HELLO);
    sendControl(PacketType::PING, steadyNowUs());

    recvThread_ = std::thread([this] { recvLoop(); });
    return true;
}

void UdpVideoViewer::stop() {
    if (running_.exchange(false)) {
        sendControl(PacketType::BYE);
    }
    socket_.close();
    if (recvThread_.joinable()) {
        recvThread_.join();
    }
}

void UdpVideoViewer::requestKeyframe() {
    const uint64_t now = steadyNowUs();
    uint64_t prev = lastPliUs_.load();
    if (now > prev && (now - prev) < 400'000ULL) return; // Rate-limit PLI to max 2.5/s per viewer
    if (lastPliUs_.compare_exchange_strong(prev, now)) {
        sendControl(PacketType::PLI, now);
        pliSentCount_.fetch_add(1);
    }
}

void UdpVideoViewer::sendControl(PacketType type, uint64_t timestampUs) {
    PacketHeader hdr{};
    hdr.type = static_cast<uint8_t>(type);
    hdr.timestampUs = timestampUs;
    uint8_t buf[QVS1_HEADER_SIZE];
    encodeHeader(hdr, buf);
    socket_.sendTo(buf, sizeof(buf), hostEndpoint_);
}

void UdpVideoViewer::recvLoop() {
    uint8_t buf[QVS1_MAX_DATAGRAM + 64];
    uint64_t lastKeepaliveUs = steadyNowUs();
    uint64_t lastFrameUs = steadyNowUs();

    while (running_.load()) {
        const uint64_t now = steadyNowUs();
        if (now - lastKeepaliveUs >= 1'000'000ULL) {
            sendControl(PacketType::KEEPALIVE, now);
            sendControl(PacketType::PING, now);
            lastKeepaliveUs = now;
        }
        if (reassembler_.isWaitingForKeyframe() && (now - lastFrameUs) >= 500'000ULL) {
            requestKeyframe();
        }

        Endpoint src{};
        int n = socket_.recvFrom(buf, sizeof(buf), src);
        if (n <= 0) continue;
        recvBytes_.fetch_add(static_cast<uint64_t>(n));

        PacketHeader hdr{};
        if (!decodeHeader(buf, static_cast<size_t>(n), hdr)) continue;

        const auto ptype = static_cast<PacketType>(hdr.type);
        if (ptype == PacketType::PONG) {
            const uint64_t rttUs = steadyNowUs() - hdr.timestampUs;
            rttMs_.store(static_cast<uint32_t>(rttUs / 1000ULL));
            continue;
        }

        const uint8_t* payload = buf + QVS1_HEADER_SIZE;
        const size_t payloadLen = static_cast<size_t>(n) - QVS1_HEADER_SIZE;

        ReassembleResult res = reassembler_.feedPacket(hdr, payload, payloadLen);
        if (res.fecRecoveredPackets > 0) {
            fecRecoveredCount_.fetch_add(res.fecRecoveredPackets);
        }
        if (res.droppedFrames > 0) {
            droppedFramesCount_.fetch_add(res.droppedFrames);
        }
        if (res.requestPli) {
            requestKeyframe();
        }
        if (res.frame.has_value()) {
            lastFrameUs = steadyNowUs();
            if (onFrame_) {
                onFrame_(std::move(*res.frame));
            }
        }
    }
}

} // namespace qtalk::screen
