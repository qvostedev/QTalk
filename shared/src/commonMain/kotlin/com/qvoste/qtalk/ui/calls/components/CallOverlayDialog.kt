package com.qvoste.qtalk.ui.calls.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.qvoste.qtalk.ui.calls.theme.DividerColor
import com.qvoste.qtalk.ui.calls.theme.TextPrimary

internal val CallOverlayTint = Color(0xD9090B0D)
internal val CallOverlayBlur = 8.dp
val LocalCallBackdropVisibility = staticCompositionLocalOf<(Int) -> Unit> { {} }

/** Uses the call backdrop, without the additional black scrim of a platform dialog. */
@Composable
internal fun CallOverlayDialog(
    onDismissRequest: () -> Unit,
    containerColor: Color,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit
) {
    val visibility = LocalCallBackdropVisibility.current
    val shape = RoundedCornerShape(18.dp)
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val animAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "callOverlayDialogAlpha"
    )
    val animScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.95f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "callOverlayDialogScale"
    )

    DisposableEffect(visibility) { visibility(1); onDispose { visibility(-1) } }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = animAlpha }
            .background(CallOverlayTint)
            .clickable(onClick = onDismissRequest)
    ) {
        Popup(
            alignment = Alignment.Center,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true)
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(0.92f)
                    .graphicsLayer {
                        alpha = animAlpha
                        scaleX = animScale
                        scaleY = animScale
                    }
                    .border(1.dp, DividerColor, shape),
                shape = shape,
                color = containerColor
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(Modifier.weight(1f)) {
                            CompositionLocalProvider(
                                LocalContentColor provides TextPrimary,
                                LocalTextStyle provides TextStyle(
                                    color = TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            ) {
                                title()
                            }
                        }
                        QTalkCloseButton(onClick = onDismissRequest)
                    }
                    text()
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
}
