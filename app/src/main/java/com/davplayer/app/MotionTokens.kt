package com.davplayer.app

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * DavPlayer 全局物理动效令牌（基于 Spring 曲线，零僵硬线性感）。
 * 所有按压、入场动画均落在 graphicsLayer 阶段，避免触发布局重测与滚动掉帧。
 */
object MotionTokens {
    val SnappyFloatSpec: SpringSpec<Float> = spring(
        dampingRatio = 0.78f,
        stiffness = 550f
    )
    val SnappyDpSpec: SpringSpec<Dp> = spring(
        dampingRatio = 0.78f,
        stiffness = 550f
    )
    val ResponsiveFloatSpec: SpringSpec<Float> = spring(
        dampingRatio = 0.82f,
        stiffness = 380f
    )
    val ResponsiveIntOffsetSpec: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.84f,
        stiffness = 420f
    )
    val SharedBoundsSpec: SpringSpec<Rect> = spring(
        dampingRatio = 0.84f,
        stiffness = 320f
    )
    val ListPlacementSpec: SpringSpec<IntOffset> = spring(
        dampingRatio = 0.86f,
        stiffness = 320f
    )

    @OptIn(ExperimentalSharedTransitionApi::class)
    val SharedBoundsTransform = BoundsTransform { _, _ -> SharedBoundsSpec }

    const val PressScaleCard: Float = 0.97f
    const val PressScaleCompact: Float = 0.93f
    const val FadeInMs: Int = 180
    const val FadeOutMs: Int = 140
    const val StaggerStepMs: Int = 28
    const val MaxStaggerItems: Int = 6
}

/** 按压弹簧缩放（只操作 graphicsLayer，不触发测量/布局） */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = MotionTokens.PressScaleCard
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = MotionTokens.SnappyFloatSpec,
        label = "pressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** 带按压弹簧反馈与系统水波纹的快捷点击修饰符 */
fun Modifier.pressScaleClickable(
    enabled: Boolean = true,
    pressedScale: Float = MotionTokens.PressScaleCard,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    this
        .pressScale(
            interactionSource = interactionSource,
            enabled = enabled,
            pressedScale = pressedScale
        )
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * 首屏列表错峰入场：仅对前 [MotionTokens.MaxStaggerItems] 项且每个 [resetKey] 执行一次，
 * 后续滚动项直接零开销返回，避免滚动帧率抖动。
 */
fun Modifier.staggeredListEntrance(
    index: Int,
    resetKey: Any
): Modifier = if (index >= MotionTokens.MaxStaggerItems) {
    this
} else {
    composed {
        val alpha = remember(resetKey) { Animatable(0f) }
        val offsetY = remember(resetKey) { Animatable(1f) }
        val maxShiftPx = with(LocalDensity.current) { 14.dp.toPx() }
        LaunchedEffect(resetKey) {
            delay(index * MotionTokens.StaggerStepMs.toLong())
            launch {
                alpha.animateTo(1f, animationSpec = MotionTokens.ResponsiveFloatSpec)
            }
            launch {
                offsetY.animateTo(0f, animationSpec = MotionTokens.ResponsiveFloatSpec)
            }
        }
        graphicsLayer {
            this.alpha = alpha.value
            translationY = offsetY.value * maxShiftPx
        }
    }
}

/** 弹窗 / 底部弹层内容轻量弹簧弹出效果 */
fun Modifier.dialogPopIn(): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, animationSpec = MotionTokens.ResponsiveFloatSpec)
    }
    graphicsLayer {
        val p = progress.value
        val s = 0.94f + 0.06f * p
        scaleX = s
        scaleY = s
        alpha = p.coerceIn(0f, 1f)
    }
}

// ==================== SharedTransitionLayout 骨架 ====================

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun DavSharedTransitionHost(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            content()
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.davSharedCover(key: String): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val animScope = LocalAnimatedVisibilityScope.current
    if (sharedScope != null && animScope != null) {
        with(sharedScope) {
            sharedElement(
                state = rememberSharedContentState(key = key),
                animatedVisibilityScope = animScope,
                boundsTransform = MotionTokens.SharedBoundsTransform
            )
        }
    } else {
        this
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.davSharedBounds(key: String): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val animScope = LocalAnimatedVisibilityScope.current
    if (sharedScope != null && animScope != null) {
        with(sharedScope) {
            sharedBounds(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = animScope,
                boundsTransform = MotionTokens.SharedBoundsTransform
            )
        }
    } else {
        this
    }
}
