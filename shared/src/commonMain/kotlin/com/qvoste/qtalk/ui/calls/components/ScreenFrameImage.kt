package com.qvoste.qtalk.ui.calls.components

import androidx.compose.ui.graphics.ImageBitmap
import com.qvoste.qtalk.voip.ScreenFrame

internal expect fun decodeScreenFrame(frame: ScreenFrame): ImageBitmap?
