#include "../core/engine.h"

#include <GL/gl.h>
#include <GL/glx.h>
#include <X11/Xlib.h>

#include <algorithm>
#include <memory>

namespace qtalk::screen {

namespace {

class GlxNativeRenderer final : public INativeRenderer {
public:
    ~GlxNativeRenderer() override { detach(); }

    bool attach(uintptr_t nativeHandle) override {
        detach();
        if (nativeHandle == 0) return false;

        display_ = XOpenDisplay(nullptr);
        if (!display_) return false;

        window_ = static_cast<Window>(nativeHandle);
        XWindowAttributes wa{};
        if (!XGetWindowAttributes(display_, window_, &wa)) {
            detach();
            return false;
        }

        int screen = DefaultScreen(display_);
        int attribs[] = {
            GLX_RGBA,
            GLX_DOUBLEBUFFER,
            GLX_RED_SIZE, 8,
            GLX_GREEN_SIZE, 8,
            GLX_BLUE_SIZE, 8,
            None
        };
        XVisualInfo* vi = glXChooseVisual(display_, screen, attribs);
        if (!vi) {
            detach();
            return false;
        }

        glCtx_ = glXCreateContext(display_, vi, nullptr, GL_TRUE);
        XFree(vi);
        if (!glCtx_) {
            detach();
            return false;
        }

        if (!glXMakeCurrent(display_, window_, glCtx_)) {
            detach();
            return false;
        }

        glGenTextures(1, &texture_);
        glBindTexture(GL_TEXTURE_2D, texture_);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

        // Release context from attach thread so decode/present thread can bind it.
        glXMakeCurrent(display_, None, nullptr);
        attached_ = true;
        return true;
    }

    void detach() override {
        attached_ = false;
        if (display_ && glCtx_) {
            if (glXMakeCurrent(display_, window_, glCtx_)) {
                if (texture_) {
                    glDeleteTextures(1, &texture_);
                    texture_ = 0;
                }
                glXMakeCurrent(display_, None, nullptr);
            }
            glXDestroyContext(display_, glCtx_);
            glCtx_ = nullptr;
        }
        if (display_) {
            XCloseDisplay(display_);
            display_ = nullptr;
        }
        window_ = 0;
        texW_ = texH_ = 0;
    }

    bool isAttached() const override { return attached_; }

    bool presentBgra(const uint8_t* bgra, int width, int height, int stride) override {
        if (!attached_ || !display_ || !glCtx_ || !bgra || width <= 0 || height <= 0) return false;
        if (!glXMakeCurrent(display_, window_, glCtx_)) return false;

        XWindowAttributes wa{};
        if (!XGetWindowAttributes(display_, window_, &wa) || wa.width <= 0 || wa.height <= 0) {
            glXMakeCurrent(display_, None, nullptr);
            return false;
        }

        glViewport(0, 0, wa.width, wa.height);
        glClearColor(0.05f, 0.06f, 0.08f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT);

        glEnable(GL_TEXTURE_2D);
        glBindTexture(GL_TEXTURE_2D, texture_);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, stride / 4);

        if (texW_ != width || texH_ != height) {
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_BGRA, GL_UNSIGNED_BYTE, bgra);
            texW_ = width;
            texH_ = height;
        } else {
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, GL_BGRA, GL_UNSIGNED_BYTE, bgra);
        }
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);

        // Aspect-ratio-preserving letterbox quad
        const float winAspect = static_cast<float>(wa.width) / static_cast<float>(wa.height);
        const float vidAspect = static_cast<float>(width) / static_cast<float>(height);
        float sx = 1.0f, sy = 1.0f;
        if (winAspect > vidAspect) {
            sx = vidAspect / winAspect;
        } else {
            sy = winAspect / vidAspect;
        }

        glMatrixMode(GL_PROJECTION);
        glLoadIdentity();
        glMatrixMode(GL_MODELVIEW);
        glLoadIdentity();

        glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        glBegin(GL_QUADS);
        glTexCoord2f(0.0f, 1.0f); glVertex2f(-sx, -sy);
        glTexCoord2f(1.0f, 1.0f); glVertex2f( sx, -sy);
        glTexCoord2f(1.0f, 0.0f); glVertex2f( sx,  sy);
        glTexCoord2f(0.0f, 0.0f); glVertex2f(-sx,  sy);
        glEnd();

        glXSwapBuffers(display_, window_);
        glXMakeCurrent(display_, None, nullptr);
        return true;
    }

    const char* name() const override { return "glx-opengl"; }

private:
    Display* display_ = nullptr;
    Window window_ = 0;
    GLXContext glCtx_ = nullptr;
    GLuint texture_ = 0;
    int texW_ = 0, texH_ = 0;
    bool attached_ = false;
};

} // namespace

std::unique_ptr<INativeRenderer> createPlatformRenderer() {
    return std::make_unique<GlxNativeRenderer>();
}

} // namespace qtalk::screen
