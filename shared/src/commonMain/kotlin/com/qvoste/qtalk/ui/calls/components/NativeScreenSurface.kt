package com.qvoste.qtalk.ui.calls.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Renders a native GPU-accelerated video surface (D3D11 SwapChain on Windows,
 * GLX/OpenGL on Linux) attached directly to the active native viewer handle.
 * Returns true if the native surface is active and rendered, false if Compose fallback should be used.
 */
@Composable
internal expect fun NativeScreenSurface(
    viewerHandle: Long,
    modifier: Modifier = Modifier
): Boolean
