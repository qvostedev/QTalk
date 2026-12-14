#ifdef _WIN32

#include "../core/engine.h"

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <d3d11.h>
#include <dxgi1_2.h>
#include <wrl/client.h>

#include <algorithm>
#include <cstring>
#include <memory>

using Microsoft::WRL::ComPtr;

namespace qtalk::screen {

namespace {

class D3D11NativeRenderer final : public INativeRenderer {
public:
    ~D3D11NativeRenderer() override { detach(); }

    bool attach(uintptr_t nativeHandle) override {
        detach();
        hwnd_ = reinterpret_cast<HWND>(nativeHandle);
        if (!hwnd_ || !IsWindow(hwnd_)) {
            hwnd_ = nullptr;
            return false;
        }

        RECT rc{};
        GetClientRect(hwnd_, &rc);
        swapW_ = std::max<UINT>(1, static_cast<UINT>(rc.right - rc.left));
        swapH_ = std::max<UINT>(1, static_cast<UINT>(rc.bottom - rc.top));

        DXGI_SWAP_CHAIN_DESC scd{};
        scd.BufferCount = 2;
        scd.BufferDesc.Width = swapW_;
        scd.BufferDesc.Height = swapH_;
        scd.BufferDesc.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
        scd.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
        scd.OutputWindow = hwnd_;
        scd.SampleDesc.Count = 1;
        scd.Windowed = TRUE;
        scd.SwapEffect = DXGI_SWAP_EFFECT_DISCARD;

        D3D_FEATURE_LEVEL fl = D3D_FEATURE_LEVEL_11_0;
        HRESULT hr = D3D11CreateDeviceAndSwapChain(
            nullptr, D3D_DRIVER_TYPE_HARDWARE, nullptr,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT,
            nullptr, 0, D3D11_SDK_VERSION,
            &scd, &swapChain_, &device_, &fl, &context_
        );
        if (FAILED(hr)) {
            detach();
            return false;
        }

        if (FAILED(device_.As(&videoDevice_)) || FAILED(context_.As(&videoContext_))) {
            detach();
            return false;
        }

        attached_ = true;
        return true;
    }

    void detach() override {
        attached_ = false;
        releaseVideoPipeline();
        uploadTex_.Reset();
        videoContext_.Reset();
        videoDevice_.Reset();
        swapChain_.Reset();
        context_.Reset();
        device_.Reset();
        hwnd_ = nullptr;
        srcW_ = srcH_ = swapW_ = swapH_ = 0;
    }

    bool isAttached() const override { return attached_; }

    bool presentBgra(const uint8_t* bgra, int width, int height, int stride) override {
        if (!attached_ || !hwnd_ || !IsWindow(hwnd_) || !bgra || width <= 0 || height <= 0) return false;

        RECT rc{};
        if (!GetClientRect(hwnd_, &rc)) return false;
        UINT curW = static_cast<UINT>(rc.right - rc.left);
        UINT curH = static_cast<UINT>(rc.bottom - rc.top);
        if (curW < 2 || curH < 2) return true; // Canvas not laid out yet

        if (curW != swapW_ || curH != swapH_) {
            releaseVideoPipeline();
            if (FAILED(swapChain_->ResizeBuffers(0, curW, curH, DXGI_FORMAT_B8G8R8A8_UNORM, 0))) {
                return false;
            }
            swapW_ = curW;
            swapH_ = curH;
        }

        if (!ensureResources(static_cast<UINT>(width), static_cast<UINT>(height))) return false;

        // Upload BGRA into D3D11_USAGE_DEFAULT texture (required by ID3D11VideoProcessorInputView).
        context_->UpdateSubresource(uploadTex_.Get(), 0, nullptr, bgra, static_cast<UINT>(stride), 0);

        // Clear backbuffer so letterbox margins are clean dark instead of uninitialized memory.
        if (rtv_) {
            const float clearColor[4] = {0.05f, 0.06f, 0.08f, 1.0f};
            context_->ClearRenderTargetView(rtv_.Get(), clearColor);
        }

        // Aspect-ratio-preserving letterbox destination rect.
        const float winAspect = static_cast<float>(swapW_) / static_cast<float>(swapH_);
        const float vidAspect = static_cast<float>(width) / static_cast<float>(height);
        RECT dstRect{0, 0, static_cast<LONG>(swapW_), static_cast<LONG>(swapH_)};
        if (winAspect > vidAspect) {
            LONG targetW = static_cast<LONG>(swapH_ * vidAspect);
            LONG pad = (static_cast<LONG>(swapW_) - targetW) / 2;
            dstRect.left = pad;
            dstRect.right = pad + targetW;
        } else {
            LONG targetH = static_cast<LONG>(swapW_ / vidAspect);
            LONG pad = (static_cast<LONG>(swapH_) - targetH) / 2;
            dstRect.top = pad;
            dstRect.bottom = pad + targetH;
        }

        RECT fullOut{0, 0, static_cast<LONG>(swapW_), static_cast<LONG>(swapH_)};
        RECT srcRect{0, 0, width, height};
        D3D11_VIDEO_COLOR bg{};
        bg.RGBA = {0.05f, 0.06f, 0.08f, 1.0f};
        videoContext_->VideoProcessorSetOutputBackgroundColor(videoProcessor_.Get(), FALSE, &bg);
        videoContext_->VideoProcessorSetOutputTargetRect(videoProcessor_.Get(), TRUE, &fullOut);
        videoContext_->VideoProcessorSetStreamSourceRect(videoProcessor_.Get(), 0, TRUE, &srcRect);
        videoContext_->VideoProcessorSetStreamDestRect(videoProcessor_.Get(), 0, TRUE, &dstRect);

        D3D11_VIDEO_PROCESSOR_STREAM stream{};
        stream.Enable = TRUE;
        stream.pInputSurface = vpInputView_.Get();

        HRESULT hr = videoContext_->VideoProcessorBlt(videoProcessor_.Get(), vpOutputView_.Get(), 0, 1, &stream);
        if (FAILED(hr)) return false;

        swapChain_->Present(0, 0);
        return true;
    }

    const char* name() const override { return "d3d11-swapchain"; }

private:
    void releaseVideoPipeline() {
        rtv_.Reset();
        vpOutputView_.Reset();
        vpInputView_.Reset();
        videoProcessor_.Reset();
        vpEnum_.Reset();
    }

    bool ensureResources(UINT w, UINT h) {
        if (!uploadTex_ || srcW_ != w || srcH_ != h) {
            releaseVideoPipeline();
            uploadTex_.Reset();

            D3D11_TEXTURE2D_DESC td{};
            td.Width = w;
            td.Height = h;
            td.MipLevels = 1;
            td.ArraySize = 1;
            td.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
            td.SampleDesc.Count = 1;
            td.Usage = D3D11_USAGE_DEFAULT;
            td.BindFlags = D3D11_BIND_SHADER_RESOURCE;
            td.CPUAccessFlags = 0;
            if (FAILED(device_->CreateTexture2D(&td, nullptr, &uploadTex_))) return false;
            srcW_ = w;
            srcH_ = h;
        }

        if (!vpEnum_ || !videoProcessor_ || !vpInputView_ || !vpOutputView_) {
            releaseVideoPipeline();

            D3D11_VIDEO_PROCESSOR_CONTENT_DESC cdesc{};
            cdesc.InputFrameFormat = D3D11_VIDEO_FRAME_FORMAT_PROGRESSIVE;
            cdesc.InputWidth = w;
            cdesc.InputHeight = h;
            cdesc.OutputWidth = swapW_;
            cdesc.OutputHeight = swapH_;
            cdesc.Usage = D3D11_VIDEO_USAGE_PLAYBACK_NORMAL;
            if (FAILED(videoDevice_->CreateVideoProcessorEnumerator(&cdesc, &vpEnum_))) return false;
            if (FAILED(videoDevice_->CreateVideoProcessor(vpEnum_.Get(), 0, &videoProcessor_))) return false;

            D3D11_VIDEO_PROCESSOR_INPUT_VIEW_DESC ivd{};
            ivd.ViewDimension = D3D11_VPIV_DIMENSION_TEXTURE2D;
            if (FAILED(videoDevice_->CreateVideoProcessorInputView(uploadTex_.Get(), vpEnum_.Get(), &ivd, &vpInputView_))) {
                return false;
            }

            ComPtr<ID3D11Texture2D> backBuffer;
            if (FAILED(swapChain_->GetBuffer(0, IID_PPV_ARGS(&backBuffer)))) return false;

            device_->CreateRenderTargetView(backBuffer.Get(), nullptr, &rtv_);

            D3D11_VIDEO_PROCESSOR_OUTPUT_VIEW_DESC ovd{};
            ovd.ViewDimension = D3D11_VPOV_DIMENSION_TEXTURE2D;
            if (FAILED(videoDevice_->CreateVideoProcessorOutputView(backBuffer.Get(), vpEnum_.Get(), &ovd, &vpOutputView_))) {
                return false;
            }
        }
        return true;
    }

    HWND hwnd_ = nullptr;
    ComPtr<ID3D11Device> device_;
    ComPtr<ID3D11DeviceContext> context_;
    ComPtr<IDXGISwapChain> swapChain_;
    ComPtr<ID3D11VideoDevice> videoDevice_;
    ComPtr<ID3D11VideoContext> videoContext_;
    ComPtr<ID3D11VideoProcessorEnumerator> vpEnum_;
    ComPtr<ID3D11VideoProcessor> videoProcessor_;
    ComPtr<ID3D11Texture2D> uploadTex_;
    ComPtr<ID3D11RenderTargetView> rtv_;
    ComPtr<ID3D11VideoProcessorInputView> vpInputView_;
    ComPtr<ID3D11VideoProcessorOutputView> vpOutputView_;
    UINT srcW_ = 0, srcH_ = 0, swapW_ = 0, swapH_ = 0;
    bool attached_ = false;
};

} // namespace

std::unique_ptr<INativeRenderer> createPlatformRenderer() {
    return std::make_unique<D3D11NativeRenderer>();
}

} // namespace qtalk::screen

#endif // _WIN32
