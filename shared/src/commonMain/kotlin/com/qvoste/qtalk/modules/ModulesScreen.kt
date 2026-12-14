package com.qvoste.qtalk.modules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qvoste.qtalk.ui.calls.i18n.uiText
import com.qvoste.qtalk.ui.calls.theme.*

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
        modifier.fillMaxHeight().padding(start = 38.dp, top = 16.dp, end = 18.dp, bottom = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "‹ ${uiText("Назад")}",
                color = Primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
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
        Spacer(Modifier.height(20.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            items(modules, key = QTalkModuleInfo::id) { module ->
                ModuleCard(
                    module = module,
                    onInstall = { onInstall(module.id) },
                    onToggleEnabled = { onToggleEnabled(module.id, it) },
                    onUninstall = { onUninstall(module.id) }
                )
            }
        }
    }
}

@Composable
private fun ModuleCard(
    module: QTalkModuleInfo,
    onInstall: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onUninstall: () -> Unit
) {
    val (statusLabel, statusColor, statusBg) = when (module.status) {
        ModuleStatus.INSTALLED -> Triple(uiText("Активен"), Online, Online.copy(alpha = 0.14f))
        ModuleStatus.DISABLED -> Triple(uiText("Выключен"), TextSecondary, DividerColor.copy(alpha = 0.5f))
        ModuleStatus.INSTALLING -> Triple(uiText("Установка…"), Primary, Primary.copy(alpha = 0.14f))
        ModuleStatus.NOT_INSTALLED -> Triple(uiText("Не установлен"), TextSecondary, DividerColor.copy(alpha = 0.5f))
        ModuleStatus.ERROR -> Triple(uiText("Ошибка"), Danger, Danger.copy(alpha = 0.14f))
    }

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ControlBackground)
            .border(1.dp, if (module.isActive) Primary.copy(alpha = 0.5f) else DividerColor, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                uiText(module.name),
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Box(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(DividerColor.copy(alpha = 0.5f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                Text("v${module.version}", color = TextSecondary, fontSize = 10.sp)
            }
            Box(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(statusBg)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(statusLabel, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            }
        }

        Text(uiText(module.description), color = TextSecondary, fontSize = 12.sp)

        val metaParts = buildList {
            add("${uiText("Размер")}: ${module.sizeLabel}")
            if (module.bundled) add(uiText("Предустановлен"))
            if (module.activeBackend.isNotBlank() && module.status in setOf(ModuleStatus.INSTALLED, ModuleStatus.DISABLED)) {
                add("${uiText("Кодек")}: ${module.activeBackend}")
            }
        }
        Text(metaParts.joinToString("  •  "), color = TextSecondary, fontSize = 11.sp)

        module.error?.let { err ->
            Text(uiText(err), color = Danger, fontSize = 11.sp)
        }

        HorizontalDivider(color = DividerColor.copy(alpha = 0.6f))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (module.status == ModuleStatus.INSTALLED || module.status == ModuleStatus.DISABLED) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Switch(
                        checked = module.enabled,
                        onCheckedChange = onToggleEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Primary,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = DividerColor
                        )
                    )
                    Text(
                        uiText(if (module.enabled) "Модуль включён" else "Модуль выключен"),
                        color = TextPrimary,
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.height(30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(Danger.copy(alpha = 0.14f))
                        .clickable(onClick = onUninstall)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(uiText("Удалить"), color = Danger, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            } else {
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.height(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Primary.copy(alpha = 0.14f))
                        .clickable(enabled = module.status != ModuleStatus.INSTALLING, onClick = onInstall)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        uiText(if (module.status == ModuleStatus.INSTALLING) "Установка…" else "Установить"),
                        color = Primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
