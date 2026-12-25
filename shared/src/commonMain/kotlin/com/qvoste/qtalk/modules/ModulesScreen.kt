package com.qvoste.qtalk.modules

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qvoste.qtalk.ui.calls.components.QTalkButton
import com.qvoste.qtalk.ui.calls.components.QTalkButtonVariant
import com.qvoste.qtalk.ui.calls.components.QTalkToggle
import com.qvoste.qtalk.ui.calls.i18n.uiText
import com.qvoste.qtalk.ui.calls.theme.*
import org.jetbrains.compose.resources.painterResource
import qtalk.shared.generated.resources.Res
import qtalk.shared.generated.resources.icon_screen_share

@Composable
internal fun ModulesScreen(
    modules: List<QTalkModuleInfo>,
    onInstall: (String) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onUninstall: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxHeight()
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
                uiText("Модули"),
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            uiText("Дополнительные модули расширяют возможности QTalk. Сейчас предустановленные модули работают локально без загрузки с GitHub."),
            color = TextSecondary,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(18.dp))

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = if (maxWidth >= 560.dp) 2 else 1
            val rows = modules.chunked(columns)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(rows, key = { row -> row.joinToString("|") { it.id } }) { rowModules ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        rowModules.forEach { module ->
                            ModuleTileCard(
                                module = module,
                                onInstall = { onInstall(module.id) },
                                onToggleEnabled = { onToggleEnabled(module.id, it) },
                                onUninstall = { onUninstall(module.id) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (rowModules.size < columns) {
                            Spacer(Modifier.weight((columns - rowModules.size).toFloat()))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModuleTileCard(
    module: QTalkModuleInfo,
    onInstall: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onUninstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (statusLabel, statusColor, statusBg) = when (module.status) {
        ModuleStatus.INSTALLED -> Triple(uiText("Активен"), Online, Online.copy(alpha = 0.14f))
        ModuleStatus.DISABLED -> Triple(uiText("Отключён"), TextSecondary, AppBackground)
        ModuleStatus.INSTALLING -> Triple(uiText("Установка…"), Primary, Primary.copy(alpha = 0.14f))
        ModuleStatus.NOT_INSTALLED -> Triple(uiText("Не установлен"), TextSecondary, AppBackground)
        ModuleStatus.ERROR -> Triple(uiText("Ошибка"), Danger, Danger.copy(alpha = 0.14f))
    }

    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ControlBackground)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppBackground)
                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(Res.drawable.icon_screen_share),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(Primary)
                )
            }
            Text(
                uiText(module.name),
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(statusLabel, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            }
        }

        Text(
            uiText(module.description),
            color = TextSecondary,
            fontSize = 12.sp
        )

        val chips = buildList {
            add("v${module.version}")
            add(module.sizeLabel)
            if (module.bundled) add(uiText("Предустановлен"))
            if (module.activeBackend.isNotBlank() && module.status in setOf(ModuleStatus.INSTALLED, ModuleStatus.DISABLED)) {
                add("${uiText("Кодек")}: ${module.activeBackend}")
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chips.forEach { chip ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(AppBackground)
                        .border(1.dp, DividerColor, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        chip,
                        color = TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = if (chip.startsWith("v") || chip.contains(":")) FontFamily.Monospace else FontFamily.Default
                    )
                }
            }
        }

        module.error?.let { err ->
            Text(uiText(err), color = Danger, fontSize = 11.sp)
        }

        HorizontalDivider(color = DividerColor, thickness = 1.dp)

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (module.status == ModuleStatus.INSTALLED || module.status == ModuleStatus.DISABLED) {
                QTalkToggle(
                    checked = module.enabled,
                    onCheckedChange = onToggleEnabled
                )
                Text(
                    uiText(if (module.enabled) "Модуль включён" else "Модуль выключен"),
                    color = TextPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f)
                )
                QTalkButton(
                    text = uiText("Удалить"),
                    onClick = onUninstall,
                    variant = QTalkButtonVariant.DANGER
                )
            } else {
                Spacer(Modifier.weight(1f))
                QTalkButton(
                    text = uiText(if (module.status == ModuleStatus.INSTALLING) "Установка…" else "Установить"),
                    onClick = onInstall,
                    variant = QTalkButtonVariant.PRIMARY,
                    enabled = module.status != ModuleStatus.INSTALLING
                )
            }
        }
    }
}
