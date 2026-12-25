#ifdef _WIN32

#include "../core/engine.h"

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <mfapi.h>
#include <mfidl.h>
#include <mftransform.h>
#include <mferror.h>
#include <codecapi.h>
#include <wmcodecdsp.h>
#include <wrl/client.h>

#include <algorithm>
#include <cstring>
#include <memory>
#include <string>
#include <vector>

using Microsoft::WRL::ComPtr;

namespace qtalk::screen {

namespace {

struct MfSessionInit {
    MfSessionInit() {
        CoInitializeEx(nullptr, COINIT_MULTITHREADED);
        MFStartup(MF_VERSION, MFSTARTUP_LITE);
    }
};

void ensureMf() {
    static MfSessionInit init;
    (void)init;
}

// Fast BT.601 BGRA -> NV12 with 1:1 pixel-exact path and bilinear downscale for >1080p
void bgraToNv12(
    const uint8_t* src, int srcW, int srcH, int srcStride,
    uint8_t* dstNv12, int dstW, int dstH
) {
    uint8_t* yPlane = dstNv12;
    uint8_t* uvPlane = dstNv12 + static_cast<size_t>(dstW) * static_cast<size_t>(dstH);

    if (srcW == dstW && srcH == dstH) {
        for (int y = 0; y < dstH; ++y) {
            const uint8_t* sRow = src + static_cast<size_t>(y) * srcStride;
            uint8_t* yRow = yPlane + static_cast<size_t>(y) * dstW;
            uint8_t* uvRow = ((y & 1) == 0) ? (uvPlane + static_cast<size_t>(y / 2) * dstW) : nullptr;
            for (int x = 0; x < dstW; ++x) {
                const uint8_t* p = sRow + static_cast<size_t>(x) * 4u;
                int b = p[0], g = p[1], r = p[2];
                int Y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yRow[x] = static_cast<uint8_t>(std::clamp(Y, 0, 255));
                if (uvRow && (x & 1) == 0) {
                    int U = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                    int V = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                    uvRow[x]     = static_cast<uint8_t>(std::clamp(U, 0, 255));
                    uvRow[x + 1] = static_cast<uint8_t>(std::clamp(V, 0, 255));
                }
            }
        }
        return;
    }

    for (int y = 0; y < dstH; ++y) {
        int sy0 = (y * srcH) / dstH;
        int sy1 = std::min(sy0 + 1, srcH - 1);
        const uint8_t* sRow0 = src + static_cast<size_t>(sy0) * srcStride;
        const uint8_t* sRow1 = src + static_cast<size_t>(sy1) * srcStride;
        uint8_t* yRow = yPlane + static_cast<size_t>(y) * dstW;
        uint8_t* uvRow = ((y & 1) == 0) ? (uvPlane + static_cast<size_t>(y / 2) * dstW) : nullptr;

        for (int x = 0; x < dstW; ++x) {
            int sx0 = (x * srcW) / dstW;
            int sx1 = std::min(sx0 + 1, srcW - 1);
            const uint8_t* p00 = sRow0 + static_cast<size_t>(sx0) * 4u;
            const uint8_t* p10 = sRow0 + static_cast<size_t>(sx1) * 4u;
            const uint8_t* p01 = sRow1 + static_cast<size_t>(sx0) * 4u;
            const uint8_t* p11 = sRow1 + static_cast<size_t>(sx1) * 4u;
            int b = (p00[0] + p10[0] + p01[0] + p11[0] + 2) >> 2;
            int g = (p00[1] + p10[1] + p01[1] + p11[1] + 2) >> 2;
            int r = (p00[2] + p10[2] + p01[2] + p11[2] + 2) >> 2;
            int Y = ((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
            yRow[x] = static_cast<uint8_t>(std::clamp(Y, 0, 255));
            if (uvRow && (x & 1) == 0) {
                int U = ((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128;
                int V = ((112 * r - 94 * g - 18 * b + 128) >> 8) + 128;
                uvRow[x]     = static_cast<uint8_t>(std::clamp(U, 0, 255));
                uvRow[x + 1] = static_cast<uint8_t>(std::clamp(V, 0, 255));
            }
        }
    }
}

struct YuvLut {
    int yTab[256];
    int rvTab[256];
    int guTab[256];
    int gvTab[256];
    int buTab[256];
    uint8_t clampTab[1024]; // indexed by val + 384

    YuvLut() {
        for (int i = 0; i < 256; ++i) {
            yTab[i] = 298 * (i - 16) + 128;
            rvTab[i] = 409 * (i - 128);
            guTab[i] = -100 * (i - 128);
            gvTab[i] = -208 * (i - 128);
            buTab[i] = 516 * (i - 128);
        }
        for (int i = 0; i < 1024; ++i) {
            int v = i - 384;
            clampTab[i] = static_cast<uint8_t>(v < 0 ? 0 : (v > 255 ? 255 : v));
        }
    }
};

void nv12ToBgra(
    const uint8_t* nv12, int width, int height, int yStride,
    uint8_t* dstBgra
) {
    static const YuvLut lut;
    const uint8_t* yPlane = nv12;
    const uint8_t* uvPlane = nv12 + static_cast<size_t>(yStride) * static_cast<size_t>(height);
    const size_t dstRowBytes = static_cast<size_t>(width) * 4u;

    for (int y = 0; y < height; y += 2) {
        const uint8_t* yRow0 = yPlane + static_cast<size_t>(y) * yStride;
        const uint8_t* yRow1 = (y + 1 < height) ? (yRow0 + yStride) : nullptr;
        const uint8_t* uvRow = uvPlane + static_cast<size_t>(y >> 1) * yStride;
        uint8_t* dRow0 = dstBgra + static_cast<size_t>(y) * dstRowBytes;
        uint8_t* dRow1 = yRow1 ? (dRow0 + dstRowBytes) : nullptr;

        for (int x = 0; x + 1 < width; x += 2) {
            const int u = uvRow[x];
            const int v = uvRow[x + 1];
            const int rv = lut.rvTab[v];
            const int guv = lut.guTab[u] + lut.gvTab[v];
            const int bu = lut.buTab[u];

            const int y00 = lut.yTab[yRow0[x]];
            const int y01 = lut.yTab[yRow0[x + 1]];
            uint8_t* p0 = dRow0 + static_cast<size_t>(x) * 4u;
            p0[0] = lut.clampTab[((y00 + bu) >> 8) + 384];
            p0[1] = lut.clampTab[((y00 + guv) >> 8) + 384];
            p0[2] = lut.clampTab[((y00 + rv) >> 8) + 384];
            p0[3] = 255;
            p0[4] = lut.clampTab[((y01 + bu) >> 8) + 384];
            p0[5] = lut.clampTab[((y01 + guv) >> 8) + 384];
            p0[6] = lut.clampTab[((y01 + rv) >> 8) + 384];
            p0[7] = 255;

            if (yRow1) {
                const int y10 = lut.yTab[yRow1[x]];
                const int y11 = lut.yTab[yRow1[x + 1]];
                uint8_t* p1 = dRow1 + static_cast<size_t>(x) * 4u;
                p1[0] = lut.clampTab[((y10 + bu) >> 8) + 384];
                p1[1] = lut.clampTab[((y10 + guv) >> 8) + 384];
                p1[2] = lut.clampTab[((y10 + rv) >> 8) + 384];
                p1[3] = 255;
                p1[4] = lut.clampTab[((y11 + bu) >> 8) + 384];
                p1[5] = lut.clampTab[((y11 + guv) >> 8) + 384];
                p1[6] = lut.clampTab[((y11 + rv) >> 8) + 384];
                p1[7] = 255;
            }
        }
    }
}

bool containsIdrNal(const uint8_t* data, size_t len) {
    for (size_t i = 0; i + 4 < len; ++i) {
        if (data[i] == 0 && data[i + 1] == 0) {
            size_t nal = 0;
            if (data[i + 2] == 1) nal = i + 3;
            else if (data[i + 2] == 0 && data[i + 3] == 1) nal = i + 4;
            if (nal > 0 && nal < len) {
                uint8_t t = data[nal] & 0x1F;
                if (t == 5 || t == 7) return true;
            }
        }
    }
    return false;
}

// ======================= Media Foundation H.264 Encoder =======================

class MfH264Encoder final : public IVideoEncoder {
public:
    ~MfH264Encoder() override { cleanup(); }

    bool init(uint32_t /*srcW*/, uint32_t /*srcH*/, uint32_t dstW, uint32_t dstH,
              uint32_t fps, uint32_t bitrateKbps) override {
        ensureMf();
        cleanup();
        width_ = dstW;
        height_ = dstH;
        fps_ = fps;
        frameDurationHns_ = 10'000'000LL / static_cast<LONGLONG>(fps);

        // Try hardware H.264 MFT first, then system software H.264 MFT.
        if (tryCreateMft(MFT_ENUM_FLAG_HARDWARE | MFT_ENUM_FLAG_SORTANDFILTER, bitrateKbps, "mf-h264-hw")) {
            return true;
        }
        return tryCreateMft(MFT_ENUM_FLAG_SYNCMFT | MFT_ENUM_FLAG_SORTANDFILTER, bitrateKbps, "mf-h264-sw");
    }

    const char* name() const override { return name_.c_str(); }

    bool encodeFrame(const CapturedFrame& cf, bool forceKeyframe, EncodedPacket& out) override {
        if (!mft_ || !cf.data) return false;

        if (forceKeyframe && codecApi_) {
            VARIANT v{};
            v.vt = VT_UI4;
            v.ulVal = 1;
            codecApi_->SetValue(&CODECAPI_AVEncVideoForceKeyFrame, &v);
        }

        const DWORD nv12Bytes = static_cast<DWORD>(width_ * height_ * 3 / 2);
        ComPtr<IMFMediaBuffer> inBuf;
        if (FAILED(MFCreateMemoryBuffer(nv12Bytes, &inBuf))) return false;

        BYTE* ptr = nullptr;
        if (FAILED(inBuf->Lock(&ptr, nullptr, nullptr))) return false;
        bgraToNv12(cf.data, cf.width, cf.height, cf.stride, ptr, static_cast<int>(width_), static_cast<int>(height_));
        inBuf->Unlock();
        inBuf->SetCurrentLength(nv12Bytes);

        ComPtr<IMFSample> inSample;
        if (FAILED(MFCreateSample(&inSample))) return false;
        inSample->AddBuffer(inBuf.Get());
        inSample->SetSampleTime(sampleTime_);
        inSample->SetSampleDuration(frameDurationHns_);
        sampleTime_ += frameDurationHns_;

        HRESULT hr = mft_->ProcessInput(0, inSample.Get(), 0);
        if (FAILED(hr) && hr != MF_E_NOTACCEPTING) return false;

        out.data.clear();
        out.isKeyframe = false;

        while (true) {
            MFT_OUTPUT_STREAM_INFO osi{};
            mft_->GetOutputStreamInfo(0, &osi);
            const bool mftProvidesSample = (osi.dwFlags & (MFT_OUTPUT_STREAM_PROVIDES_SAMPLES | MFT_OUTPUT_STREAM_CAN_PROVIDE_SAMPLES)) != 0;

            MFT_OUTPUT_DATA_BUFFER odb{};
            ComPtr<IMFSample> outSample;
            if (!mftProvidesSample) {
                if (FAILED(MFCreateSample(&outSample))) break;
                ComPtr<IMFMediaBuffer> outBuf;
                DWORD sz = std::max<DWORD>(osi.cbSize, 512 * 1024);
                if (FAILED(MFCreateMemoryBuffer(sz, &outBuf))) break;
                outSample->AddBuffer(outBuf.Get());
                odb.pSample = outSample.Get();
            }

            DWORD status = 0;
            hr = mft_->ProcessOutput(0, 1, &odb, &status);
            if (odb.pEvents) odb.pEvents->Release();

            if (hr == MF_E_TRANSFORM_NEED_MORE_INPUT) break;
            if (hr == MF_E_TRANSFORM_STREAM_CHANGE) continue;
            if (FAILED(hr)) break;

            IMFSample* sample = odb.pSample;
            if (sample) {
                UINT32 cleanPoint = 0;
                if (SUCCEEDED(sample->GetUINT32(MFSampleExtension_CleanPoint, &cleanPoint)) && cleanPoint != 0) {
                    out.isKeyframe = true;
                }
                ComPtr<IMFMediaBuffer> contig;
                if (SUCCEEDED(sample->ConvertToContiguousBuffer(&contig))) {
                    BYTE* pData = nullptr;
                    DWORD curLen = 0;
                    if (SUCCEEDED(contig->Lock(&pData, nullptr, &curLen)) && curLen > 0) {
                        if (!out.isKeyframe && containsIdrNal(pData, curLen)) {
                            out.isKeyframe = true;
                        }
                        out.data.insert(out.data.end(), pData, pData + curLen);
                        contig->Unlock();
                    }
                }
                if (mftProvidesSample) {
                    sample->Release();
                }
            }
        }
        return !out.data.empty();
    }

private:
    bool tryCreateMft(UINT32 enumFlags, uint32_t bitrateKbps, const char* label) {
        MFT_REGISTER_TYPE_INFO outInfo = {MFMediaType_Video, MFVideoFormat_H264};
        IMFActivate** activates = nullptr;
        UINT32 count = 0;
        if (FAILED(MFTEnumEx(MFT_CATEGORY_VIDEO_ENCODER, enumFlags, nullptr, &outInfo, &activates, &count)) || count == 0) {
            return false;
        }

        bool ok = false;
        for (UINT32 i = 0; i < count && !ok; ++i) {
            ComPtr<IMFTransform> mft;
            if (FAILED(activates[i]->ActivateObject(IID_PPV_ARGS(&mft)))) continue;

            // Unlock async MFT if needed
            ComPtr<IMFAttributes> attrs;
            if (SUCCEEDED(mft->GetAttributes(&attrs))) {
                UINT32 isAsync = 0;
                if (SUCCEEDED(attrs->GetUINT32(MF_TRANSFORM_ASYNC, &isAsync)) && isAsync) {
                    // Prefer synchronous MFTs for deterministic zero-queue latency; skip async unless needed.
                    continue;
                }
            }

            const uint32_t cappedBitrateKbps = std::clamp(bitrateKbps, 500u, 6000u);
            ComPtr<ICodecAPI> api;
            if (SUCCEEDED(mft.As(&api))) {
                VARIANT v{};
                v.vt = VT_BOOL; v.boolVal = VARIANT_TRUE;
                api->SetValue(&CODECAPI_AVLowLatencyMode, &v);
                v.vt = VT_UI4; v.ulVal = eAVEncCommonRateControlMode_PeakConstrainedVBR;
                if (FAILED(api->SetValue(&CODECAPI_AVEncCommonRateControlMode, &v))) {
                    v.ulVal = eAVEncCommonRateControlMode_CBR;
                    api->SetValue(&CODECAPI_AVEncCommonRateControlMode, &v);
                }
                v.vt = VT_UI4; v.ulVal = cappedBitrateKbps * 1000u;
                api->SetValue(&CODECAPI_AVEncCommonMeanBitRate, &v);
                v.vt = VT_UI4; v.ulVal = cappedBitrateKbps * 1250u;
                api->SetValue(&CODECAPI_AVEncCommonMaxBitRate, &v);
                v.vt = VT_UI4; v.ulVal = cappedBitrateKbps * 250u;
                api->SetValue(&CODECAPI_AVEncCommonBufferSize, &v);
                v.vt = VT_UI4; v.ulVal = 0;
                api->SetValue(&CODECAPI_AVEncMPVDefaultBPictureCount, &v);
                v.vt = VT_UI4; v.ulVal = fps_ * 2;
                api->SetValue(&CODECAPI_AVEncMPVGOPSize, &v);
            }

            ComPtr<IMFMediaType> outType;
            MFCreateMediaType(&outType);
            outType->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
            outType->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_H264);
            outType->SetUINT32(MF_MT_AVG_BITRATE, cappedBitrateKbps * 1000u);
            outType->SetUINT32(MF_MT_INTERLACE_MODE, MFVideoInterlace_Progressive);
            MFSetAttributeSize(outType.Get(), MF_MT_FRAME_SIZE, width_, height_);
            MFSetAttributeRatio(outType.Get(), MF_MT_FRAME_RATE, fps_, 1);
            MFSetAttributeRatio(outType.Get(), MF_MT_PIXEL_ASPECT_RATIO, 1, 1);
            outType->SetUINT32(MF_MT_MPEG2_PROFILE, eAVEncH264VProfile_High);
            if (FAILED(mft->SetOutputType(0, outType.Get(), 0))) {
                outType->SetUINT32(MF_MT_MPEG2_PROFILE, eAVEncH264VProfile_Main);
                if (FAILED(mft->SetOutputType(0, outType.Get(), 0))) {
                    outType->SetUINT32(MF_MT_MPEG2_PROFILE, eAVEncH264VProfile_Base);
                    if (FAILED(mft->SetOutputType(0, outType.Get(), 0))) continue;
                }
            }

            ComPtr<IMFMediaType> inType;
            MFCreateMediaType(&inType);
            inType->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
            inType->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_NV12);
            inType->SetUINT32(MF_MT_INTERLACE_MODE, MFVideoInterlace_Progressive);
            MFSetAttributeSize(inType.Get(), MF_MT_FRAME_SIZE, width_, height_);
            MFSetAttributeRatio(inType.Get(), MF_MT_FRAME_RATE, fps_, 1);
            MFSetAttributeRatio(inType.Get(), MF_MT_PIXEL_ASPECT_RATIO, 1, 1);
            if (FAILED(mft->SetInputType(0, inType.Get(), 0))) continue;

            mft->ProcessMessage(MFT_MESSAGE_NOTIFY_BEGIN_STREAMING, 0);
            mft->ProcessMessage(MFT_MESSAGE_NOTIFY_START_OF_STREAM, 0);

            mft_ = mft;
            codecApi_ = api;
            name_ = label;
            sampleTime_ = 0;
            ok = true;
        }

        for (UINT32 i = 0; i < count; ++i) activates[i]->Release();
        CoTaskMemFree(activates);
        return ok;
    }

    void cleanup() {
        if (mft_) {
            mft_->ProcessMessage(MFT_MESSAGE_NOTIFY_END_OF_STREAM, 0);
            mft_->ProcessMessage(MFT_MESSAGE_COMMAND_FLUSH, 0);
        }
        codecApi_.Reset();
        mft_.Reset();
    }

    ComPtr<IMFTransform> mft_;
    ComPtr<ICodecAPI> codecApi_;
    uint32_t width_ = 0, height_ = 0, fps_ = 60;
    LONGLONG sampleTime_ = 0;
    LONGLONG frameDurationHns_ = 166667;
    std::string name_;
};

// ======================= Media Foundation H.264 Decoder =======================

class MfH264Decoder final : public IVideoDecoder {
public:
    ~MfH264Decoder() override { cleanup(); }

    bool init() override {
        ensureMf();
        cleanup();

        if (FAILED(CoCreateInstance(CLSID_CMSH264DecoderMFT, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&mft_)))) {
            return false;
        }

        ComPtr<IMFAttributes> attrs;
        if (SUCCEEDED(mft_->GetAttributes(&attrs))) {
            attrs->SetUINT32(CODECAPI_AVLowLatencyMode, TRUE);
        }

        ComPtr<IMFMediaType> inType;
        MFCreateMediaType(&inType);
        inType->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
        inType->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_H264);
        if (FAILED(mft_->SetInputType(0, inType.Get(), 0))) {
            cleanup();
            return false;
        }

        selectNv12OutputType();
        mft_->ProcessMessage(MFT_MESSAGE_NOTIFY_BEGIN_STREAMING, 0);
        mft_->ProcessMessage(MFT_MESSAGE_NOTIFY_START_OF_STREAM, 0);
        return true;
    }

    const char* name() const override { return "mf-h264-dec"; }

    bool decode(const uint8_t* annexB, size_t len, DecodedFrame& out) override {
        if (!mft_ || !annexB || len == 0) return false;

        ComPtr<IMFMediaBuffer> inBuf;
        if (FAILED(MFCreateMemoryBuffer(static_cast<DWORD>(len), &inBuf))) return false;
        BYTE* dst = nullptr;
        if (FAILED(inBuf->Lock(&dst, nullptr, nullptr))) return false;
        std::memcpy(dst, annexB, len);
        inBuf->Unlock();
        inBuf->SetCurrentLength(static_cast<DWORD>(len));

        ComPtr<IMFSample> inSample;
        if (FAILED(MFCreateSample(&inSample))) return false;
        inSample->AddBuffer(inBuf.Get());

        HRESULT hr = mft_->ProcessInput(0, inSample.Get(), 0);
        if (FAILED(hr) && hr != MF_E_NOTACCEPTING) return false;

        bool produced = false;
        while (true) {
            MFT_OUTPUT_STREAM_INFO osi{};
            mft_->GetOutputStreamInfo(0, &osi);
            const bool mftProvides = (osi.dwFlags & (MFT_OUTPUT_STREAM_PROVIDES_SAMPLES | MFT_OUTPUT_STREAM_CAN_PROVIDE_SAMPLES)) != 0;

            MFT_OUTPUT_DATA_BUFFER odb{};
            ComPtr<IMFSample> outSample;
            if (!mftProvides) {
                if (FAILED(MFCreateSample(&outSample))) break;
                ComPtr<IMFMediaBuffer> outBuf;
                DWORD sz = std::max<DWORD>(osi.cbSize, 4 * 1024 * 1024);
                if (FAILED(MFCreateMemoryBuffer(sz, &outBuf))) break;
                outSample->AddBuffer(outBuf.Get());
                odb.pSample = outSample.Get();
            }

            DWORD status = 0;
            hr = mft_->ProcessOutput(0, 1, &odb, &status);
            if (odb.pEvents) odb.pEvents->Release();

            if (hr == MF_E_TRANSFORM_STREAM_CHANGE) {
                selectNv12OutputType();
                continue;
            }
            if (hr == MF_E_TRANSFORM_NEED_MORE_INPUT) break;
            if (FAILED(hr)) break;

            IMFSample* sample = odb.pSample;
            if (sample) {
                ComPtr<IMFMediaBuffer> contig;
                if (SUCCEEDED(sample->ConvertToContiguousBuffer(&contig))) {
                    BYTE* nv12 = nullptr;
                    DWORD curLen = 0;
                    if (SUCCEEDED(contig->Lock(&nv12, nullptr, &curLen)) && width_ > 0 && height_ > 0) {
                        const size_t minNv12 = static_cast<size_t>(stride_) * static_cast<size_t>(height_) * 3 / 2;
                        if (curLen >= minNv12) {
                            bgraBuf_.resize(static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4u);
                            nv12ToBgra(nv12, static_cast<int>(width_), static_cast<int>(height_),
                                       static_cast<int>(stride_), bgraBuf_.data());
                            out.bgra = bgraBuf_.data();
                            out.width = static_cast<int>(width_);
                            out.height = static_cast<int>(height_);
                            out.stride = static_cast<int>(width_ * 4);
                            produced = true;
                        }
                        contig->Unlock();
                    }
                }
                if (mftProvides) sample->Release();
            }
        }
        return produced;
    }

private:
    bool selectNv12OutputType() {
        for (DWORD idx = 0;; ++idx) {
            ComPtr<IMFMediaType> type;
            if (FAILED(mft_->GetOutputAvailableType(0, idx, &type))) break;
            GUID sub{};
            if (SUCCEEDED(type->GetGUID(MF_MT_SUBTYPE, &sub)) && sub == MFVideoFormat_NV12) {
                if (SUCCEEDED(mft_->SetOutputType(0, type.Get(), 0))) {
                    UINT32 w = 0, h = 0;
                    MFGetAttributeSize(type.Get(), MF_MT_FRAME_SIZE, &w, &h);
                    INT32 defaultStride = static_cast<INT32>(w);
                    type->GetUINT32(MF_MT_DEFAULT_STRIDE, reinterpret_cast<UINT32*>(&defaultStride));
                    if (defaultStride < 0) defaultStride = -defaultStride;
                    width_ = w;
                    height_ = h;
                    stride_ = defaultStride > 0 ? static_cast<uint32_t>(defaultStride) : w;
                    return true;
                }
            }
        }
        return false;
    }

    void cleanup() {
        if (mft_) {
            mft_->ProcessMessage(MFT_MESSAGE_COMMAND_FLUSH, 0);
        }
        mft_.Reset();
        width_ = height_ = stride_ = 0;
    }

    ComPtr<IMFTransform> mft_;
    uint32_t width_ = 0, height_ = 0, stride_ = 0;
    std::vector<uint8_t> bgraBuf_;
};

} // namespace

std::unique_ptr<IVideoEncoder> createPlatformEncoder() {
    return std::make_unique<MfH264Encoder>();
}

std::unique_ptr<IVideoDecoder> createPlatformDecoder() {
    return std::make_unique<MfH264Decoder>();
}

} // namespace qtalk::screen

#endif // _WIN32
