package com.qvoste.qtalk.support

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qvoste.qtalk.ui.calls.components.QTalkButton
import com.qvoste.qtalk.ui.calls.components.QTalkButtonVariant
import com.qvoste.qtalk.ui.calls.components.QTalkTextField
import com.qvoste.qtalk.ui.calls.i18n.uiText
import com.qvoste.qtalk.ui.calls.theme.*
import kotlinx.coroutines.launch

@Composable
fun SupportScreen(
    session: SupportSession = LocalSupportSession.current,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by session.state.collectAsState()
    val scope = rememberCoroutineScope()
    val editable = !state.busy && state.receipt == null
    val improvement = state.draft.kind == SupportKind.IMPROVEMENT

    Column(
        modifier
            .fillMaxSize()
            .background(AppBackground)
            .padding(start = 38.dp, top = 16.dp, end = 24.dp, bottom = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "← ${uiText("Назад")}",
                color = Primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onBack)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
            Text(
                uiText("Техническая поддержка"),
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(18.dp))

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            val wide = maxWidth >= 640.dp

            @Composable
            fun FormCard(cardModifier: Modifier) {
                Column(
                    cardModifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(ControlBackground)
                        .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                uiText("Заголовок *"),
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${state.draft.title.length}/160",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        QTalkTextField(
                            value = state.draft.title,
                            onValueChange = { value -> session.edit { it.copy(title = value.take(160)) } },
                            placeholder = uiText("Кратко опишите суть обращения"),
                            enabled = editable,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            fieldModifier = Modifier.testTag("support-title")
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                uiText("Описание *"),
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${state.draft.description.length}/12000",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        QTalkTextField(
                            value = state.draft.description,
                            onValueChange = { value -> session.edit { it.copy(description = value.take(12000)) } },
                            placeholder = uiText("Опишите шаги воспроизведения или идею…"),
                            enabled = editable,
                            singleLine = false,
                            minLines = 7,
                            maxLines = 14,
                            modifier = Modifier.fillMaxWidth(),
                            fieldModifier = Modifier.testTag("support-description")
                        )
                    }

                    if (state.busy) {
                        LinearProgressIndicator(
                            Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = Primary,
                            trackColor = DividerColor
                        )
                        Text(uiText(state.stage.text), color = TextSecondary, fontSize = 12.sp)
                    }

                    state.error?.let {
                        Text(
                            uiText(it.text),
                            color = Danger,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("support-error")
                        )
                    }

                    state.receipt?.let { receipt ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Online.copy(alpha = 0.12f))
                                .border(1.dp, Online.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                uiText("Обращение принято:") + " " + receipt.ticketId.replace(Regex("^QTK-(?=\\d{5,}$)"), "№"),
                                color = Online,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { session.edit { SupportDraft(kind = state.draft.kind) } },
                                enabled = !state.busy
                            ) {
                                Text(uiText("Новое обращение"), color = Primary, fontSize = 12.sp)
                            }
                        }
                    }

                    QTalkButton(
                        text = uiText("Отправить в поддержку"),
                        onClick = { scope.launch { session.send() } },
                        variant = QTalkButtonVariant.PRIMARY,
                        enabled = state.draft.canSend && editable,
                        modifier = Modifier.fillMaxWidth().testTag("support-send")
                    )
                }
            }

            @Composable
            fun SideCards(sideModifier: Modifier) {
                Column(sideModifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // (a) Тип обращения
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ControlBackground)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            uiText("Тип обращения"),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        for (kind in SupportKind.entries) {
                            val selected = state.draft.kind == kind
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Primary.copy(alpha = 0.14f) else AppBackground)
                                    .border(
                                        1.dp,
                                        if (selected) Primary.copy(alpha = 0.4f) else DividerColor,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .selectable(
                                        selected = selected,
                                        enabled = editable,
                                        role = Role.RadioButton,
                                        onClick = { session.edit { it.copy(kind = kind) } }
                                    )
                                    .testTag("support-kind-" + kind.name.lowercase())
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (selected) 5.dp else 1.5.dp,
                                            color = if (selected) Primary else DividerColor,
                                            shape = CircleShape
                                        )
                                )
                                Text(
                                    uiText(kind.title),
                                    color = if (selected) TextPrimary else TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
                                )
                            }
                        }
                    }

                    // (b) Скриншот
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ControlBackground)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            uiText("Скриншот"),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                        QTalkButton(
                            text = uiText("Добавить скриншот (PNG / JPEG)"),
                            onClick = { scope.launch { session.chooseScreenshot() } },
                            variant = QTalkButtonVariant.SECONDARY,
                            enabled = editable,
                            modifier = Modifier.fillMaxWidth().testTag("support-attach")
                        )
                        state.draft.attachment?.let { attachment ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AppBackground)
                                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    attachment.filename,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    uiText("Удалить скриншот"),
                                    color = Danger,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(enabled = editable) { session.edit { it.copy(attachment = null) } }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    // (c) Автоматический сбор журналов QTalk
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ControlBackground)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            uiText("Автоматический сбор журналов QTalk"),
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            uiText(
                                if (improvement)
                                    "Предложение отправляется без диагностических данных. Проверьте текст и скриншот перед отправкой."
                                else
                                    "К обращению автоматически приложат ограниченный архив очищенных журналов QTalk."
                            ),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.testTag("support-note")
                        )
                    }
                }
            }

            if (wide) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    FormCard(Modifier.weight(1.35f))
                    SideCards(Modifier.weight(1f))
                }
            } else {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FormCard(Modifier.fillMaxWidth())
                    SideCards(Modifier.fillMaxWidth())
                }
            }
        }
    }
}
