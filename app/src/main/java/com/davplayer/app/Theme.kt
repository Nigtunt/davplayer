package com.davplayer.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * DavPlayer 3.0 设计令牌：
 * - 浅色优先：暖灰画布 + 纯白卡片 + 靛蓝主色
 * - 珊瑚红只用于播放/阅读进度
 * - 深色保留同层级关系，不简单反相
 */
object DavTheme {
    val Accent = Color(0xFF4F46E5)
    val AccentOrange = Color(0xFFFF7A45)
    val AccentPink = Color(0xFFFF4D4F)
    val LiveRed = Color(0xFFFF4D4F)
    val VerifiedBlue = Color(0xFF3D8BFF)
    val Coral = Color(0xFFFF4D4F)
    val IndigoSoft = Color(0xFFEEF2FF)

    /** 进度/品牌渐变：珊瑚红，不再用粉紫渐变 */
    val BrandGradient: Brush =
        Brush.linearGradient(listOf(AccentPink, AccentOrange))

    /** 缩略图无图时的深色底（真实封面加载前使用） */
    val ThumbPlaceholder = Color(0xFF1E1E24)

    val DarkColors = darkColorScheme(
        primary = Color(0xFF818CF8),
        onPrimary = Color(0xFF0B0E14),
        primaryContainer = Color(0xFF272E59),
        onPrimaryContainer = Color(0xFFE0E7FF),
        secondary = Color(0xFFA0AABB),
        onSecondary = Color(0xFF0E121A),
        background = Color(0xFF0B0E14),
        onBackground = Color(0xFFECEFF4),
        surface = Color(0xFF141923),
        onSurface = Color(0xFFECEFF4),
        surfaceVariant = Color(0xFF1B2230),
        onSurfaceVariant = Color(0xFFA0AABB),
        outline = Color(0x29FFFFFF),
        outlineVariant = Color(0x14FFFFFF),
        surfaceContainer = Color(0xFF1B2230),
        surfaceContainerHigh = Color(0xFF232C3D)
    )

    val LightColors = lightColorScheme(
        primary = Accent,
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = IndigoSoft,
        onPrimaryContainer = Color(0xFF1E1B4B),
        secondary = Color(0xFF4B5563),
        onSecondary = Color(0xFFFFFFFF),
        background = Color(0xFFF4F6FA),
        onBackground = Color(0xFF111827),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF111827),
        surfaceVariant = Color(0xFFEDF1F6),
        onSurfaceVariant = Color(0xFF4B5563),
        outline = Color(0x240F172A),
        outlineVariant = Color(0x160F172A),
        surfaceContainer = Color(0xFFEDF1F6),
        surfaceContainerHigh = Color(0xFFE3E8F0)
    )
}

/** Material3 色板之外的扩展令牌（胶囊底色 / 细描边 / 弱化文字 / 光学玻璃 / 流光占位） */
data class DavExtraColors(
    val pill: Color,
    val pillHover: Color,
    val hairline: Color,
    val textMuted: Color,
    val pillActiveBg: Color,
    val pillActiveText: Color,
    val glass: Color,
    val glassSurface: Color = glass,
    val glassFallback: Color = glass,
    val glassBorderStart: Color = hairline,
    val glassBorderEnd: Color = hairline,
    val glassInnerSheen: Color = Color.Transparent,
    val shimmerBase: Color = pill,
    val shimmerHighlight: Color = pillHover,
    val isDark: Boolean = false
)

val DavExtraDark = DavExtraColors(
    pill = Color(0xFF1B2230),
    pillHover = Color(0xFF232C3D),
    hairline = Color(0x14FFFFFF),
    textMuted = Color(0xFF7D889B),
    pillActiveBg = Color(0xFF818CF8),
    pillActiveText = Color(0xFF0B0E14),
    glass = Color(0xE60B0E14),
    glassSurface = Color(0xCC121722),
    glassFallback = Color(0xEA121722),
    glassBorderStart = Color(0x38FFFFFF),
    glassBorderEnd = Color(0x0AFFFFFF),
    glassInnerSheen = Color(0x1AFFFFFF),
    shimmerBase = Color(0xFF171D28),
    shimmerHighlight = Color(0xFF253044),
    isDark = true
)

val DavExtraLight = DavExtraColors(
    pill = Color(0xFFEDF1F6),
    pillHover = Color(0xFFE3E8F0),
    hairline = Color(0x160F172A),
    textMuted = Color(0xFF64748B),
    pillActiveBg = Color(0xFF4F46E5),
    pillActiveText = Color(0xFFFFFFFF),
    glass = Color(0xF2FFFFFF),
    glassSurface = Color(0xD9FFFFFF),
    glassFallback = Color(0xF2FFFFFF),
    glassBorderStart = Color(0xCCFFFFFF),
    glassBorderEnd = Color(0x1A0F172A),
    glassInnerSheen = Color(0x99FFFFFF),
    shimmerBase = Color(0xFFE7ECF3),
    shimmerHighlight = Color(0xFFF7F9FC),
    isDark = false
)

val LocalDavExtra = staticCompositionLocalOf { DavExtraDark }

/** 一次性提供 MaterialTheme 色板 + 扩展令牌 */
@Composable
fun DavThemeProvider(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDavExtra provides if (dark) DavExtraDark else DavExtraLight) {
        MaterialTheme(colorScheme = if (dark) DavTheme.DarkColors else DavTheme.LightColors) {
            content()
        }
    }
}

@Composable
fun davExtra(): DavExtraColors = LocalDavExtra.current

/** "system" | "light" | "dark" */
@Composable
fun resolveDark(themeMode: String): Boolean = when (themeMode) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}
