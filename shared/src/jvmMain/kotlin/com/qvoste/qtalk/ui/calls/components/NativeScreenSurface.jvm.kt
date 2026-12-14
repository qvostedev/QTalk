package com.qvoste.qtalk.ui.calls.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Heavyweight SwingPanel HWND/XID swapchain attachment conflicts with Compose/Skia's own
 * D3D11/OpenGL window compositing on Windows Dialogs. Returning false uses the decoupled
 * Skia GPU ImageBitmap path backed by NativeScreenBridge's reusable DirectByteBuffer.
 */
@Composable
internal actual fun NativeScreenSurface(
    viewerHandle: Long,
    modifier: Modifier
): Boolean = false
