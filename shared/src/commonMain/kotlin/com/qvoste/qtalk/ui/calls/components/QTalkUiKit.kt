package com.qvoste.qtalk.ui.calls.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qvoste.qtalk.ui.calls.theme.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

internal enum class QTalkButtonVariant {
    PRIMARY,
    SECONDARY,
    DANGER
}

@Composable
internal fun QTalkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: QTalkButtonVariant = QTalkButtonVariant.PRIMARY,
    enabled: Boolean = true,
    leadingIcon: DrawableResource? = null
) {
    val shape = RoundedCornerShape(10.dp)
    val bgColor = when (variant) {
        QTalkButtonVariant.PRIMARY -> if (enabled) Primary else Primary.copy(alpha = 0.4f)
        QTalkButtonVariant.SECONDARY -> AppBackground
        QTalkButtonVariant.DANGER -> Danger.copy(alpha = if (enabled) 0.14f else 0.07f)
    }
    val borderColor = when (variant) {
        QTalkButtonVariant.PRIMARY -> Color.Transparent
        QTalkButtonVariant.SECONDARY -> DividerColor
        QTalkButtonVariant.DANGER -> Danger.copy(alpha = if (enabled) 0.4f else 0.2f)
    }
    val contentColor = when (variant) {
        QTalkButtonVariant.PRIMARY -> OnPrimary.copy(alpha = if (enabled) 1f else 0.7f)
        QTalkButtonVariant.SECONDARY -> TextPrimary.copy(alpha = if (enabled) 1f else 0.45f)
        QTalkButtonVariant.DANGER -> Danger.copy(alpha = if (enabled) 1f else 0.45f)
    }
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(shape)
            .background(bgColor)
            .then(if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        if (leadingIcon != null) {
            Image(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                colorFilter = ColorFilter.tint(contentColor)
            )
        }
        Text(
            text = text,
            color = contentColor,
            fontSize = 12.sp,
            fontWeight = if (variant == QTalkButtonVariant.SECONDARY) FontWeight.Medium else FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun QTalkCloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(AppBackground)
            .border(1.dp, DividerColor, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text("✕", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun QTalkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    leadingIcon: DrawableResource? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val borderColor = if (focused) Primary else DividerColor

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = if (focused) Primary else TextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (singleLine) 38.dp else (minLines * 20 + 18).dp)
                .clip(shape)
                .background(AppBackground)
                .border(1.dp, borderColor, shape)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingIcon != null) {
                Image(
                    painter = painterResource(leadingIcon),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    colorFilter = ColorFilter.tint(if (focused) Primary else TextSecondary)
                )
            }
            Box(Modifier.weight(1f), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (value.isEmpty() && !placeholder.isNullOrBlank()) {
                    Text(
                        text = placeholder,
                        color = TextSecondary.copy(alpha = 0.6f),
                        fontSize = 12.sp,
                        maxLines = if (singleLine) 1 else 2
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    textStyle = TextStyle(
                        color = TextPrimary.copy(alpha = if (enabled) 1f else 0.5f),
                        fontSize = 12.sp
                    ),
                    cursorBrush = SolidColor(Primary),
                    modifier = fieldModifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
        }
    }
}

@Composable
internal fun QTalkToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val trackColor = if (checked) Primary else AppBackground
    val borderColor = if (checked) Primary else DividerColor
    val thumbColor = if (checked) Color.White else TextSecondary

    Box(
        modifier = modifier
            .size(width = 38.dp, height = 22.dp)
            .clip(CircleShape)
            .background(trackColor.copy(alpha = if (enabled) 1f else 0.5f))
            .border(1.dp, borderColor.copy(alpha = if (enabled) 1f else 0.5f), CircleShape)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(
            Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QTalkSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    showCenterTick: Boolean = false
) {
    val activeTrackColor = Primary
    val inactiveTrackColor = DividerColor
    val thumbBorderColor = ControlBackground
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    Box(modifier = modifier.height(24.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().height(16.dp)) {
            val centerY = size.height / 2f
            val trackStroke = 4.dp.toPx()
            val thumbRadius = 7.dp.toPx()
            val usableWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
            val startX = thumbRadius
            val endX = size.width - thumbRadius
            val thumbX = startX + usableWidth * fraction

            drawLine(
                color = inactiveTrackColor,
                start = Offset(startX, centerY),
                end = Offset(endX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round
            )
            if (showCenterTick) {
                val midX = startX + usableWidth * 0.5f
                drawLine(
                    color = inactiveTrackColor.copy(alpha = 0.95f),
                    start = Offset(midX, centerY - 5.dp.toPx()),
                    end = Offset(midX, centerY + 5.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            drawLine(
                color = activeTrackColor,
                start = Offset(startX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = thumbBorderColor,
                radius = thumbRadius + 1.dp.toPx(),
                center = Offset(thumbX, centerY)
            )
            drawCircle(
                color = activeTrackColor,
                radius = thumbRadius,
                center = Offset(thumbX, centerY)
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.fillMaxSize().alpha(0f),
            thumb = { Box(Modifier.size(14.dp)) },
            track = { Box(Modifier.fillMaxWidth().height(4.dp)) }
        )
    }
}

@Composable
internal fun QTalkDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 440.dp,
    containerColor: Color = ControlBackground,
    headerContent: (@Composable () -> Unit)? = null,
    footer: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    ModalPresence()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = modifier
                .widthIn(max = maxWidth)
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
                if (headerContent != null) {
                    Box(Modifier.weight(1f)) { headerContent() }
                } else {
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }
                QTalkCloseButton(onClick = onDismissRequest)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )

            if (footer != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = footer
                )
            }
        }
    }
}
