package com.davplayer.app

import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlin.math.abs
import kotlin.math.roundToInt

enum class SubtitleSizePreset(val storage: String, val label: String, val fraction: Float) {
    SMALL("small", "小", 0.042f),
    NORMAL("normal", "标准", 0.0533f),
    LARGE("large", "大", 0.066f),
    XLARGE("xlarge", "特大", 0.080f);

    companion object {
        fun fromStorage(raw: String): SubtitleSizePreset =
            entries.firstOrNull { it.storage.equals(raw, true) } ?: NORMAL
    }
}

enum class SubtitleBackdropStyle(val storage: String, val label: String) {
    OUTLINE("outline", "描边"),
    BOX("box", "黑底"),
    PILL("pill", "胶囊");

    companion object {
        fun fromStorage(raw: String): SubtitleBackdropStyle =
            entries.firstOrNull { it.storage.equals(raw, true) } ?: OUTLINE
    }
}

enum class SubtitleColorPreset(
    val storage: String,
    val label: String,
    val color: Color,
    val androidColor: Int
) {
    WHITE("white", "柔和白", Color(0xFFF1F5F9), AndroidColor.rgb(0xF1, 0xF5, 0xF9)),
    YELLOW("yellow", "暖影黄", Color(0xFFFDE047), AndroidColor.rgb(0xFD, 0xE0, 0x47)),
    CYAN("cyan", "淡青色", Color(0xFFBAE6FD), AndroidColor.rgb(0xBA, 0xE6, 0xFD));

    companion object {
        fun fromStorage(raw: String): SubtitleColorPreset =
            entries.firstOrNull { it.storage.equals(raw, true) } ?: WHITE
    }
}

enum class SubtitlePosPreset(val storage: String, val label: String, val fraction: Float) {
    LOW("low", "低", 0.04f),
    MID("mid", "中", 0.09f),
    HIGH("high", "高", 0.16f);

    companion object {
        fun fromStorage(raw: String): SubtitlePosPreset =
            entries.firstOrNull { it.storage.equals(raw, true) } ?: MID
    }
}

@Immutable
data class SubtitleStyleConfig(
    val size: SubtitleSizePreset = SubtitleSizePreset.NORMAL,
    val backdrop: SubtitleBackdropStyle = SubtitleBackdropStyle.OUTLINE,
    val color: SubtitleColorPreset = SubtitleColorPreset.WHITE,
    val position: SubtitlePosPreset = SubtitlePosPreset.MID
) {
    @UnstableApi
    fun toCaptionStyleCompat(): CaptionStyleCompat = when (backdrop) {
        SubtitleBackdropStyle.OUTLINE -> CaptionStyleCompat(
            color.androidColor,
            AndroidColor.TRANSPARENT,
            AndroidColor.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
            AndroidColor.argb(235, 0, 0, 0),
            null
        )
        SubtitleBackdropStyle.BOX -> CaptionStyleCompat(
            color.androidColor,
            AndroidColor.argb(188, 7, 9, 14),
            AndroidColor.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_NONE,
            AndroidColor.TRANSPARENT,
            null
        )
        SubtitleBackdropStyle.PILL -> CaptionStyleCompat(
            color.androidColor,
            AndroidColor.argb(228, 14, 18, 26),
            AndroidColor.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
            AndroidColor.argb(210, 0, 0, 0),
            null
        )
    }

    @UnstableApi
    fun applyTo(view: SubtitleView?) {
        view ?: return
        view.setApplyEmbeddedStyles(false)
        view.setApplyEmbeddedFontSizes(false)
        view.setStyle(toCaptionStyleCompat())
        view.setFractionalTextSize(size.fraction)
        view.setBottomPaddingFraction(position.fraction)
    }

    fun saveTo(settings: Settings) {
        settings.subtitleSizePreset = size.storage
        settings.subtitleBackdrop = backdrop.storage
        settings.subtitleColor = color.storage
        settings.subtitlePosition = position.storage
    }

    companion object {
        fun fromSettings(settings: Settings): SubtitleStyleConfig = SubtitleStyleConfig(
            size = SubtitleSizePreset.fromStorage(settings.subtitleSizePreset),
            backdrop = SubtitleBackdropStyle.fromStorage(settings.subtitleBackdrop),
            color = SubtitleColorPreset.fromStorage(settings.subtitleColor),
            position = SubtitlePosPreset.fromStorage(settings.subtitlePosition)
        )
    }
}

enum class PlayerPanelTab(val label: String) {
    SPEED("倍速"),
    SUBTITLE("字幕与样式")
}

/** 高可见度视频底部缓冲流光条（珊瑚红 → 琥珀 → 靛蓝光学扫光，亮/暗画面都清晰） */
@Composable
fun PlayerBufferShimmerBar(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "playerBufferSweep")
    val phase by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bufferSweepPhase"
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(3.dp)
            .drawWithCache {
                onDrawBehind {
                    val w = size.width.coerceAtLeast(1f)
                    drawRect(color = Color(0x40FFFFFF))
                    val startX = w * (phase - 0.38f)
                    val endX = w * (phase + 0.38f)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color(0x00FF5A5F),
                                Color(0xFFFF5A5F),
                                Color(0xFFFF8A4C),
                                Color(0xFFA5B4FC),
                                Color(0x00818CF8)
                            ),
                            startX = startX,
                            endX = endX
                        )
                    )
                }
            }
    )
}

/** 延迟显现的「缓冲中…」光学毛玻璃胶囊，内嵌微型流光条 */
@Composable
fun PlayerBufferingPill(modifier: Modifier = Modifier) {
    GlassSurface(
        modifier = modifier,
        shape = CircleShape,
        style = GlassStyle.CONTROL_OVERLAY,
        dark = true
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                "缓冲中…",
                style = tnumStyle(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFECEFF4)
                )
            )
            PlayerBufferShimmerBar(
                Modifier
                    .width(68.dp)
                    .height(2.5.dp)
                    .clip(CircleShape)
            )
        }
    }
}

/**
 * 播放器倍速 & 字幕样式自适应面板：
 * - 横屏全屏：右侧 310.dp 恒定暗色光学毛玻璃抽屉；
 * - 竖屏详情：Material 3 ModalBottomSheet（跟随全局浅色/深色主题）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerControlPanel(
    visible: Boolean,
    fullscreen: Boolean,
    activeTab: PlayerPanelTab,
    onTabChange: (PlayerPanelTab) -> Unit,
    currentSpeed: Float,
    longPressSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onLongPressSpeedChange: (Float) -> Unit,
    embedded: List<Tracks.Group>,
    externalSubName: String?,
    subtitlesEnabled: Boolean,
    subtitleStyle: SubtitleStyleConfig,
    onSubtitleStyleChange: (SubtitleStyleConfig) -> Unit,
    onSelectEmbedded: (Tracks.Group) -> Unit,
    onDisableSubtitles: () -> Unit,
    onOpenExternalPicker: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberDavHaptics()
    val panelBody: @Composable ColumnScope.(Boolean) -> Unit = { onDarkOverlay ->
        val txtPrimary = if (onDarkOverlay) Color(0xFFECEFF4) else MaterialTheme.colorScheme.onSurface
        val txtMuted = if (onDarkOverlay) Color(0xFFA0AABB) else MaterialTheme.colorScheme.onSurfaceVariant
        val tabBg = if (onDarkOverlay) Color(0xFF1B2230) else davExtra().pill
        val activeBg = if (onDarkOverlay) Color(0xFF272E59) else MaterialTheme.colorScheme.primaryContainer
        val activeFg = if (onDarkOverlay) Color(0xFFE0E7FF) else MaterialTheme.colorScheme.onPrimaryContainer
        val dividerClr = if (onDarkOverlay) Color(0x18FFFFFF) else davExtra().hairline

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(tabBg)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PlayerPanelTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) activeBg else Color.Transparent)
                            .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                                haptics.tick()
                                onTabChange(tab)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            tab.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) activeFg else txtMuted
                        )
                    }
                }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = txtMuted, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(color = dividerClr)

        if (activeTab == PlayerPanelTab.SPEED) {
            SpeedPanelContent(
                onDarkOverlay = onDarkOverlay,
                currentSpeed = currentSpeed,
                longPressSpeed = longPressSpeed,
                onSpeedChange = {
                    haptics.confirm()
                    onSpeedChange(it)
                },
                onFineSpeedChange = {
                    haptics.tick(minIntervalMs = 60L)
                    onSpeedChange(it)
                },
                onLongPressSpeedChange = {
                    haptics.tick()
                    onLongPressSpeedChange(it)
                },
                txtPrimary = txtPrimary,
                txtMuted = txtMuted,
                dividerClr = dividerClr
            )
        } else {
            SubtitlePanelContent(
                onDarkOverlay = onDarkOverlay,
                embedded = embedded,
                externalSubName = externalSubName,
                subtitlesEnabled = subtitlesEnabled,
                style = subtitleStyle,
                onStyleChange = {
                    haptics.tick()
                    onSubtitleStyleChange(it)
                },
                onSelectEmbedded = {
                    haptics.confirm()
                    onSelectEmbedded(it)
                },
                onDisableSubtitles = {
                    haptics.confirm()
                    onDisableSubtitles()
                },
                onOpenExternalPicker = {
                    haptics.confirm()
                    onOpenExternalPicker()
                },
                txtPrimary = txtPrimary,
                txtMuted = txtMuted,
                dividerClr = dividerClr
            )
        }
    }

    if (fullscreen) {
        if (visible) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInHorizontally(MotionTokens.ResponsiveIntOffsetSpec) { it } + fadeIn(tween(180)),
                exit = slideOutHorizontally(MotionTokens.ResponsiveIntOffsetSpec) { it } + fadeOut(tween(140)),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                GlassSurface(
                    shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
                    style = GlassStyle.CONTROL_OVERLAY,
                    dark = true,
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(310.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(Modifier.fillMaxSize()) {
                        panelBody(true)
                    }
                }
            }
        }
    } else if (visible) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .dialogPopIn()
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp)
            ) {
                panelBody(false)
            }
        }
    }
}

@Composable
private fun SpeedPanelContent(
    onDarkOverlay: Boolean,
    currentSpeed: Float,
    longPressSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onFineSpeedChange: (Float) -> Unit,
    onLongPressSpeedChange: (Float) -> Unit,
    txtPrimary: Color,
    txtMuted: Color,
    dividerClr: Color
) {
    val presets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
    val accent = if (onDarkOverlay) Color(0xFF818CF8) else MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("当前播放倍速", fontSize = 12.sp, color = txtMuted)
            Text(
                "${"%.2f".format(currentSpeed)}x",
                style = tnumStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = accent)
            )
        }
        presets.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                row.forEach { spd ->
                    PanelChip(
                        label = "${spd}x",
                        selected = abs(currentSpeed - spd) < 0.01f,
                        onDarkOverlay = onDarkOverlay,
                        modifier = Modifier.weight(1f),
                        onClick = { onSpeedChange(spd) }
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("微调（步进 0.05x）", fontSize = 11.sp, color = txtMuted)
                Text("${"%.2f".format(currentSpeed)}x", style = tnumStyle(fontSize = 11.sp, color = txtMuted))
            }
            Slider(
                value = currentSpeed.coerceIn(0.5f, 3.0f),
                onValueChange = { raw ->
                    val snapped = (raw * 20f).roundToInt() / 20f
                    if (abs(snapped - currentSpeed) >= 0.01f) onFineSpeedChange(snapped)
                },
                valueRange = 0.5f..3.0f,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent
                )
            )
        }
        HorizontalDivider(color = dividerClr)
        Text("长按屏幕临时倍速", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = txtPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(1.5f, 2.0f, 2.5f, 3.0f).forEach { spd ->
                PanelChip(
                    label = "${"%.1f".format(spd)}x",
                    selected = abs(longPressSpeed - spd) < 0.01f,
                    onDarkOverlay = onDarkOverlay,
                    modifier = Modifier.weight(1f),
                    onClick = { onLongPressSpeedChange(spd) }
                )
            }
        }
    }
}

@Composable
private fun SubtitlePanelContent(
    onDarkOverlay: Boolean,
    embedded: List<Tracks.Group>,
    externalSubName: String?,
    subtitlesEnabled: Boolean,
    style: SubtitleStyleConfig,
    onStyleChange: (SubtitleStyleConfig) -> Unit,
    onSelectEmbedded: (Tracks.Group) -> Unit,
    onDisableSubtitles: () -> Unit,
    onOpenExternalPicker: () -> Unit,
    txtPrimary: Color,
    txtMuted: Color,
    dividerClr: Color
) {
    val activeBg = if (onDarkOverlay) Color(0xFF272E59) else MaterialTheme.colorScheme.primaryContainer
    val activeFg = if (onDarkOverlay) Color(0xFFE0E7FF) else MaterialTheme.colorScheme.onPrimaryContainer
    val activeBorder = if (onDarkOverlay) Color(0x66818CF8) else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)

    LazyColumn(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("字幕轨道", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = txtMuted)
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(activeBg)
                        .border(0.75.dp, activeBorder, RoundedCornerShape(8.dp))
                        .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact, onClick = onOpenExternalPicker)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = activeFg, modifier = Modifier.size(14.dp))
                    Text("选择外挂字幕文件", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = activeFg)
                }
            }
        }
        item {
            TrackItemRow(
                label = "关闭字幕",
                badge = "无",
                selected = !subtitlesEnabled,
                enabled = true,
                onDarkOverlay = onDarkOverlay,
                onClick = onDisableSubtitles
            )
        }
        if (externalSubName != null) {
            item {
                TrackItemRow(
                    label = externalSubName,
                    badge = "外挂",
                    selected = true,
                    enabled = true,
                    onDarkOverlay = onDarkOverlay,
                    onClick = onOpenExternalPicker
                )
            }
        }
        items(embedded) { group ->
            TrackItemRow(
                label = subtitleLabel(group.getTrackFormat(0)),
                badge = if (group.isSupported) "内嵌" else "不支持",
                selected = group.isSelected,
                enabled = group.isSupported,
                onDarkOverlay = onDarkOverlay,
                onClick = { onSelectEmbedded(group) }
            )
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = dividerClr)
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("内嵌字幕样式", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = txtPrimary)

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("字号", fontSize = 11.sp, color = txtMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubtitleSizePreset.entries.forEach { preset ->
                            PanelChip(
                                label = preset.label,
                                selected = style.size == preset,
                                onDarkOverlay = onDarkOverlay,
                                modifier = Modifier.weight(1f),
                                onClick = { onStyleChange(style.copy(size = preset)) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("底衬样式", fontSize = 11.sp, color = txtMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubtitleBackdropStyle.entries.forEach { preset ->
                            PanelChip(
                                label = preset.label,
                                selected = style.backdrop == preset,
                                onDarkOverlay = onDarkOverlay,
                                modifier = Modifier.weight(1f),
                                onClick = { onStyleChange(style.copy(backdrop = preset)) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("字体配色", fontSize = 11.sp, color = txtMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubtitleColorPreset.entries.forEach { preset ->
                            PanelChip(
                                label = preset.label,
                                swatch = preset.color,
                                selected = style.color == preset,
                                onDarkOverlay = onDarkOverlay,
                                modifier = Modifier.weight(1f),
                                onClick = { onStyleChange(style.copy(color = preset)) }
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("垂直位置", fontSize = 11.sp, color = txtMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubtitlePosPreset.entries.forEach { preset ->
                            PanelChip(
                                label = preset.label,
                                selected = style.position == preset,
                                onDarkOverlay = onDarkOverlay,
                                modifier = Modifier.weight(1f),
                                onClick = { onStyleChange(style.copy(position = preset)) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelChip(
    label: String,
    selected: Boolean,
    onDarkOverlay: Boolean,
    modifier: Modifier = Modifier,
    swatch: Color? = null,
    onClick: () -> Unit
) {
    val bg = when {
        selected && onDarkOverlay -> Color(0xFF272E59)
        selected -> MaterialTheme.colorScheme.primaryContainer
        onDarkOverlay -> Color(0xFF1B2230)
        else -> davExtra().pill
    }
    val fg = when {
        selected && onDarkOverlay -> Color(0xFFE0E7FF)
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        onDarkOverlay -> Color(0xFFA0AABB)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderClr = when {
        selected && onDarkOverlay -> Color(0x73818CF8)
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        onDarkOverlay -> Color(0x14FFFFFF)
        else -> davExtra().hairline
    }
    Box(
        modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(0.85.dp, borderClr, RoundedCornerShape(9.dp))
            .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (swatch != null) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .border(0.5.dp, Color(0x55000000), CircleShape)
                )
            }
            Text(
                label,
                style = tnumStyle(
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun TrackItemRow(
    label: String,
    badge: String,
    selected: Boolean,
    enabled: Boolean,
    onDarkOverlay: Boolean,
    onClick: () -> Unit
) {
    val bg = when {
        selected && onDarkOverlay -> Color(0xFF272E59)
        selected -> MaterialTheme.colorScheme.primaryContainer
        onDarkOverlay -> Color(0xFF1B2230)
        else -> davExtra().pill
    }
    val fg = when {
        !enabled -> Color(0x73A0AABB)
        selected && onDarkOverlay -> Color(0xFFE0E7FF)
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        onDarkOverlay -> Color(0xFFECEFF4)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderClr = when {
        selected && onDarkOverlay -> Color(0x6E818CF8)
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        onDarkOverlay -> Color(0x14FFFFFF)
        else -> davExtra().hairline
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(11.dp),
        color = bg,
        border = BorderStroke(0.85.dp, borderClr),
        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                badge,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (!enabled) MaterialTheme.colorScheme.error else fg.copy(alpha = 0.78f)
            )
        }
    }
}
