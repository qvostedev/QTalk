#include "../core/engine.h"

#include <wayland-client.h>
#include "wlr-screencopy-unstable-v1-client-protocol.h"

#include <X11/Xlib.h>
#include <X11/Xutil.h>
#include <X11/extensions/XShm.h>
#include <sys/ipc.h>
#include <sys/mman.h>
#include <sys/shm.h>
#include <unistd.h>

#include <cstring>
#include <cstdlib>
#include <memory>
#include <string>

namespace qtalk::screen {

namespace {

// ======================= Wayland zwlr_screencopy_manager_v1 =======================

class WaylandScreencopyCapture final : public IScreenCapture {
public:
    ~WaylandScreencopyCapture() override { cleanup(); }

    bool init(uint32_t /*targetFps*/) override {
        if (!std::getenv("WAYLAND_DISPLAY")) return false;
        display_ = wl_display_connect(nullptr);
        if (!display_) return false;

        registry_ = wl_display_get_registry(display_);
        if (!registry_) { cleanup(); return false; }

        static const wl_registry_listener regListener = {
            &WaylandScreencopyCapture::onRegistryGlobal,
            &WaylandScreencopyCapture::onRegistryGlobalRemove
        };
        wl_registry_add_listener(registry_, &regListener, this);
        wl_display_roundtrip(display_);

        if (!shm_ || !screencopy_ || !output_) {
            cleanup();
            return false;
        }

        // Probe first frame to learn output dimensions & pixel format.
        CapturedFrame probe{};
        if (!captureFrame(probe, 500) || width_ == 0 || height_ == 0) {
            cleanup();
            return false;
        }
        return true;
    }

    uint32_t width() const override { return width_; }
    uint32_t height() const override { return height_; }
    const char* name() const override { return "wayland-screencopy"; }

    bool captureFrame(CapturedFrame& out, int /*timeoutMs*/) override {
        if (!display_ || !screencopy_ || !output_) return false;

        frameDone_ = false;
        frameFailed_ = false;
        bufferReady_ = false;
        yInverted_ = false;

        zwlr_screencopy_frame_v1* frame =
            zwlr_screencopy_manager_v1_capture_output(screencopy_, 1 /* overlay_cursor */, output_);
        if (!frame) return false;

        static const zwlr_screencopy_frame_v1_listener frameListener = {
            &WaylandScreencopyCapture::onBuffer,
            &WaylandScreencopyCapture::onFlags,
            &WaylandScreencopyCapture::onReady,
            &WaylandScreencopyCapture::onFailed,
            &WaylandScreencopyCapture::onDamage,
            &WaylandScreencopyCapture::onLinuxDmabuf,
            &WaylandScreencopyCapture::onBufferDone
        };
        zwlr_screencopy_frame_v1_add_listener(frame, &frameListener, this);

        // Wait for buffer info.
        while (!bufferReady_ && !frameFailed_) {
            if (wl_display_dispatch(display_) < 0) {
                zwlr_screencopy_frame_v1_destroy(frame);
                return false;
            }
        }
        if (frameFailed_ || width_ == 0 || height_ == 0) {
            zwlr_screencopy_frame_v1_destroy(frame);
            return false;
        }

        if (!ensureShmBuffer(width_, height_, stride_, shmFormat_)) {
            zwlr_screencopy_frame_v1_destroy(frame);
            return false;
        }

        zwlr_screencopy_frame_v1_copy(frame, wlBuffer_);

        while (!frameDone_ && !frameFailed_) {
            if (wl_display_dispatch(display_) < 0) {
                zwlr_screencopy_frame_v1_destroy(frame);
                return false;
            }
        }
        zwlr_screencopy_frame_v1_destroy(frame);

        if (frameFailed_ || !shmPtr_) return false;

        out.data = shmPtr_;
        out.width = static_cast<int>(width_);
        out.height = static_cast<int>(height_);
        out.stride = static_cast<int>(stride_);
        out.isRgbx = (shmFormat_ == WL_SHM_FORMAT_XBGR8888 || shmFormat_ == WL_SHM_FORMAT_ABGR8888);
        out.yInverted = yInverted_;
        return true;
    }

private:
    bool ensureShmBuffer(uint32_t w, uint32_t h, uint32_t stride, uint32_t fmt) {
        const size_t size = static_cast<size_t>(stride) * static_cast<size_t>(h);
        if (wlBuffer_ && bufW_ == w && bufH_ == h && bufStride_ == stride && bufFmt_ == fmt && shmSize_ >= size) {
            return true;
        }
        releaseShmBuffer();

        int fd = memfd_create("qtalk-wl-shm", MFD_CLOEXEC);
        if (fd < 0) return false;
        if (ftruncate(fd, static_cast<off_t>(size)) < 0) {
            close(fd);
            return false;
        }
        void* ptr = mmap(nullptr, size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
        if (ptr == MAP_FAILED) {
            close(fd);
            return false;
        }
        wl_shm_pool* pool = wl_shm_create_pool(shm_, fd, static_cast<int32_t>(size));
        wl_buffer* buffer = wl_shm_pool_create_buffer(
            pool, 0, static_cast<int32_t>(w), static_cast<int32_t>(h), static_cast<int32_t>(stride), fmt
        );
        wl_shm_pool_destroy(pool);
        close(fd);

        if (!buffer) {
            munmap(ptr, size);
            return false;
        }
        wlBuffer_ = buffer;
        shmPtr_ = static_cast<uint8_t*>(ptr);
        shmSize_ = size;
        bufW_ = w;
        bufH_ = h;
        bufStride_ = stride;
        bufFmt_ = fmt;
        return true;
    }

    void releaseShmBuffer() {
        if (wlBuffer_) { wl_buffer_destroy(wlBuffer_); wlBuffer_ = nullptr; }
        if (shmPtr_) { munmap(shmPtr_, shmSize_); shmPtr_ = nullptr; shmSize_ = 0; }
        bufW_ = bufH_ = bufStride_ = bufFmt_ = 0;
    }

    void cleanup() {
        releaseShmBuffer();
        if (screencopy_) { zwlr_screencopy_manager_v1_destroy(screencopy_); screencopy_ = nullptr; }
        if (output_) { wl_output_destroy(output_); output_ = nullptr; }
        if (shm_) { wl_shm_destroy(shm_); shm_ = nullptr; }
        if (registry_) { wl_registry_destroy(registry_); registry_ = nullptr; }
        if (display_) { wl_display_disconnect(display_); display_ = nullptr; }
    }

    static void onRegistryGlobal(void* data, wl_registry* reg, uint32_t name, const char* iface, uint32_t version) {
        auto* self = static_cast<WaylandScreencopyCapture*>(data);
        if (std::strcmp(iface, wl_shm_interface.name) == 0) {
            self->shm_ = static_cast<wl_shm*>(wl_registry_bind(reg, name, &wl_shm_interface, 1));
        } else if (std::strcmp(iface, zwlr_screencopy_manager_v1_interface.name) == 0) {
            uint32_t bindVer = version >= 3 ? 3 : version;
            self->screencopy_ = static_cast<zwlr_screencopy_manager_v1*>(
                wl_registry_bind(reg, name, &zwlr_screencopy_manager_v1_interface, bindVer)
            );
        } else if (std::strcmp(iface, wl_output_interface.name) == 0 && !self->output_) {
            self->output_ = static_cast<wl_output*>(wl_registry_bind(reg, name, &wl_output_interface, 1));
        }
    }

    static void onRegistryGlobalRemove(void*, wl_registry*, uint32_t) {}

    static void onBuffer(void* data, zwlr_screencopy_frame_v1*, uint32_t fmt, uint32_t w, uint32_t h, uint32_t stride) {
        auto* self = static_cast<WaylandScreencopyCapture*>(data);
        if (fmt == WL_SHM_FORMAT_XRGB8888 || fmt == WL_SHM_FORMAT_ARGB8888 ||
            fmt == WL_SHM_FORMAT_XBGR8888 || fmt == WL_SHM_FORMAT_ABGR8888) {
            self->shmFormat_ = fmt;
            self->width_ = w;
            self->height_ = h;
            self->stride_ = stride;
            self->bufferReady_ = true;
        }
    }

    static void onFlags(void* data, zwlr_screencopy_frame_v1*, uint32_t flags) {
        auto* self = static_cast<WaylandScreencopyCapture*>(data);
        self->yInverted_ = (flags & ZWLR_SCREENCOPY_FRAME_V1_FLAGS_Y_INVERT) != 0;
    }

    static void onReady(void* data, zwlr_screencopy_frame_v1*, uint32_t, uint32_t, uint32_t) {
        static_cast<WaylandScreencopyCapture*>(data)->frameDone_ = true;
    }

    static void onFailed(void* data, zwlr_screencopy_frame_v1*) {
        static_cast<WaylandScreencopyCapture*>(data)->frameFailed_ = true;
    }

    static void onDamage(void*, zwlr_screencopy_frame_v1*, uint32_t, uint32_t, uint32_t, uint32_t) {}
    static void onLinuxDmabuf(void*, zwlr_screencopy_frame_v1*, uint32_t, uint32_t, uint32_t) {}
    static void onBufferDone(void* data, zwlr_screencopy_frame_v1*) {
        auto* self = static_cast<WaylandScreencopyCapture*>(data);
        if (!self->bufferReady_) self->frameFailed_ = true;
    }

    wl_display* display_ = nullptr;
    wl_registry* registry_ = nullptr;
    wl_shm* shm_ = nullptr;
    zwlr_screencopy_manager_v1* screencopy_ = nullptr;
    wl_output* output_ = nullptr;

    wl_buffer* wlBuffer_ = nullptr;
    uint8_t* shmPtr_ = nullptr;
    size_t shmSize_ = 0;
    uint32_t bufW_ = 0, bufH_ = 0, bufStride_ = 0, bufFmt_ = 0;

    uint32_t width_ = 0, height_ = 0, stride_ = 0, shmFormat_ = 0;
    bool bufferReady_ = false;
    bool frameDone_ = false;
    bool frameFailed_ = false;
    bool yInverted_ = false;
};

// ======================= X11 MIT-SHM Fallback =======================

class X11ShmCapture final : public IScreenCapture {
public:
    ~X11ShmCapture() override { cleanup(); }

    bool init(uint32_t /*targetFps*/) override {
        display_ = XOpenDisplay(nullptr);
        if (!display_) return false;
        if (!XShmQueryExtension(display_)) { cleanup(); return false; }

        int screen = DefaultScreen(display_);
        root_ = RootWindow(display_, screen);
        width_ = static_cast<uint32_t>(DisplayWidth(display_, screen));
        height_ = static_cast<uint32_t>(DisplayHeight(display_, screen));

        image_ = XShmCreateImage(display_, DefaultVisual(display_, screen),
                                 static_cast<unsigned int>(DefaultDepth(display_, screen)),
                                 ZPixmap, nullptr, &shmInfo_, width_, height_);
        if (!image_) { cleanup(); return false; }

        shmInfo_.shmid = shmget(IPC_PRIVATE,
                                static_cast<size_t>(image_->bytes_per_line) * static_cast<size_t>(image_->height),
                                IPC_CREAT | 0600);
        if (shmInfo_.shmid < 0) { cleanup(); return false; }

        shmInfo_.shmaddr = image_->data = static_cast<char*>(shmat(shmInfo_.shmid, nullptr, 0));
        shmInfo_.readOnly = False;
        if (shmInfo_.shmaddr == reinterpret_cast<char*>(-1)) { cleanup(); return false; }

        if (!XShmAttach(display_, &shmInfo_)) { cleanup(); return false; }
        shmAttached_ = true;
        return true;
    }

    uint32_t width() const override { return width_; }
    uint32_t height() const override { return height_; }
    const char* name() const override { return "x11-shm"; }

    bool captureFrame(CapturedFrame& out, int /*timeoutMs*/) override {
        if (!display_ || !image_ || !shmAttached_) return false;
        if (!XShmGetImage(display_, root_, image_, 0, 0, AllPlanes)) return false;
        out.data = reinterpret_cast<const uint8_t*>(image_->data);
        out.width = image_->width;
        out.height = image_->height;
        out.stride = image_->bytes_per_line;
        out.isRgbx = false;
        out.yInverted = false;
        return true;
    }

private:
    void cleanup() {
        if (shmAttached_ && display_) {
            XShmDetach(display_, &shmInfo_);
            shmAttached_ = false;
        }
        if (shmInfo_.shmaddr && shmInfo_.shmaddr != reinterpret_cast<char*>(-1)) {
            shmdt(shmInfo_.shmaddr);
            shmInfo_.shmaddr = nullptr;
        }
        if (shmInfo_.shmid >= 0) {
            shmctl(shmInfo_.shmid, IPC_RMID, nullptr);
            shmInfo_.shmid = -1;
        }
        if (image_) {
            image_->data = nullptr;
            XDestroyImage(image_);
            image_ = nullptr;
        }
        if (display_) {
            XCloseDisplay(display_);
            display_ = nullptr;
        }
    }

    Display* display_ = nullptr;
    Window root_ = 0;
    XImage* image_ = nullptr;
    XShmSegmentInfo shmInfo_{.shmseg = 0, .shmid = -1, .shmaddr = nullptr, .readOnly = False};
    bool shmAttached_ = false;
    uint32_t width_ = 0;
    uint32_t height_ = 0;
};

} // namespace

std::unique_ptr<IScreenCapture> createPlatformCapture() {
    auto wl = std::make_unique<WaylandScreencopyCapture>();
    if (std::getenv("WAYLAND_DISPLAY")) {
        return wl;
    }
    return std::make_unique<X11ShmCapture>();
}

} // namespace qtalk::screen
