#include "../core/engine.h"

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/imgutils.h>
#include <libavutil/opt.h>
#include <libswscale/swscale.h>
}

#include <cstring>
#include <memory>
#include <string>
#include <vector>

namespace qtalk::screen {

namespace {

// ======================= In-process libavcodec H.264 Encoder =======================

class LibavH264Encoder final : public IVideoEncoder {
public:
    ~LibavH264Encoder() override { cleanup(); }

    bool init(uint32_t srcW, uint32_t srcH, uint32_t dstW, uint32_t dstH,
              uint32_t fps, uint32_t bitrateKbps) override {
        cleanup();
        dstW_ = static_cast<int>(dstW);
        dstH_ = static_cast<int>(dstH);
        (void)srcW;
        (void)srcH;

        const char* candidates[] = {"h264_nvenc", "libx264", "libopenh264"};
        for (const char* cname : candidates) {
            if (tryOpenEncoder(cname, dstW_, dstH_, static_cast<int>(fps), bitrateKbps)) {
                encoderName_ = cname;
                return true;
            }
        }
        return false;
    }

    const char* name() const override { return encoderName_.c_str(); }

    bool encodeFrame(const CapturedFrame& cf, bool forceKeyframe, EncodedPacket& out) override {
        if (!ctx_ || !yuvFrame_ || !pkt_ || !cf.data) return false;

        const AVPixelFormat srcFmt = cf.isRgbx ? AV_PIX_FMT_RGBA : AV_PIX_FMT_BGRA;
        if (!sws_ || swsSrcW_ != cf.width || swsSrcH_ != cf.height || swsSrcFmt_ != srcFmt) {
            if (sws_) sws_freeContext(sws_);
            sws_ = sws_getContext(
                cf.width, cf.height, srcFmt,
                dstW_, dstH_, AV_PIX_FMT_YUV420P,
                SWS_FAST_BILINEAR, nullptr, nullptr, nullptr
            );
            swsSrcW_ = cf.width;
            swsSrcH_ = cf.height;
            swsSrcFmt_ = srcFmt;
        }
        if (!sws_) return false;

        if (av_frame_make_writable(yuvFrame_) < 0) return false;

        const uint8_t* srcSlice[1];
        int srcStride[1];
        if (cf.yInverted) {
            srcSlice[0] = cf.data + static_cast<size_t>(cf.height - 1) * static_cast<size_t>(cf.stride);
            srcStride[0] = -cf.stride;
        } else {
            srcSlice[0] = cf.data;
            srcStride[0] = cf.stride;
        }

        sws_scale(sws_, srcSlice, srcStride, 0, cf.height, yuvFrame_->data, yuvFrame_->linesize);

        yuvFrame_->pts = pts_++;
        if (forceKeyframe) {
            yuvFrame_->pict_type = AV_PICTURE_TYPE_I;
            yuvFrame_->flags |= AV_FRAME_FLAG_KEY;
        } else {
            yuvFrame_->pict_type = AV_PICTURE_TYPE_NONE;
            yuvFrame_->flags &= ~AV_FRAME_FLAG_KEY;
        }

        if (avcodec_send_frame(ctx_, yuvFrame_) < 0) return false;

        out.data.clear();
        out.isKeyframe = false;
        while (true) {
            int ret = avcodec_receive_packet(ctx_, pkt_);
            if (ret == AVERROR(EAGAIN) || ret == AVERROR_EOF) break;
            if (ret < 0) return false;

            const bool isKey = (pkt_->flags & AV_PKT_FLAG_KEY) != 0;
            if (isKey) {
                out.isKeyframe = true;
                // Ensure SPS/PPS extradata is prepended if encoder did not emit it inline.
                if (ctx_->extradata && ctx_->extradata_size > 0 && !startsWithSps(pkt_->data, pkt_->size)) {
                    out.data.insert(out.data.end(), ctx_->extradata, ctx_->extradata + ctx_->extradata_size);
                }
            }
            out.data.insert(out.data.end(), pkt_->data, pkt_->data + pkt_->size);
            av_packet_unref(pkt_);
        }
        return !out.data.empty();
    }

private:
    static bool startsWithSps(const uint8_t* p, int len) {
        for (int i = 0; i + 4 < len && i < 32; ++i) {
            if (p[i] == 0 && p[i + 1] == 0) {
                int nalIdx = -1;
                if (p[i + 2] == 1) nalIdx = i + 3;
                else if (p[i + 2] == 0 && p[i + 3] == 1) nalIdx = i + 4;
                if (nalIdx >= 0 && nalIdx < len && (p[nalIdx] & 0x1F) == 7) return true;
            }
        }
        return false;
    }

    bool tryOpenEncoder(const char* cname, int w, int h, int fps, uint32_t bitrateKbps) {
        const AVCodec* codec = avcodec_find_encoder_by_name(cname);
        if (!codec) return false;

        AVCodecContext* ctx = avcodec_alloc_context3(codec);
        if (!ctx) return false;

        ctx->width = w;
        ctx->height = h;
        ctx->time_base = AVRational{1, fps};
        ctx->framerate = AVRational{fps, 1};
        ctx->pix_fmt = AV_PIX_FMT_YUV420P;
        ctx->bit_rate = static_cast<int64_t>(bitrateKbps) * 1000LL;
        ctx->rc_max_rate = static_cast<int64_t>(bitrateKbps) * 1200LL;
        ctx->rc_buffer_size = static_cast<int>(bitrateKbps * 250u);
        ctx->gop_size = fps * 2; // Keyframes also forced immediately on PLI
        ctx->max_b_frames = 0;
        ctx->flags |= AV_CODEC_FLAG_LOW_DELAY;

        AVDictionary* opts = nullptr;
        if (std::strcmp(cname, "h264_nvenc") == 0) {
            av_dict_set(&opts, "preset", "p1", 0);
            av_dict_set(&opts, "tune", "ull", 0);
            av_dict_set(&opts, "rc", "cbr", 0);
            av_dict_set(&opts, "zerolatency", "1", 0);
            av_dict_set(&opts, "forced-idr", "1", 0);
            av_dict_set(&opts, "repeat-headers", "1", 0);
        } else if (std::strcmp(cname, "libx264") == 0) {
            av_dict_set(&opts, "preset", "ultrafast", 0);
            av_dict_set(&opts, "tune", "zerolatency", 0);
            av_dict_set(&opts, "x264-params", "repeat-headers=1:sliced-threads=1:scenecut=0", 0);
        }

        int ret = avcodec_open2(ctx, codec, &opts);
        av_dict_free(&opts);
        if (ret < 0) {
            avcodec_free_context(&ctx);
            return false;
        }

        AVFrame* frame = av_frame_alloc();
        frame->format = ctx->pix_fmt;
        frame->width = w;
        frame->height = h;
        if (av_frame_get_buffer(frame, 32) < 0) {
            av_frame_free(&frame);
            avcodec_free_context(&ctx);
            return false;
        }

        AVPacket* pkt = av_packet_alloc();
        ctx_ = ctx;
        yuvFrame_ = frame;
        pkt_ = pkt;
        pts_ = 0;
        return true;
    }

    void cleanup() {
        if (sws_) { sws_freeContext(sws_); sws_ = nullptr; }
        if (pkt_) { av_packet_free(&pkt_); }
        if (yuvFrame_) { av_frame_free(&yuvFrame_); }
        if (ctx_) { avcodec_free_context(&ctx_); }
        swsSrcW_ = swsSrcH_ = 0;
    }

    AVCodecContext* ctx_ = nullptr;
    AVFrame* yuvFrame_ = nullptr;
    AVPacket* pkt_ = nullptr;
    SwsContext* sws_ = nullptr;
    int dstW_ = 0, dstH_ = 0;
    int swsSrcW_ = 0, swsSrcH_ = 0;
    AVPixelFormat swsSrcFmt_ = AV_PIX_FMT_NONE;
    int64_t pts_ = 0;
    std::string encoderName_;
};

// ======================= In-process libavcodec H.264 Decoder =======================

class LibavH264Decoder final : public IVideoDecoder {
public:
    ~LibavH264Decoder() override { cleanup(); }

    bool init() override {
        cleanup();
        const AVCodec* codec = avcodec_find_decoder(AV_CODEC_ID_H264);
        if (!codec) return false;

        ctx_ = avcodec_alloc_context3(codec);
        if (!ctx_) return false;

        ctx_->flags |= AV_CODEC_FLAG_LOW_DELAY;
        ctx_->flags2 |= AV_CODEC_FLAG2_FAST;
        ctx_->thread_count = 4;
        ctx_->thread_type = FF_THREAD_SLICE; // Zero frame-buffering latency!

        if (avcodec_open2(ctx_, codec, nullptr) < 0) {
            cleanup();
            return false;
        }
        frame_ = av_frame_alloc();
        pkt_ = av_packet_alloc();
        return frame_ && pkt_;
    }

    const char* name() const override { return "libav-h264-slice"; }

    bool decode(const uint8_t* annexB, size_t len, DecodedFrame& out) override {
        if (!ctx_ || !frame_ || !pkt_ || !annexB || len == 0) return false;

        pkt_->data = const_cast<uint8_t*>(annexB);
        pkt_->size = static_cast<int>(len);

        int ret = avcodec_send_packet(ctx_, pkt_);
        if (ret < 0) return false;

        ret = avcodec_receive_frame(ctx_, frame_);
        if (ret < 0) return false;

        const int w = frame_->width;
        const int h = frame_->height;
        const auto fmt = static_cast<AVPixelFormat>(frame_->format);
        if (w <= 0 || h <= 0) return false;

        if (!sws_ || swsW_ != w || swsH_ != h || swsFmt_ != fmt) {
            if (sws_) sws_freeContext(sws_);
            sws_ = sws_getContext(w, h, fmt, w, h, AV_PIX_FMT_BGRA, SWS_FAST_BILINEAR, nullptr, nullptr, nullptr);
            swsW_ = w;
            swsH_ = h;
            swsFmt_ = fmt;
            bgraBuf_.resize(static_cast<size_t>(w) * static_cast<size_t>(h) * 4u);
        }
        if (!sws_) return false;

        uint8_t* dstSlice[1] = {bgraBuf_.data()};
        int dstStride[1] = {w * 4};
        sws_scale(sws_, frame_->data, frame_->linesize, 0, h, dstSlice, dstStride);

        out.bgra = bgraBuf_.data();
        out.width = w;
        out.height = h;
        out.stride = w * 4;
        return true;
    }

private:
    void cleanup() {
        if (sws_) { sws_freeContext(sws_); sws_ = nullptr; }
        if (pkt_) { av_packet_free(&pkt_); }
        if (frame_) { av_frame_free(&frame_); }
        if (ctx_) { avcodec_free_context(&ctx_); }
        swsW_ = swsH_ = 0;
    }

    AVCodecContext* ctx_ = nullptr;
    AVFrame* frame_ = nullptr;
    AVPacket* pkt_ = nullptr;
    SwsContext* sws_ = nullptr;
    int swsW_ = 0, swsH_ = 0;
    AVPixelFormat swsFmt_ = AV_PIX_FMT_NONE;
    std::vector<uint8_t> bgraBuf_;
};

} // namespace

std::unique_ptr<IVideoEncoder> createPlatformEncoder() {
    return std::make_unique<LibavH264Encoder>();
}

std::unique_ptr<IVideoDecoder> createPlatformDecoder() {
    return std::make_unique<LibavH264Decoder>();
}

} // namespace qtalk::screen
