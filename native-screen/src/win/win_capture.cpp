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

#include <cstring>
#include <memory>
#include <vector>

using Microsoft::WRL::ComPtr;

namespace qtalk::screen {

namespace {

class DxgiDesktopCapture final : public IScreenCapture {
public:
    ~DxgiDesktopCapture() override { cleanup(); }

    bool init(uint32_t /*targetFps*/) override {
        cleanup();
        D3D_FEATURE_LEVEL fl = D3D_FEATURE_LEVEL_11_0;
        HRESULT hr = D3D11CreateDevice(
            nullptr, D3D_DRIVER_TYPE_HARDWARE, nullptr,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT,
            nullptr, 0, D3D11_SDK_VERSION,
            &device_, &fl, &context_
        );
        if (FAILED(hr)) return false;

        if (!recreateDuplication()) {
            cleanup();
            return false;
        }
        return width_ > 0 && height_ > 0;
    }

    uint32_t width() const override { return width_; }
    uint32_t height() const override { return height_; }
    const char* name() const override { return "dxgi-dda"; }

    bool captureFrame(CapturedFrame& out, int timeoutMs) override {
        if (!device_ || !context_) return false;
        if (!dupl_ && !recreateDuplication()) return false;

        DXGI_OUTDUPL_FRAME_INFO info{};
        ComPtr<IDXGIResource> resource;
        HRESULT hr = dupl_->AcquireNextFrame(static_cast<UINT>(timeoutMs), &info, &resource);

        if (hr == DXGI_ERROR_WAIT_TIMEOUT) {
            if (!hasFrame_) return false;
            out.data = bgraBuf_.data();
            out.width = static_cast<int>(width_);
            out.height = static_cast<int>(height_);
            out.stride = static_cast<int>(width_ * 4);
            out.isRgbx = false;
            out.yInverted = false;
            return true;
        }
        if (hr == DXGI_ERROR_ACCESS_LOST) {
            recreateDuplication();
            return false;
        }
        if (FAILED(hr) || !resource) return false;

        ComPtr<ID3D11Texture2D> desktopTex;
        hr = resource.As(&desktopTex);
        if (SUCCEEDED(hr) && desktopTex) {
            D3D11_TEXTURE2D_DESC desc{};
            desktopTex->GetDesc(&desc);
            if (!staging_ || desc.Width != width_ || desc.Height != height_) {
                width_ = desc.Width;
                height_ = desc.Height;
                desc.Usage = D3D11_USAGE_STAGING;
                desc.BindFlags = 0;
                desc.CPUAccessFlags = D3D11_CPU_ACCESS_READ;
                desc.MiscFlags = 0;
                staging_.Reset();
                device_->CreateTexture2D(&desc, nullptr, &staging_);
                bgraBuf_.resize(static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4u);
            }
            if (staging_) {
                context_->CopyResource(staging_.Get(), desktopTex.Get());
                D3D11_MAPPED_SUBRESOURCE mapped{};
                if (SUCCEEDED(context_->Map(staging_.Get(), 0, D3D11_MAP_READ, 0, &mapped))) {
                    const size_t rowBytes = static_cast<size_t>(width_) * 4u;
                    for (uint32_t y = 0; y < height_; ++y) {
                        std::memcpy(
                            bgraBuf_.data() + static_cast<size_t>(y) * rowBytes,
                            static_cast<const uint8_t*>(mapped.pData) + static_cast<size_t>(y) * mapped.RowPitch,
                            rowBytes
                        );
                    }
                    context_->Unmap(staging_.Get(), 0);
                    hasFrame_ = true;
                }
            }
        }
        dupl_->ReleaseFrame();

        if (!hasFrame_) return false;
        out.data = bgraBuf_.data();
        out.width = static_cast<int>(width_);
        out.height = static_cast<int>(height_);
        out.stride = static_cast<int>(width_ * 4);
        out.isRgbx = false;
        out.yInverted = false;
        return true;
    }

private:
    bool recreateDuplication() {
        dupl_.Reset();
        staging_.Reset();
        ComPtr<IDXGIDevice> dxgiDev;
        if (FAILED(device_.As(&dxgiDev))) return false;
        ComPtr<IDXGIAdapter> adapter;
        if (FAILED(dxgiDev->GetAdapter(&adapter))) return false;
        ComPtr<IDXGIOutput> output;
        if (FAILED(adapter->EnumOutputs(0, &output))) return false;
        ComPtr<IDXGIOutput1> output1;
        if (FAILED(output.As(&output1))) return false;
        if (FAILED(output1->DuplicateOutput(device_.Get(), &dupl_))) return false;

        DXGI_OUTDUPL_DESC dd{};
        dupl_->GetDesc(&dd);
        width_ = dd.ModeDesc.Width;
        height_ = dd.ModeDesc.Height;
        bgraBuf_.resize(static_cast<size_t>(width_) * static_cast<size_t>(height_) * 4u);
        return true;
    }

    void cleanup() {
        dupl_.Reset();
        staging_.Reset();
        context_.Reset();
        device_.Reset();
        hasFrame_ = false;
        width_ = height_ = 0;
    }

    ComPtr<ID3D11Device> device_;
    ComPtr<ID3D11DeviceContext> context_;
    ComPtr<IDXGIOutputDuplication> dupl_;
    ComPtr<ID3D11Texture2D> staging_;
    std::vector<uint8_t> bgraBuf_;
    uint32_t width_ = 0;
    uint32_t height_ = 0;
    bool hasFrame_ = false;
};

} // namespace

std::unique_ptr<IScreenCapture> createPlatformCapture() {
    return std::make_unique<DxgiDesktopCapture>();
}

} // namespace qtalk::screen

#endif // _WIN32
