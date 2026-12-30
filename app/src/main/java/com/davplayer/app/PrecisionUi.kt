package com.davplayer.app

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 全站等宽数字（tnum）样式，防止时间码、大小、码率与百分比跳动 */
fun tnumStyle(
    fontSize: TextUnit,
    fontWeight: FontWeight = FontWeight.Normal,
    color: Color = Color.Unspecified,
    letterSpacing: TextUnit = 0.sp,
    lineHeight: TextUnit = TextUnit.Unspecified
): TextStyle = TextStyle(
    fontSize = fontSize,
    fontWeight = fontWeight,
    color = color,
    letterSpacing = letterSpacing,
    lineHeight = lineHeight,
    fontFeatureSettings = "tnum"
)

/**
 * 精密视频规格微标签（4K / HDR / DV / 10bit / HEVC / 码率等）。
 * 浅色模式采用高对比克制着色；深色与视频覆盖层采用通透微光描边。
 */
@Composable
fun VideoSpecBadge(
    label: String,
    onMediaOverlay: Boolean = false,
    modifier: Modifier = Modifier
) {
    val extra = davExtra()
    val upper = label.uppercase()
    val isPremium = upper == "4K" || upper == "DV" || upper.startsWith("HDR")
    val isBitDepth = "10BIT" in upper || "HI10P" in upper
    val isLightSurface = !onMediaOverlay && !extra.isDark

    val bg: Color
    val fg: Color
    val border: Color
    when {
        onMediaOverlay -> {
            bg = when {
                isPremium -> Color(0xBD1A140A)
                isBitDepth -> Color(0xBD1E2448)
                else -> Color(0xA60E121B)
            }
            fg = when {
                isPremium -> Color(0xFFFCD34D)
                isBitDepth -> Color(0xFFC7D2FE)
                else -> Color(0xFFECEFF4)
            }
            border = when {
                isPremium -> Color(0x55FBBF24)
                isBitDepth -> Color(0x55818CF8)
                else -> Color(0x2EFFFFFF)
            }
        }
        isLightSurface -> {
            bg = when {
                isPremium -> Color(0xFFFFF7ED)
                isBitDepth -> Color(0xFFEEF2FF)
                else -> Color(0xFFF1F4F9)
            }
            fg = when {
                isPremium -> Color(0xFFC2410C)
                isBitDepth -> Color(0xFF4338CA)
                else -> Color(0xFF475569)
            }
            border = when {
                isPremium -> Color(0x38EA580C)
                isBitDepth -> Color(0x334F46E5)
                else -> Color(0x1A0F172A)
            }
        }
        else -> {
            bg = when {
                isPremium -> Color(0x26F59E0B)
                isBitDepth -> Color(0x29818CF8)
                else -> Color(0x1AFFFFFF)
            }
            fg = when {
                isPremium -> Color(0xFFFCD34D)
                isBitDepth -> Color(0xFFC7D2FE)
                else -> Color(0xFFD1D7E2)
            }
            border = when {
                isPremium -> Color(0x47F59E0B)
                isBitDepth -> Color(0x47818CF8)
                else -> Color(0x21FFFFFF)
            }
        }
    }

    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier
            .clip(shape)
            .background(bg)
            .border(0.75.dp, border, shape)
            .padding(horizontal = 5.5.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = tnumStyle(
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = fg,
                letterSpacing = 0.35.sp
            ),
            maxLines = 1
        )
    }
}

/** 码率格式化：例如 12450000 -> "12.5 Mbps"，无效值返回 null */
fun formatBitrate(bitrateBps: Int): String? = when {
    bitrateBps <= 0 -> null
    bitrateBps >= 1_000_000 -> "${"%.1f".format(bitrateBps / 1_000_000f)} Mbps"
    bitrateBps >= 1_000 -> "${bitrateBps / 1_000} kbps"
    else -> "$bitrateBps bps"
}

/**
 * 主题自适应流光 Shimmer（仅在 active = true 时创建动画，避免静态视图浪费 GPU）。
 */
fun Modifier.davShimmer(active: Boolean = true): Modifier = if (!active) {
    this
} else {
    composed {
        val extra = davExtra()
        val transition = rememberInfiniteTransition(label = "davShimmer")
        val phase by transition.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1350, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmerPhase"
        )
        drawWithCache {
            val base = extra.shimmerBase
            val highlight = extra.shimmerHighlight
            onDrawBehind {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val startX = w * (phase - 0.35f)
                val endX = w * (phase + 0.35f)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(base, highlight, base),
                        start = Offset(startX, 0f),
                        end = Offset(endX, h * 0.45f)
                    )
                )
            }
        }
    }
}

/** WebDAV 目录流光骨架占位态（与列表 / 双列宫格几何结构一致，消除加载跳动） */
@Composable
fun BrowseShimmerPlaceholder(
    gridView: Boolean,
    modifier: Modifier = Modifier
) {
    val extra = davExtra()
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!gridView) {
            repeat(2) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extra.hairline)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .davShimmer()
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.62f)
                                    .height(13.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .davShimmer()
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(0.32f)
                                    .height(9.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .davShimmer()
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            repeat(5) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extra.hairline)
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(96.dp, 58.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .davShimmer()
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.90f)
                                    .height(13.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .davShimmer()
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(0.56f)
                                    .height(11.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .davShimmer()
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(0.34f)
                                    .height(9.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .davShimmer()
                            )
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extra.hairline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).davShimmer())
                            Box(Modifier.fillMaxWidth(0.75f).height(13.dp).clip(RoundedCornerShape(4.dp)).davShimmer())
                            Box(Modifier.fillMaxWidth(0.45f).height(9.dp).clip(RoundedCornerShape(4.dp)).davShimmer())
                        }
                    }
                }
            }
            repeat(2) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, extra.hairline),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column {
                                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).davShimmer())
                                Column(
                                    Modifier.padding(9.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(Modifier.fillMaxWidth(0.88f).height(12.dp).clip(RoundedCornerShape(4.dp)).davShimmer())
                                    Box(Modifier.fillMaxWidth(0.46f).height(9.dp).clip(RoundedCornerShape(4.dp)).davShimmer())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 限流触感反馈助手：防止拖动进度条/亮度/音量时震动过密 */
class DavHaptics(private val view: View) {
    private var lastTickMs = 0L

    fun tick(minIntervalMs: Long = 45L) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTickMs < minIntervalMs) return
        lastTickMs = now
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm() {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    fun heavy() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

@Composable
fun rememberDavHaptics(): DavHaptics {
    val view = LocalView.current
    return remember(view) { DavHaptics(view) }
}
