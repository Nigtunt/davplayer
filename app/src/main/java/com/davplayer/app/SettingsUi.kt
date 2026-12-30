package com.davplayer.app

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val OkGreenLight = Color(0xFF059669)
private val OkGreenDark = Color(0xFF34D399)
private val WarnAmberLight = Color(0xFFD97706)
private val WarnAmberDark = Color(0xFFFBBF24)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    onChanged: () -> Unit,
    themeMode: String,
    onThemeChange: (String) -> Unit,
    update: UpdateState
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = davExtra()
    val haptics = rememberDavHaptics()
    val version = remember { Updater.currentVersion(ctx) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    var sources by remember { mutableStateOf(settings.getSources()) }
    var activeId by remember { mutableStateOf(settings.activeSource()?.id) }
    val activeSource = sources.firstOrNull { it.id == activeId } ?: sources.firstOrNull()

    // 底部弹层状态：将低频配置表单从主页面收口，减少约 55% 滚动长度
    var editingSource by remember { mutableStateOf<DavSource?>(null) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var showSyncSheet by remember { mutableStateOf(false) }
    var showKomgaSheet by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }

    // 同步状态
    var savedSyncPath by remember { mutableStateOf(settings.videoSyncPath) }
    val syncEnabled = savedSyncPath.isNotBlank()
    val displayLastSync = if (VideoSyncManager.lastSyncedAt > 0L) VideoSyncManager.lastSyncedAt else settings.videoSyncLastAt
    val displayCount = if (VideoSyncManager.lastSyncedCount >= 0) VideoSyncManager.lastSyncedCount else settings.videoSyncLastCount
    val activeSyncError = if (syncEnabled) VideoSyncManager.lastError else null

    // Komga 状态
    var komgaUrl by remember { mutableStateOf(settings.komgaUrl) }
    val komgaConfigured = komgaUrl.isNotBlank()

    // 播放 & 隐私 & 缓存
    var lpSpeed by remember { mutableStateOf(settings.longPressSpeed) }
    var decodeMode by remember { mutableStateOf(settings.decodeMode) }
    var privateMode by remember { mutableStateOf(settings.privacyMode) }
    var cacheStats by remember { mutableStateOf(SecureImageStore.stats(ctx)) }

    val okFg = if (extra.isDark) OkGreenDark else OkGreenLight
    val okBg = okFg.copy(alpha = 0.14f)
    val warnFg = if (extra.isDark) WarnAmberDark else WarnAmberLight
    val warnBg = warnFg.copy(alpha = 0.14f)

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // ---------- 顶部概览：标题 + 版本 + 三格连接状态 ----------
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "我的",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, extra.hairline, RoundedCornerShape(7.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "DavPlayer v$version",
                            style = tnumStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusMiniCard(
                        title = "WebDAV",
                        value = activeSource?.name?.substringBefore("·")?.trim() ?: "未配置",
                        dotColor = if (activeSource != null) okFg else warnFg,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            editingSource = activeSource
                            showSourceSheet = true
                        }
                    )
                    StatusMiniCard(
                        title = "云同步",
                        value = when {
                            !syncEnabled -> "未开启"
                            VideoSyncManager.syncing -> "同步中"
                            activeSyncError != null -> "失败"
                            displayCount >= 0 -> "$displayCount 条"
                            else -> "待同步"
                        },
                        dotColor = when {
                            !syncEnabled -> extra.textMuted
                            VideoSyncManager.syncing -> MaterialTheme.colorScheme.primary
                            activeSyncError != null -> MaterialTheme.colorScheme.error
                            else -> okFg
                        },
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            showSyncSheet = true
                        }
                    )
                    StatusMiniCard(
                        title = "Komga",
                        value = if (komgaConfigured) "已配置" else "未配置",
                        dotColor = if (komgaConfigured) okFg else extra.textMuted,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            showKomgaSheet = true
                        }
                    )
                }
            }
        }

        // ---------- 分组 1：连接与同步 ----------
        item {
            SettingsSectionGroup("连接与同步") {
                sources.forEachIndexed { idx, src ->
                    if (idx > 0) SettingsDivider(inset = 12.dp)
                    val selected = src.id == activeId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.confirm()
                                settings.activeSourceId = src.id
                                activeId = src.id
                                onChanged()
                            }
                            .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                haptics.confirm()
                                settings.activeSourceId = src.id
                                activeId = src.id
                                onChanged()
                            },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                src.name,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                src.url,
                                fontSize = 11.sp,
                                color = extra.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(extra.pill)
                                .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                                    editingSource = src
                                    showSourceSheet = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.Edit,
                                contentDescription = "编辑",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                if (sources.isNotEmpty()) SettingsDivider(inset = 12.dp)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressScaleClickable {
                            editingSource = null
                            showSourceSheet = true
                        }
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "添加 WebDAV 源",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                SettingsDivider()

                // 视频进度同步摘要行
                val (syncBadgeText, syncBadgeFg, syncBadgeBg) = when {
                    !syncEnabled -> Triple("未开启", extra.textMuted, extra.pill)
                    VideoSyncManager.syncing -> Triple(
                        "同步中",
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    )
                    activeSyncError != null -> Triple(
                        "失败",
                        MaterialTheme.colorScheme.error,
                        MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                    )
                    displayLastSync > 0L -> Triple("已同步", okFg, okBg)
                    else -> Triple("待同步", warnFg, warnBg)
                }
                val syncSubtitle = when {
                    !syncEnabled -> "点击配置 WebDAV 同步目录"
                    activeSyncError != null -> activeSyncError
                    displayLastSync > 0L -> buildString {
                        append(savedSyncPath)
                        append(" · ").append(fmt.format(Date(displayLastSync)))
                        if (displayCount >= 0) append(" · $displayCount 条")
                    }
                    else -> "$savedSyncPath · 尚未同步"
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressScaleClickable { showSyncSheet = true }
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.Rounded.Sync,
                        tint = if (syncEnabled && activeSyncError == null) okFg else extra.textMuted,
                        container = if (syncEnabled && activeSyncError == null) okBg else extra.pill
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "视频进度同步",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            StatusBadge(syncBadgeText, syncBadgeFg, syncBadgeBg)
                        }
                        Text(
                            syncSubtitle,
                            style = tnumStyle(
                                fontSize = 11.sp,
                                color = if (activeSyncError != null) MaterialTheme.colorScheme.error else extra.textMuted
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CompactActionPill(
                        label = if (VideoSyncManager.syncing) "…" else "同步",
                        enabled = !VideoSyncManager.syncing,
                        onClick = {
                            if (!syncEnabled) {
                                showSyncSheet = true
                            } else {
                                haptics.confirm()
                                scope.launch {
                                    val res = VideoSyncManager.syncNow(ctx, forceUploadIfMissing = true)
                                    Toast.makeText(
                                        ctx,
                                        if (res.ok) res.message else "同步失败：${res.message}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )
                }

                SettingsDivider()

                // Komga 摘要行
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressScaleClickable { showKomgaSheet = true }
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.AutoMirrored.Rounded.MenuBook,
                        tint = if (komgaConfigured) MaterialTheme.colorScheme.primary else extra.textMuted,
                        container = if (komgaConfigured) MaterialTheme.colorScheme.primaryContainer else extra.pill
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Komga 漫画服务器",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            StatusBadge(
                                text = if (komgaConfigured) "已配置" else "未配置",
                                fg = if (komgaConfigured) okFg else extra.textMuted,
                                bg = if (komgaConfigured) okBg else extra.pill
                            )
                        }
                        Text(
                            komgaUrl.ifBlank { "点击配置服务器地址与账号" },
                            fontSize = 11.sp,
                            color = extra.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = extra.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // ---------- 分组 2：播放与外观 ----------
        item {
            SettingsSectionGroup("播放与外观") {
                Column(
                    Modifier.fillMaxWidth().padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBox(
                            icon = Icons.Rounded.DarkMode,
                            tint = MaterialTheme.colorScheme.primary,
                            container = MaterialTheme.colorScheme.primaryContainer
                        )
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text("明暗主题", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("默认跟随系统，可随时手动切换", fontSize = 11.sp, color = extra.textMuted)
                        }
                    }
                    SegmentedOptionBar(
                        options = listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色"),
                        selectedKey = themeMode,
                        onSelect = { mode ->
                            haptics.tick()
                            settings.themeMode = mode
                            onThemeChange(mode)
                        }
                    )
                }

                SettingsDivider()

                Column(
                    Modifier.fillMaxWidth().padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBox(
                            icon = Icons.Rounded.Memory,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            container = extra.pill
                        )
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text("默认解码方式", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "10bit 自动切换 FFmpeg 软解，播放器内也可随时切换",
                                fontSize = 11.sp,
                                color = extra.textMuted
                            )
                        }
                    }
                    SegmentedOptionBar(
                        options = VideoDecodeMode.entries.map { it.storage to it.label },
                        selectedKey = decodeMode,
                        onSelect = { storage ->
                            haptics.tick()
                            decodeMode = storage
                            settings.decodeMode = storage
                        }
                    )
                }

                SettingsDivider()

                Column(
                    Modifier.fillMaxWidth().padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingsIconBox(
                            icon = Icons.Rounded.Bolt,
                            tint = warnFg,
                            container = warnBg
                        )
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "长按临时倍速 · ${"%.1f".format(lpSpeed)}x",
                                style = tnumStyle(
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            Text("播放中长按画面加速，松开恢复原速", fontSize = 11.sp, color = extra.textMuted)
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1.5f, 2.0f, 2.5f, 3.0f, 4.0f).forEach { spd ->
                            val active = lpSpeed == spd
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(
                                        if (active) MaterialTheme.colorScheme.primaryContainer
                                        else extra.pill
                                    )
                                    .border(
                                        1.dp,
                                        if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                        else Color.Transparent,
                                        RoundedCornerShape(9.dp)
                                    )
                                    .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                                        haptics.tick()
                                        lpSpeed = spd
                                        settings.longPressSpeed = spd
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${"%.1f".format(spd)}x",
                                    style = tnumStyle(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---------- 分组 3：隐私与安全 ----------
        item {
            SettingsSectionGroup("隐私与安全") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.Rounded.Shield,
                        tint = if (privateMode) MaterialTheme.colorScheme.primary else extra.textMuted,
                        container = if (privateMode) MaterialTheme.colorScheme.primaryContainer else extra.pill
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("计算器伪装模式", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "启动显示计算器，退后台自动重新上锁",
                            fontSize = 11.sp,
                            color = extra.textMuted
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = privateMode,
                        onCheckedChange = { checked ->
                            haptics.confirm()
                            if (!checked) {
                                privateMode = false
                                settings.privacyMode = false
                            } else if (settings.hasPrivacyPin()) {
                                privateMode = true
                                settings.privacyMode = true
                            } else {
                                showPinDialog = true
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                SettingsDivider()

                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressScaleClickable { showPinDialog = true }
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.Rounded.Key,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        container = extra.pill
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("隐私暗码管理", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (settings.hasPrivacyPin()) "已设置暗码 · 在计算器按暗码 + = 解锁"
                            else "首次开启伪装模式前需设置暗码",
                            fontSize = 11.sp,
                            color = extra.textMuted
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = extra.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // ---------- 分组 4：存储与系统 ----------
        item {
            SettingsSectionGroup("存储与系统") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.Rounded.Storage,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        container = extra.pill
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("加密图片缓存", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${cacheStats.first} 个文件 · ${formatSize(cacheStats.second)} · AES-256-GCM",
                            style = tnumStyle(fontSize = 11.sp, color = extra.textMuted),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CompactActionPill(
                        label = "清空",
                        onClick = {
                            haptics.confirm()
                            val n = SecureImageStore.clear(ctx)
                            AppLog.log("CACHE", "手动清空图片缓存（$n 个文件）")
                            cacheStats = SecureImageStore.stats(ctx)
                            Toast.makeText(ctx, "已清空 $n 个缓存文件", Toast.LENGTH_SHORT).show()
                        }
                    )
                }

                SettingsDivider()

                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressScaleClickable { showLogDialog = true }
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.Rounded.Terminal,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        container = extra.pill
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text("运行日志与诊断", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "查看请求、缓存与解码日志，支持导出",
                            fontSize = 11.sp,
                            color = extra.textMuted
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = extra.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                SettingsDivider()

                val updateHint = when {
                    update.checking -> "正在检查 GitHub Releases…"
                    update.info != null -> "发现新版本 ${update.info?.tag}"
                    update.error != null -> update.error!!
                    update.message != null -> update.message!!
                    else -> "从 GitHub Releases 检查并下载新版本"
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SettingsIconBox(
                        icon = Icons.Rounded.SystemUpdate,
                        tint = MaterialTheme.colorScheme.primary,
                        container = MaterialTheme.colorScheme.primaryContainer
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "DavPlayer v$version",
                            style = tnumStyle(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        )
                        Text(
                            updateHint,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = when {
                                update.info != null -> MaterialTheme.colorScheme.primary
                                update.error != null -> MaterialTheme.colorScheme.error
                                else -> extra.textMuted
                            }
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CompactActionPill(
                        label = if (update.checking) "检查中" else "检查更新",
                        enabled = !update.checking,
                        primary = true,
                        onClick = {
                            haptics.confirm()
                            scope.launch { update.check(ctx) }
                        }
                    )
                }
            }
        }
    }

    // ---------- Bottom Sheet 1：添加 / 编辑 WebDAV 源 ----------
    if (showSourceSheet) {
        WebDavSourceSheet(
            editing = editingSource,
            canDelete = editingSource != null && sources.size > 1,
            onDismiss = { showSourceSheet = false },
            onSave = { name, url, user, pass ->
                val src = DavSource(
                    id = editingSource?.id ?: UUID.randomUUID().toString(),
                    name = name.ifBlank { "WebDAV" },
                    url = url.trim(),
                    user = user.trim(),
                    pass = pass
                )
                val replaced = sources.any { it.id == src.id }
                sources = if (replaced) {
                    sources.map { if (it.id == src.id) src else it }
                } else {
                    sources + src
                }
                settings.saveSources(sources)
                if (activeId == null || sources.size == 1) {
                    settings.activeSourceId = src.id
                    activeId = src.id
                }
                showSourceSheet = false
                onChanged()
                Toast.makeText(ctx, "已保存 ${src.name}", Toast.LENGTH_SHORT).show()
            },
            onDelete = { target ->
                sources = sources.filterNot { it.id == target.id }
                settings.saveSources(sources)
                if (activeId == target.id) {
                    val nextId = sources.firstOrNull()?.id
                    settings.activeSourceId = nextId
                    activeId = nextId
                }
                showSourceSheet = false
                onChanged()
                Toast.makeText(ctx, "已删除 ${target.name}", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // ---------- Bottom Sheet 2：视频进度同步配置 ----------
    if (showSyncSheet) {
        VideoSyncSheet(
            settings = settings,
            sources = sources,
            activeSource = activeSource,
            savedPath = savedSyncPath,
            onDismiss = { showSyncSheet = false },
            onPathUpdated = { savedSyncPath = it }
        )
    }

    // ---------- Bottom Sheet 3：Komga 服务器配置 ----------
    if (showKomgaSheet) {
        KomgaConfigSheet(
            settings = settings,
            onDismiss = { showKomgaSheet = false },
            onSaved = { url ->
                komgaUrl = url
                showKomgaSheet = false
                onChanged()
                Toast.makeText(ctx, "已保存 Komga 配置", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showPinDialog) {
        PrivacyPinDialog(
            onDismiss = { showPinDialog = false },
            onSave = { pin ->
                if (settings.setPrivacyPin(pin)) {
                    privateMode = true
                    settings.privacyMode = true
                    showPinDialog = false
                }
            }
        )
    }

    if (showLogDialog) {
        LogViewerDialog(onDismiss = { showLogDialog = false })
    }
}

@Composable
private fun StatusMiniCard(
    title: String,
    value: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val extra = davExtra()
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .pressScaleClickable(pressedScale = MotionTokens.PressScaleCard, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extra.hairline)
    ) {
        Column(
            Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = extra.textMuted)
                Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
            }
            Text(
                value,
                style = tnumStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val extra = davExtra()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            color = extra.textMuted,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, extra.hairline)
        ) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsIconBox(
    icon: ImageVector,
    tint: Color,
    container: Color
) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(container),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingsDivider(inset: androidx.compose.ui.unit.Dp = 58.dp) {
    HorizontalDivider(
        color = davExtra().hairline,
        thickness = 1.dp,
        modifier = Modifier.padding(start = inset)
    )
}

@Composable
private fun StatusBadge(text: String, fg: Color, bg: Color) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text,
            style = tnumStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = fg),
            maxLines = 1
        )
    }
}

@Composable
private fun CompactActionPill(
    label: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    onClick: () -> Unit
) {
    val extra = davExtra()
    Box(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (primary) MaterialTheme.colorScheme.primaryContainer else extra.pill
            )
            .border(
                1.dp,
                if (primary) MaterialTheme.colorScheme.primary.copy(alpha = 0.25f) else extra.hairline,
                RoundedCornerShape(9.dp)
            )
            .pressScaleClickable(
                enabled = enabled,
                pressedScale = MotionTokens.PressScaleCompact,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> extra.textMuted
                primary -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1
        )
    }
}

@Composable
private fun SegmentedOptionBar(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    val extra = davExtra()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(extra.pill)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { (key, label) ->
            val selected = key == selectedKey
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .border(
                        width = if (selected) 0.75.dp else 0.dp,
                        color = if (selected) extra.hairline else Color.Transparent,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) { onSelect(key) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    style = tnumStyle(
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WebDavSourceSheet(
    editing: DavSource?,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit,
    onDelete: (DavSource) -> Unit
) {
    var name by remember(editing) { mutableStateOf(editing?.name ?: "") }
    var url by remember(editing) { mutableStateOf(editing?.url ?: "") }
    var user by remember(editing) { mutableStateOf(editing?.user ?: "") }
    var pass by remember(editing) { mutableStateOf(editing?.pass ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .dialogPopIn()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (editing == null) "添加 WebDAV 源" else "编辑 WebDAV 源",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("名称（如：家里 NAS）") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it; error = null },
                label = { Text("地址（如 http://192.168.1.17:5244/dav）") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = user, onValueChange = { user = it },
                label = { Text("用户名（可空）") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = pass, onValueChange = { pass = it },
                label = { Text("密码（可空）") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        val u = url.trim()
                        if (u.isBlank() || !(u.startsWith("http://") || u.startsWith("https://"))) {
                            error = "请填写以 http:// 或 https:// 开头的地址"
                            return@Button
                        }
                        onSave(name, u, user, pass)
                    }
                ) { Text("保存") }
                if (canDelete && editing != null) {
                    OutlinedButton(
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        onClick = { onDelete(editing) }
                    ) {
                        Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("删除")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoSyncSheet(
    settings: Settings,
    sources: List<DavSource>,
    activeSource: DavSource?,
    savedPath: String,
    onDismiss: () -> Unit,
    onPathUpdated: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var syncPath by remember { mutableStateOf(savedPath) }
    var syncMsg by remember { mutableStateOf<String?>(null) }
    val previewTarget = remember(syncPath, sources, activeSource) {
        resolveVideoSyncTarget(syncPath, sources, activeSource)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .dialogPopIn()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("WebDAV 视频进度同步", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                "填写挂载路径（如 /dav/local）自动复用当前 WebDAV 源，也支持完整 URL。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = syncPath,
                onValueChange = { syncPath = it; syncMsg = null },
                label = { Text("同步目录（如 /dav/local）") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (syncPath.isNotBlank()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(davExtra().pill)
                        .padding(10.dp)
                ) {
                    Text(
                        previewTarget?.let { "目标文件：${it.fileUrl}" }
                            ?: "请先添加至少一个 WebDAV 源，或填写完整 http(s):// 地址",
                        fontSize = 11.sp,
                        color = if (previewTarget != null) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error
                    )
                }
            }
            syncMsg?.let { msg ->
                Text(
                    msg,
                    fontSize = 12.sp,
                    color = if (msg.startsWith("✓")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    enabled = !VideoSyncManager.syncing,
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        val cleaned = syncPath.trim()
                        settings.videoSyncPath = cleaned
                        onPathUpdated(cleaned)
                        if (cleaned.isEmpty()) {
                            settings.videoSyncLastAt = 0L
                            settings.videoSyncLastCount = -1
                            settings.videoSyncLastSummary = ""
                            VideoSyncManager.clearStatus()
                            syncMsg = "✓ 已关闭同步"
                            return@Button
                        }
                        scope.launch {
                            syncMsg = null
                            val res = VideoSyncManager.syncNow(ctx, forceUploadIfMissing = true)
                            syncMsg = if (res.ok) res.message else "✗ ${res.message}"
                        }
                    }
                ) {
                    Text(if (VideoSyncManager.syncing) "同步中…" else "保存并同步")
                }
                if (savedPath.isNotBlank()) {
                    OutlinedButton(
                        enabled = !VideoSyncManager.syncing,
                        shape = RoundedCornerShape(12.dp),
                        onClick = {
                            syncPath = ""
                            settings.videoSyncPath = ""
                            settings.videoSyncLastAt = 0L
                            settings.videoSyncLastCount = -1
                            settings.videoSyncLastSummary = ""
                            VideoSyncManager.clearStatus()
                            onPathUpdated("")
                            syncMsg = "✓ 已关闭同步"
                        }
                    ) { Text("关闭同步") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KomgaConfigSheet(
    settings: Settings,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var kUrl by remember { mutableStateOf(settings.komgaUrl) }
    var kUser by remember { mutableStateOf(settings.komgaUser) }
    var kPass by remember { mutableStateOf(settings.komgaPass) }
    var kMsg by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .dialogPopIn()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Komga 漫画服务器", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = kUrl, onValueChange = { kUrl = it; kMsg = null },
                label = { Text("地址（如 http://192.168.1.17:25600）") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = kUser, onValueChange = { kUser = it },
                label = { Text("邮箱") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = kPass, onValueChange = { kPass = it },
                label = { Text("密码") },
                singleLine = true, shape = RoundedCornerShape(12.dp),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            kMsg?.let { msg ->
                Text(
                    msg,
                    fontSize = 12.sp,
                    color = if (msg.startsWith("✓")) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        val u = kUrl.trim()
                        if (u.isNotBlank() && !(u.startsWith("http://") || u.startsWith("https://"))) {
                            kMsg = "✗ 请填写以 http:// 或 https:// 开头的地址"
                            return@Button
                        }
                        settings.komgaUrl = u
                        settings.komgaUser = kUser.trim()
                        settings.komgaPass = kPass
                        onSaved(u)
                    }
                ) { Text("保存") }
                OutlinedButton(
                    enabled = !testing && kUrl.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        scope.launch {
                            testing = true
                            kMsg = null
                            val ok = KomgaClient(kUrl.trim(), kUser.trim(), kPass).testConnection()
                            kMsg = if (ok) "✓ 连接成功" else "✗ 连接失败，请检查地址和账号"
                            testing = false
                        }
                    }
                ) { Text(if (testing) "测试中…" else "测试连接") }
            }
        }
    }
}
