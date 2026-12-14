#include "../core/engine.h"

#include <jni.h>
#include <jawt.h>
#include <jawt_md.h>

#include <cstdint>
#include <sstream>
#include <string>

using namespace qtalk::screen;

namespace {

uintptr_t extractCanvasNativeHandle(JNIEnv* env, jobject canvas) {
    if (!canvas) return 0;
    JAWT awt{};
    awt.version = JAWT_VERSION_9;
    if (!JAWT_GetAWT(env, &awt)) {
        awt.version = JAWT_VERSION_1_4;
        if (!JAWT_GetAWT(env, &awt)) return 0;
    }

    JAWT_DrawingSurface* ds = awt.GetDrawingSurface(env, canvas);
    if (!ds) return 0;

    uintptr_t handle = 0;
    jint lock = ds->Lock(ds);
    if ((lock & JAWT_LOCK_ERROR) == 0) {
        JAWT_DrawingSurfaceInfo* dsi = ds->GetDrawingSurfaceInfo(ds);
        if (dsi && dsi->platformInfo) {
#ifdef _WIN32
            auto* winInfo = static_cast<JAWT_Win32DrawingSurfaceInfo*>(dsi->platformInfo);
            handle = reinterpret_cast<uintptr_t>(winInfo->hwnd);
#elif defined(__linux__)
            auto* x11Info = static_cast<JAWT_X11DrawingSurfaceInfo*>(dsi->platformInfo);
            handle = static_cast<uintptr_t>(x11Info->drawable);
#endif
        }
        if (dsi) ds->FreeDrawingSurfaceInfo(dsi);
        ds->Unlock(ds);
    }
    awt.FreeDrawingSurface(ds);
    return handle;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeStartHost(
    JNIEnv* /*env*/, jclass /*cls*/, jint maxWidth, jint targetFps, jint bitrateKbps
) {
    auto* host = new ScreenHostSession();
    if (!host->start(static_cast<uint32_t>(maxWidth), static_cast<uint32_t>(targetFps), static_cast<uint32_t>(bitrateKbps))) {
        delete host;
        return 0;
    }
    return reinterpret_cast<jlong>(host);
}

JNIEXPORT jint JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeHostPort(
    JNIEnv* /*env*/, jclass /*cls*/, jlong handle
) {
    auto* host = reinterpret_cast<ScreenHostSession*>(handle);
    return host ? static_cast<jint>(host->port()) : 0;
}

JNIEXPORT void JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeHostStop(
    JNIEnv* /*env*/, jclass /*cls*/, jlong handle
) {
    auto* host = reinterpret_cast<ScreenHostSession*>(handle);
    if (host) {
        host->stop();
        delete host;
    }
}

JNIEXPORT jlong JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeHostCopyPreview(
    JNIEnv* env, jclass /*cls*/, jlong handle, jlong lastSeq, jobject directBuffer, jintArray outDims
) {
    auto* host = reinterpret_cast<ScreenHostSession*>(handle);
    if (!host || !directBuffer || !outDims) return 0;
    auto* dst = static_cast<uint8_t*>(env->GetDirectBufferAddress(directBuffer));
    jlong cap = env->GetDirectBufferCapacity(directBuffer);
    if (!dst || cap <= 0) return 0;

    uint64_t seq = static_cast<uint64_t>(lastSeq);
    int w = 0, h = 0;
    if (!host->copyPreviewFrame(seq, dst, static_cast<size_t>(cap), w, h)) {
        return 0;
    }
    jint dims[2] = {w, h};
    env->SetIntArrayRegion(outDims, 0, 2, dims);
    return static_cast<jlong>(seq);
}

JNIEXPORT jstring JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeHostStats(
    JNIEnv* env, jclass /*cls*/, jlong handle
) {
    auto* host = reinterpret_cast<ScreenHostSession*>(handle);
    if (!host) return env->NewStringUTF("");
    HostStats s = host->stats();
    std::ostringstream oss;
    oss << "capture=" << s.captureName
        << " encoder=" << s.encoderName
        << " dims=" << s.width << "x" << s.height
        << " fps=" << s.encodedFps
        << " kbps=" << s.kbps
        << " viewers=" << s.viewerCount
        << " pli=" << s.pliCount;
    return env->NewStringUTF(oss.str().c_str());
}

JNIEXPORT jlong JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeStartViewer(
    JNIEnv* env, jclass /*cls*/, jstring hostIp, jint hostPort
) {
    if (!hostIp || hostPort <= 0 || hostPort > 65535) return 0;
    const char* ipChars = env->GetStringUTFChars(hostIp, nullptr);
    if (!ipChars) return 0;
    std::string ip(ipChars);
    env->ReleaseStringUTFChars(hostIp, ipChars);

    auto* viewer = new ScreenViewerSession();
    if (!viewer->start(ip, static_cast<uint16_t>(hostPort))) {
        delete viewer;
        return 0;
    }
    return reinterpret_cast<jlong>(viewer);
}

JNIEXPORT void JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeViewerStop(
    JNIEnv* /*env*/, jclass /*cls*/, jlong handle
) {
    auto* viewer = reinterpret_cast<ScreenViewerSession*>(handle);
    if (viewer) {
        viewer->stop();
        delete viewer;
    }
}

JNIEXPORT jboolean JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeViewerAttachCanvas(
    JNIEnv* env, jclass /*cls*/, jlong handle, jobject canvas
) {
    auto* viewer = reinterpret_cast<ScreenViewerSession*>(handle);
    if (!viewer || !canvas) return JNI_FALSE;
    uintptr_t nativeWin = extractCanvasNativeHandle(env, canvas);
    if (nativeWin == 0) return JNI_FALSE;
    return viewer->attachSurface(nativeWin) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeViewerDetachSurface(
    JNIEnv* /*env*/, jclass /*cls*/, jlong handle
) {
    auto* viewer = reinterpret_cast<ScreenViewerSession*>(handle);
    if (viewer) viewer->detachSurface();
}

JNIEXPORT jlong JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeViewerCopyFrame(
    JNIEnv* env, jclass /*cls*/, jlong handle, jlong lastSeq, jobject directBuffer, jintArray outDims
) {
    auto* viewer = reinterpret_cast<ScreenViewerSession*>(handle);
    if (!viewer || !directBuffer || !outDims) return 0;
    auto* dst = static_cast<uint8_t*>(env->GetDirectBufferAddress(directBuffer));
    jlong cap = env->GetDirectBufferCapacity(directBuffer);
    if (!dst || cap <= 0) return 0;

    uint64_t seq = static_cast<uint64_t>(lastSeq);
    int w = 0, h = 0;
    if (!viewer->copyLatestFrame(seq, dst, static_cast<size_t>(cap), w, h)) {
        return 0;
    }
    jint dims[2] = {w, h};
    env->SetIntArrayRegion(outDims, 0, 2, dims);
    return static_cast<jlong>(seq);
}

JNIEXPORT jstring JNICALL Java_com_qvoste_qtalk_voip_NativeScreenBridge_nativeViewerStats(
    JNIEnv* env, jclass /*cls*/, jlong handle
) {
    auto* viewer = reinterpret_cast<ScreenViewerSession*>(handle);
    if (!viewer) return env->NewStringUTF("");
    ViewerStats s = viewer->stats();
    std::ostringstream oss;
    oss << "decoder=" << s.decoderName
        << " render=" << s.renderName
        << " dims=" << s.width << "x" << s.height
        << " decodedFps=" << s.decodedFps
        << " renderedFps=" << s.renderedFps
        << " kbps=" << s.kbps
        << " rttMs=" << s.rttMs
        << " loss=" << s.packetLossCount
        << " fec=" << s.fecRecoveredCount
        << " pli=" << s.pliSentCount
        << " stalledMs=" << s.stalledMs;
    return env->NewStringUTF(oss.str().c_str());
}

} // extern "C"
