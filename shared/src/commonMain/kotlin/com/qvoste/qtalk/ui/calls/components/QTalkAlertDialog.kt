package com.qvoste.qtalk.ui.calls.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qvoste.qtalk.ui.calls.theme.ControlBackground
import com.qvoste.qtalk.ui.calls.theme.DividerColor
import com.qvoste.qtalk.ui.calls.theme.TextPrimary

val LocalModalVisibility = staticCompositionLocalOf<(Int) -> Unit> { {} }

@Composable
internal fun ModalPresence() {
    val callback = LocalModalVisibility.current
    DisposableEffect(callback) { callback(1); onDispose { callback(-1) } }
}

@Composable
internal fun QTalkAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = ControlBackground
) {
    val shape = RoundedCornerShape(18.dp)
    ModalPresence()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = modifier
                .widthIn(min = 320.dp, max = 460.dp)
                .fillMaxWidth(0.92f)
                .clip(shape)
                .background(containerColor)
                .border(1.dp, DividerColor, shape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (icon != null) {
                    icon()
                }
                Box(Modifier.weight(1f)) {
                    if (title != null) {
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
                }
                QTalkCloseButton(onClick = onDismissRequest)
            }

            if (text != null) {
                Box(Modifier.fillMaxWidth()) {
                    text()
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (dismissButton != null) {
                    dismissButton()
                }
                confirmButton()
            }
        }
    }
}
