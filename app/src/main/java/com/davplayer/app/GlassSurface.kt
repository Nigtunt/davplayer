package com.davplayer.app

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 光学玻璃材质层级：悬浮栏 / 播放器控制浮层 / 轻量胶囊 */
enum class GlassStyle {
    FLOATING_BAR,
    CONTROL_OVERLAY,
    CHIP
}

/**
 * 可复用光学玻璃容器：
 * - 双层结构：仅背景层应用毛玻璃（API 31+），前景文字/图标始终锐利；
 * - API < 31 或关闭模糊时自动回退到高可读半透明纯色；
 * - 使用 drawWithCache 缓存渐变高光描边与顶部内高光，零逐帧分配。
 *
 * 注意：请仅用于悬浮顶栏、底栏、播放器控制浮层与 HUD，不要套在 LazyColumn 列表卡片上。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    style: GlassStyle = GlassStyle.FLOATING_BAR,
    dark: Boolean = davExtra().isDark,
    enableBlur: Boolean = true,
    strokeWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val extra = davExtra()
    val useOverlayDark = dark || style == GlassStyle.CONTROL_OVERLAY
    val canBlur = enableBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseFill = when (style) {
        GlassStyle.FLOATING_BAR -> if (canBlur) extra.glassSurface else extra.glassFallback
        GlassStyle.CONTROL_OVERLAY -> if (canBlur) Color(0xBA0E121B) else Color(0xDD0E121B)
        GlassStyle.CHIP -> if (useOverlayDark) {
            if (canBlur) Color(0x9E101520) else Color(0xC9101520)
        } else {
            if (canBlur) Color(0xCCF7F9FC) else Color(0xEBFFFFFF)
        }
    }
    val blurRadius = when (style) {
        GlassStyle.FLOATING_BAR -> 18.dp
        GlassStyle.CONTROL_OVERLAY -> 16.dp
        GlassStyle.CHIP -> 12.dp
    }
    val borderStart = if (style == GlassStyle.CONTROL_OVERLAY) Color(0x3DFFFFFF) else extra.glassBorderStart
    val borderEnd = if (style == GlassStyle.CONTROL_OVERLAY) Color(0x0DFFFFFF) else extra.glassBorderEnd
    val innerSheen = if (style == GlassStyle.CONTROL_OVERLAY) Color(0x22FFFFFF) else extra.glassInnerSheen

    Box(modifier = modifier.clip(shape)) {
        // 第 1 层：毛玻璃背景（API < 31 自动回退半透明纯色）
        val backdropMod = if (canBlur) {
            Modifier
                .matchParentSize()
                .blur(blurRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                .background(baseFill)
        } else {
            Modifier
                .matchParentSize()
                .background(baseFill)
        }
        Box(backdropMod)

        // 第 2 层：极细渐变高光描边 + 顶部光学反光线（drawWithCache 零逐帧分配）
        Box(
            Modifier
                .matchParentSize()
                .drawWithCache {
                    val strokePx = strokeWidth.toPx()
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val path = Path().apply { addOutline(outline) }
                    val borderBrush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to borderStart,
                            0.42f to borderStart.copy(alpha = borderStart.alpha * 0.35f),
                            1.0f to borderEnd
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                    val sheenBrush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, innerSheen, Color.Transparent),
                        startX = size.width * 0.08f,
                        endX = size.width * 0.92f
                    )
                    onDrawWithContent {
                        drawContent()
                        drawPath(path = path, brush = borderBrush, style = Stroke(width = strokePx))
                        if (size.width > 48f && size.height > 20f) {
                            drawLine(
                                brush = sheenBrush,
                                start = Offset(size.width * 0.10f, strokePx),
                                end = Offset(size.width * 0.90f, strokePx),
                                strokeWidth = (strokePx * 0.8f).coerceAtLeast(1f)
                            )
                        }
                    }
                }
        )

        // 第 3 层：锐利前景内容
        content()
    }
}

/**
 * 轻量光学玻璃边框修饰符（无 blur 开销，适合胶囊按钮、倍速/解码切换微标签）。
 */
fun Modifier.glassBorder(
    shape: Shape = RoundedCornerShape(8.dp),
    dark: Boolean = false,
    onDarkOverlay: Boolean = false,
    strokeWidth: Dp = 0.85.dp
): Modifier = clip(shape).drawWithCache {
    val fill = when {
        onDarkOverlay -> Color(0x8A101520)
        dark -> Color(0xB8181E2B)
        else -> Color(0xD6FFFFFF)
    }
    val start = if (onDarkOverlay || dark) Color(0x38FFFFFF) else Color(0xCCFFFFFF)
    val end = if (onDarkOverlay || dark) Color(0x0DFFFFFF) else Color(0x1C0F172A)
    val strokePx = strokeWidth.toPx()
    val outline = shape.createOutline(size, layoutDirection, this)
    val path = Path().apply { addOutline(outline) }
    val borderBrush = Brush.linearGradient(
        colors = listOf(start, start.copy(alpha = start.alpha * 0.3f), end),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    onDrawWithContent {
        drawRect(color = fill)
        drawContent()
        drawPath(path = path, brush = borderBrush, style = Stroke(width = strokePx))
    }
}
