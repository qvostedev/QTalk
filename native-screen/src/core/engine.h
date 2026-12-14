#pragma once

#include "../../include/qtalk_screen.h"
#include "transport.h"

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace qtalk::screen {

struct CapturedFrame {
    const uint8_t* data = nullptr;
    int width = 0;
    int height = 0;
    int stride = 0;
    bool isRgbx = false; // true = RGBA/RGBX (R,G,B,A), false = BGRA/BGRX (B,G,R,A)
    bool yInverted = false;
};

struct EncodedPacket {
    std::vector<uint8_t> data;
    bool isKeyframe = false;
};

struct DecodedFrame {
    const uint8_t* bgra = nullptr;
    int width = 0;
    int height = 0;
    int stride = 0;
};

class IScreenCapture {
public:
    virtual ~IScreenCapture() = default;
    virtual bool init(uint32_t targetFps) = 0;
    virtual uint32_t width() const = 0;
    virtual uint32_t height() const = 0;
    virtual const char* name() const = 0;
    virtual bool captureFrame(CapturedFrame& out, int timeoutMs) = 0;
};

class IVideoEncoder {
public:
    virtual ~IVideoEncoder() = default;
    virtual bool init(uint32_t srcW, uint32_t srcH, uint32_t dstW, uint32_t dstH,
                      uint32_t fps, uint32_t bitrateKbps) = 0;
    virtual const char* name() const = 0;
    virtual bool encodeFrame(const CapturedFrame& frame, bool forceKeyframe, EncodedPacket& out) = 0;
};

class IVideoDecoder {
public:
    virtual ~IVideoDecoder() = default;
    virtual bool init() = 0;
    virtual const char* name() const = 0;
    virtual bool decode(const uint8_t* annexB, size_t len, DecodedFrame& out) = 0;
};

class INativeRenderer {
public:
    virtual ~INativeRenderer() = default;
    virtual bool attach(uintptr_t nativeHandle) = 0;
    virtual void detach() = 0;
    virtual bool isAttached() const = 0;
    virtual bool presentBgra(const uint8_t* bgra, int width, int height, int stride) = 0;
    virtual const char* name() const = 0;
};

// Platform factories (implemented in src/linux/ or src/win/)
std::unique_ptr<IScreenCapture> createPlatformCapture();
std::unique_ptr<IVideoEncoder> createPlatformEncoder();
std::unique_ptr<IVideoDecoder> createPlatformDecoder();
std::unique_ptr<INativeRenderer> createPlatformRenderer();

void computeScaledDimensions(uint32_t srcW, uint32_t srcH, uint32_t maxW, uint32_t& dstW, uint32_t& dstH);

// Reusable BGRA preview/fallback buffer that Kotlin can copy without per-frame allocation.
class LatestFrameBuffer {
public:
    void writeBgra(const uint8_t* src, int srcW, int srcH, int srcStride, bool isRgbx, bool yInverted, int maxWidth);
    bool copyIfNewer(uint64_t& lastSeq, uint8_t* dst, size_t dstCap, int& outW, int& outH) const;
    uint64_t sequence() const { return seq_.load(); }

private:
    mutable std::mutex mutex_;
    std::vector<uint8_t> data_;
    int width_ = 0;
    int height_ = 0;
    std::atomic<uint64_t> seq_{0};
};

class ScreenHostSession {
public:
    ScreenHostSession() = default;
    ~ScreenHostSession();

    bool start(uint32_t maxWidth = 1600, uint32_t targetFps = 60, uint32_t bitrateKbps = 6000);
    void stop();

    uint16_t port() const { return transport_.port(); }
    HostStats stats() const;
    bool copyPreviewFrame(uint64_t& lastSeq, uint8_t* dst, size_t dstCap, int& outW, int& outH) const {
        return preview_.copyIfNewer(lastSeq, dst, dstCap, outW, outH);
    }

private:
    void captureLoop();

    std::unique_ptr<IScreenCapture> capture_;
    std::unique_ptr<IVideoEncoder> encoder_;
    UdpVideoHost transport_;
    LatestFrameBuffer preview_;

    std::atomic<bool> running_{false};
    std::atomic<bool> forceKeyframe_{true};
    std::thread worker_;

    uint32_t dstW_ = 0;
    uint32_t dstH_ = 0;
    uint32_t targetFps_ = 60;
    std::atomic<uint32_t> encodedFps_{0};
    std::atomic<uint32_t> kbps_{0};
    std::string encoderName_;
    std::string captureName_;
};

class ScreenViewerSession {
public:
    ScreenViewerSession() = default;
    ~ScreenViewerSession();

    bool start(const std::string& hostIp, uint16_t hostPort);
    void stop();

    bool attachSurface(uintptr_t nativeHandle);
    void detachSurface();

    ViewerStats stats() const;
    bool copyLatestFrame(uint64_t& lastSeq, uint8_t* dst, size_t dstCap, int& outW, int& outH) const {
        return latestFrame_.copyIfNewer(lastSeq, dst, dstCap, outW, outH);
    }

private:
    void onEncodedFrame(AssembledFrame&& frame);
    void decodeLoop();

    std::unique_ptr<IVideoDecoder> decoder_;
    std::unique_ptr<INativeRenderer> renderer_;
    std::mutex renderMutex_;
    UdpVideoViewer transport_;
    LatestFrameBuffer latestFrame_;

    std::mutex queueMutex_;
    std::condition_variable queueCv_;
    std::deque<AssembledFrame> decodeQueue_;
    std::thread decodeThread_;

    std::atomic<bool> running_{false};
    std::atomic<uint32_t> width_{0};
    std::atomic<uint32_t> height_{0};
    std::atomic<uint32_t> decodedFramesWindow_{0};
    std::atomic<uint32_t> renderedFramesWindow_{0};
    std::atomic<uint32_t> decodedFps_{0};
    std::atomic<uint32_t> renderedFps_{0};
    std::atomic<uint32_t> kbps_{0};
    std::atomic<uint64_t> lastStatsUs_{0};
    std::atomic<uint64_t> lastDecodedUs_{0};
    std::string decoderName_;
    std::string renderName_;
};

} // namespace qtalk::screen
