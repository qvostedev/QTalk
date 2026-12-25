#include "engine.h"

#include <algorithm>
#include <chrono>
#include <cstring>

namespace qtalk::screen {

void computeScaledDimensions(uint32_t srcW, uint32_t srcH, uint32_t maxW, uint32_t& dstW, uint32_t& dstH) {
    if (srcW < 2 || srcH < 2) {
        dstW = 1280;
        dstH = 720;
        return;
    }
    double scale = (maxW > 0 && srcW > maxW) ? (static_cast<double>(maxW) / static_cast<double>(srcW)) : 1.0;
    dstW = std::max<uint32_t>(320, (static_cast<uint32_t>(srcW * scale) / 2u) * 2u);
    dstH = std::max<uint32_t>(180, (static_cast<uint32_t>(srcH * scale) / 2u) * 2u);
}

static void copyStringField(char* dst, size_t dstSize, const std::string& src) {
    if (!dst || dstSize == 0) return;
    size_t n = std::min(dstSize - 1, src.size());
    std::memcpy(dst, src.data(), n);
    dst[n] = '\0';
}

// ======================= LatestFrameBuffer =======================

void LatestFrameBuffer::writeBgra(
    const uint8_t* src,
    int srcW,
    int srcH,
    int srcStride,
    bool isRgbx,
    bool yInverted,
    int maxWidth
) {
    if (!src || srcW <= 0 || srcH <= 0 || srcStride < srcW * 4) return;
    uint32_t dstW = static_cast<uint32_t>(srcW);
    uint32_t dstH = static_cast<uint32_t>(srcH);
    if (maxWidth > 0 && srcW > maxWidth) {
        computeScaledDimensions(static_cast<uint32_t>(srcW), static_cast<uint32_t>(srcH),
                                static_cast<uint32_t>(maxWidth), dstW, dstH);
    }

    std::lock_guard<std::mutex> lock(mutex_);
    const size_t needed = static_cast<size_t>(dstW) * static_cast<size_t>(dstH) * 4u;
    if (data_.size() != needed) {
        data_.resize(needed);
    }
    width_ = static_cast<int>(dstW);
    height_ = static_cast<int>(dstH);

    if (static_cast<int>(dstW) == srcW && static_cast<int>(dstH) == srcH && !isRgbx && !yInverted) {
        for (int y = 0; y < srcH; ++y) {
            std::memcpy(data_.data() + static_cast<size_t>(y) * dstW * 4u,
                        src + static_cast<size_t>(y) * srcStride,
                        static_cast<size_t>(dstW) * 4u);
        }
    } else {
        // Fast nearest-neighbor downscale + optional RB swap & Y flip for compact preview.
        for (uint32_t dy = 0; dy < dstH; ++dy) {
            int sy = static_cast<int>((static_cast<uint64_t>(dy) * srcH) / dstH);
            if (yInverted) sy = (srcH - 1) - sy;
            const uint8_t* sRow = src + static_cast<size_t>(sy) * srcStride;
            uint8_t* dRow = data_.data() + static_cast<size_t>(dy) * dstW * 4u;
            for (uint32_t dx = 0; dx < dstW; ++dx) {
                int sx = static_cast<int>((static_cast<uint64_t>(dx) * srcW) / dstW);
                const uint8_t* sp = sRow + static_cast<size_t>(sx) * 4u;
                uint8_t* dp = dRow + static_cast<size_t>(dx) * 4u;
                if (isRgbx) {
                    dp[0] = sp[2]; // B
                    dp[1] = sp[1]; // G
                    dp[2] = sp[0]; // R
                    dp[3] = 255;
                } else {
                    dp[0] = sp[0];
                    dp[1] = sp[1];
                    dp[2] = sp[2];
                    dp[3] = 255;
                }
            }
        }
    }
    seq_.fetch_add(1, std::memory_order_release);
}

bool LatestFrameBuffer::copyIfNewer(
    uint64_t& lastSeq,
    uint8_t* dst,
    size_t dstCap,
    int& outW,
    int& outH
) const {
    const uint64_t cur = seq_.load(std::memory_order_acquire);
    if (cur == 0 || cur == lastSeq) return false;
    std::lock_guard<std::mutex> lock(mutex_);
    if (data_.empty() || data_.size() > dstCap) return false;
    std::memcpy(dst, data_.data(), data_.size());
    outW = width_;
    outH = height_;
    lastSeq = seq_.load(std::memory_order_acquire);
    return true;
}

// ======================= ScreenHostSession =======================

ScreenHostSession::~ScreenHostSession() {
    stop();
}

bool ScreenHostSession::start(uint32_t maxWidth, uint32_t targetFps, uint32_t bitrateKbps) {
    stop();
    targetFps_ = std::clamp<uint32_t>(targetFps, 15, 60);

    capture_ = createPlatformCapture();
    if (!capture_ || !capture_->init(targetFps_)) {
        stop();
        return false;
    }
    captureName_ = capture_->name();

    computeScaledDimensions(capture_->width(), capture_->height(), maxWidth, dstW_, dstH_);

    encoder_ = createPlatformEncoder();
    if (!encoder_ || !encoder_->init(capture_->width(), capture_->height(), dstW_, dstH_, targetFps_, bitrateKbps)) {
        stop();
        return false;
    }
    encoderName_ = encoder_->name();

    if (!transport_.start(0, [this] { forceKeyframe_.store(true, std::memory_order_release); })) {
        stop();
        return false;
    }

    forceKeyframe_.store(true);
    running_.store(true);
    worker_ = std::thread([this] { captureLoop(); });
    return true;
}

void ScreenHostSession::stop() {
    running_.store(false);
    if (worker_.joinable()) {
        worker_.join();
    }
    transport_.stop();
    encoder_.reset();
    capture_.reset();
    encodedFps_.store(0);
    kbps_.store(0);
}

HostStats ScreenHostSession::stats() const {
    HostStats s{};
    s.width = dstW_;
    s.height = dstH_;
    s.targetFps = targetFps_;
    s.encodedFps = encodedFps_.load();
    s.kbps = kbps_.load();
    s.viewerCount = transport_.viewerCount();
    s.pliCount = transport_.pliCount();
    copyStringField(s.encoderName, sizeof(s.encoderName), encoderName_);
    copyStringField(s.captureName, sizeof(s.captureName), captureName_);
    return s;
}

void ScreenHostSession::captureLoop() {
    const uint64_t frameIntervalUs = 1'000'000ULL / targetFps_;
    constexpr uint64_t kMinForcedKeyframeIntervalUs = 600'000ULL;
    uint64_t statsWindowStartUs = steadyNowUs();
    uint64_t lastPreviewUs = 0;
    uint64_t lastForcedKeyframeUs = 0;
    uint32_t framesInWindow = 0;
    EncodedPacket pkt;

    while (running_.load()) {
        const uint64_t loopStartUs = steadyNowUs();
        CapturedFrame cf{};
        if (!capture_->captureFrame(cf, 35)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(2));
            continue;
        }

        // Update compact local preview at ~15 FPS (640px wide, ~13 MB/s max).
        if (loopStartUs - lastPreviewUs >= 66'000ULL) {
            preview_.writeBgra(cf.data, cf.width, cf.height, cf.stride, cf.isRgbx, cf.yInverted, 640);
            lastPreviewUs = loopStartUs;
        }

        // Only burn encode CPU/GPU cycles if at least one viewer is connected.
        if (transport_.viewerCount() > 0) {
            bool wantKey = false;
            if (forceKeyframe_.load(std::memory_order_acquire) &&
                (lastForcedKeyframeUs == 0 || loopStartUs - lastForcedKeyframeUs >= kMinForcedKeyframeIntervalUs)) {
                wantKey = forceKeyframe_.exchange(false, std::memory_order_acq_rel);
                if (wantKey) lastForcedKeyframeUs = loopStartUs;
            }
            pkt.data.clear();
            pkt.isKeyframe = false;
            if (encoder_->encodeFrame(cf, wantKey, pkt) && !pkt.data.empty()) {
                transport_.sendFrame(
                    pkt.data.data(),
                    pkt.data.size(),
                    static_cast<uint16_t>(dstW_),
                    static_cast<uint16_t>(dstH_),
                    pkt.isKeyframe,
                    loopStartUs
                );
                framesInWindow++;
            }
        }

        const uint64_t nowUs = steadyNowUs();
        if (nowUs - statsWindowStartUs >= 1'000'000ULL) {
            const double sec = static_cast<double>(nowUs - statsWindowStartUs) / 1'000'000.0;
            encodedFps_.store(static_cast<uint32_t>(framesInWindow / sec));
            const uint64_t bytes = transport_.consumeSentBytes();
            kbps_.store(static_cast<uint32_t>((bytes * 8.0) / (sec * 1000.0)));
            framesInWindow = 0;
            statsWindowStartUs = nowUs;
        }

        const uint64_t elapsedUs = steadyNowUs() - loopStartUs;
        if (elapsedUs < frameIntervalUs) {
            std::this_thread::sleep_for(std::chrono::microseconds(frameIntervalUs - elapsedUs));
        }
    }

    // Release encoder/capture on the same thread that drove them (avoids CUDA/NVENC cuCtxPushCurrent hangs on shutdown).
    encoder_.reset();
    capture_.reset();
}

// ======================= ScreenViewerSession =======================

ScreenViewerSession::~ScreenViewerSession() {
    stop();
}

bool ScreenViewerSession::start(const std::string& hostIp, uint16_t hostPort) {
    stop();
    decoder_ = createPlatformDecoder();
    if (!decoder_ || !decoder_->init()) {
        stop();
        return false;
    }
    decoderName_ = decoder_->name();

    renderer_ = createPlatformRenderer();
    if (renderer_) {
        renderName_ = renderer_->name();
    }

    lastStatsUs_.store(steadyNowUs());
    lastDecodedUs_.store(steadyNowUs());
    running_.store(true);
    decodeThread_ = std::thread([this] { decodeLoop(); });

    if (!transport_.start(hostIp, hostPort, [this](AssembledFrame&& frame) {
            onEncodedFrame(std::move(frame));
        })) {
        stop();
        return false;
    }
    return true;
}

void ScreenViewerSession::stop() {
    running_.store(false);
    transport_.stop();
    {
        std::lock_guard<std::mutex> lock(queueMutex_);
        decodeQueue_.clear();
    }
    queueCv_.notify_all();
    if (decodeThread_.joinable()) {
        decodeThread_.join();
    }
    {
        std::lock_guard<std::mutex> lock(renderMutex_);
        if (renderer_) renderer_->detach();
        renderer_.reset();
    }
    decoder_.reset();
    decodedFps_.store(0);
    renderedFps_.store(0);
    kbps_.store(0);
}

bool ScreenViewerSession::attachSurface(uintptr_t nativeHandle) {
    std::lock_guard<std::mutex> lock(renderMutex_);
    if (!renderer_) return false;
    bool ok = renderer_->attach(nativeHandle);
    if (ok) renderName_ = renderer_->name();
    return ok;
}

void ScreenViewerSession::detachSurface() {
    std::lock_guard<std::mutex> lock(renderMutex_);
    if (renderer_) renderer_->detach();
}

void ScreenViewerSession::onEncodedFrame(AssembledFrame&& frame) {
    if (!running_.load()) return;
    bool needPli = false;
    {
        std::lock_guard<std::mutex> lock(queueMutex_);
        if (frame.isKeyframe) {
            // Fresh keyframe supersedes any queued stale frames -> zero latency buildup!
            decodeQueue_.clear();
            decodeQueue_.push_back(std::move(frame));
        } else if (decodeQueue_.size() >= 3) {
            // Decoder fell behind -> drop backlog and ask host for a fresh keyframe.
            decodeQueue_.clear();
            needPli = true;
        } else {
            decodeQueue_.push_back(std::move(frame));
        }
    }
    queueCv_.notify_one();
    if (needPli) {
        transport_.requestKeyframe();
    }
}

void ScreenViewerSession::decodeLoop() {
    while (running_.load()) {
        AssembledFrame frame;
        {
            std::unique_lock<std::mutex> lock(queueMutex_);
            queueCv_.wait_for(lock, std::chrono::milliseconds(50), [this] {
                return !running_.load() || !decodeQueue_.empty();
            });
            if (!running_.load()) break;
            if (decodeQueue_.empty()) continue;
            frame = std::move(decodeQueue_.front());
            decodeQueue_.pop_front();
        }

        if (!decoder_) continue;
        DecodedFrame df{};
        if (!decoder_->decode(frame.data.data(), frame.data.size(), df) || !df.bgra) {
            transport_.requestKeyframe();
            continue;
        }

        const int outW = (frame.width > 0 && frame.width <= df.width) ? static_cast<int>(frame.width) : df.width;
        const int outH = (frame.height > 0 && frame.height <= df.height) ? static_cast<int>(frame.height) : df.height;

        width_.store(static_cast<uint32_t>(outW));
        height_.store(static_cast<uint32_t>(outH));
        decodedFramesWindow_.fetch_add(1);
        const uint64_t nowUs = steadyNowUs();
        lastDecodedUs_.store(nowUs);

        bool presentedNative = false;
        {
            std::lock_guard<std::mutex> lock(renderMutex_);
            if (renderer_ && renderer_->isAttached()) {
                presentedNative = renderer_->presentBgra(df.bgra, outW, outH, df.stride);
                if (presentedNative) {
                    renderedFramesWindow_.fetch_add(1);
                }
            }
        }

        if (!presentedNative) {
            latestFrame_.writeBgra(df.bgra, outW, outH, df.stride, false, false, 0);
            renderedFramesWindow_.fetch_add(1);
        }

        uint64_t prevStats = lastStatsUs_.load();
        if (nowUs - prevStats >= 1'000'000ULL && lastStatsUs_.compare_exchange_strong(prevStats, nowUs)) {
            const double sec = static_cast<double>(nowUs - prevStats) / 1'000'000.0;
            decodedFps_.store(static_cast<uint32_t>(decodedFramesWindow_.exchange(0) / sec));
            renderedFps_.store(static_cast<uint32_t>(renderedFramesWindow_.exchange(0) / sec));
            const uint64_t bytes = transport_.consumeRecvBytes();
            kbps_.store(static_cast<uint32_t>((bytes * 8.0) / (sec * 1000.0)));
        }
    }
}

ViewerStats ScreenViewerSession::stats() const {
    ViewerStats s{};
    s.width = width_.load();
    s.height = height_.load();
    s.decodedFps = decodedFps_.load();
    s.renderedFps = renderedFps_.load();
    s.kbps = kbps_.load();
    s.packetLossCount = transport_.droppedFramesCount();
    s.fecRecoveredCount = transport_.fecRecoveredCount();
    s.pliSentCount = transport_.pliSentCount();
    s.rttMs = transport_.rttMs();
    const uint64_t nowUs = steadyNowUs();
    const uint64_t lastUs = lastDecodedUs_.load();
    s.stalledMs = (nowUs > lastUs) ? static_cast<uint32_t>((nowUs - lastUs) / 1000ULL) : 0u;
    copyStringField(s.decoderName, sizeof(s.decoderName), decoderName_);
    copyStringField(s.renderName, sizeof(s.renderName), renderName_);
    return s;
}

} // namespace qtalk::screen
