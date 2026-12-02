package com.example.fangkemeng.ui.art

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.fangkemeng.R
import com.example.fangkemeng.ui.FangVoxel
import com.pico.spatial.ui.design.Text

// 三次函数 1-(1-t)^3；直接计算，弹窗和模块共用同一实际时间曲线。
internal val ReviewEaseOut = androidx.compose.animation.core.Easing { t ->
    val remaining = 1f - t
    1f - remaining * remaining * remaining
}
internal const val POPUP_MS = 500
private const val SCREEN_ENTER_MS = 500
private const val SCREEN_EXIT_MS = 500
private val LocalScreenMotion = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
internal val LocalReviewInput = compositionLocalOf { true }

/** 仅在退场期间保留旧页面；保留同一主窗口和模型，不重挂载场景。 */
@Composable
internal fun <T : Any> ReviewScreens(screen: T, content: @Composable (T) -> Unit) {
    val input = LocalReviewInput.current
    var target by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(screen) { target = screen }
    AnimatedContent(target, modifier = Modifier.fillMaxSize(), transitionSpec = {
        fadeIn(tween(SCREEN_ENTER_MS, easing = ReviewEaseOut)) togetherWith
            fadeOut(tween(SCREEN_EXIT_MS, easing = ReviewEaseOut))
    }, label = "主窗口切页") { shown ->
        if (shown == null) return@AnimatedContent
        val scope = this
        val current = screen == shown && input
        CompositionLocalProvider(LocalScreenMotion provides scope, LocalReviewInput provides current) {
            Box(Modifier.fillMaxSize().then(if (current) Modifier else Modifier.clearAndSetSemantics {})) {
                content(shown)
                if (!current) ReviewInputShield()
            }
        }
    }
}

@Composable
internal fun ReviewLayout.MotionGroup(index: Int = 0, move: Int = 48, content: @Composable () -> Unit) {
    val scope = LocalScreenMotion.current
    val offset = with(androidx.compose.ui.platform.LocalDensity.current) { d(move).roundToPx() }
    val effect = if (scope == null) Modifier else with(scope) {
        Modifier.animateEnterExit(
            enter = fadeIn(tween(SCREEN_ENTER_MS, index * 200, ReviewEaseOut)) +
                slideInVertically(tween(SCREEN_ENTER_MS, index * 200, ReviewEaseOut)) { offset },
            exit = slideOutVertically(tween(SCREEN_EXIT_MS, easing = ReviewEaseOut)) { offset / 2 },
        )
    }
    Box(Modifier.fillMaxSize().then(effect)) { content() }
}

internal const val CAMP_ACTION_Y = 338

/** 与挑战路线共用标题下方的留白；底条按实际文字宽度加两侧留边。 */
@Composable
internal fun ReviewLayout.StatusStrip(label: String) {
    Box(rect(180, 173, 1240, 46), contentAlignment = Alignment.Center) {
        Box(Modifier.height(d(46)), contentAlignment = Alignment.Center) {
            ReviewPlate(ReviewTone.Dark, Modifier.matchParentSize())
            Text(label, Modifier.padding(horizontal = d(28)), color = ReviewInk.mint,
                fontFamily = FangVoxel, fontSize = type(22), lineHeight = type(30), maxLines = 1)
        }
    }
}

/** 主窗口中不动位置的共享标题，正文与操作各自入场。 */
@Composable
internal fun ReviewLayout.CampHeading(title: String, detail: String? = null, wallet: String? = null) {
    DisplayTitle(title)
    val status = listOfNotNull(detail, wallet).filter { it.isNotBlank() }.joinToString("   ·   ")
    if (status.isNotEmpty()) StatusStrip(status)
}

/** 首页与全局载入共用既有手绘字标，字标不包含底板。 */
@Composable
internal fun ReviewLayout.HomeWordmark(y: Int, width: Int, height: Int) {
    GameImage(R.drawable.home_wordmark, rect((1600 - width) / 2, y, width, height)
        .semantics { contentDescription = "方可梦" }, crop = false)
}

@Composable
internal fun ReviewClose(label: String, modifier: Modifier, icon: Dp = 22.dp, onClose: () -> Unit) {
    ReviewControl(onClose, modifier.semantics { contentDescription = label }, ReviewTone.Jade) { color ->
        Canvas(Modifier.size(icon)) {
            val stroke = size.width * .115f
            drawLine(color, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
            drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
        }
    }
}

@Composable
internal fun ReviewLayout.CloseAt(x: Int, y: Int, label: String, onClose: () -> Unit) =
    ReviewClose(label, rect(x, y, 60, 60), d(23), onClose)

// 独立原生前景附件的内容由所在页面持有；关闭后留到透明度真正归零。
internal class ReviewPopupSlot(val draw: @Composable () -> Unit)
internal val LocalPopupStack = staticCompositionLocalOf<MutableList<ReviewPopupSlot>?> { null }
internal val LocalForegroundInput = compositionLocalOf { true }

@Composable
internal fun ReviewInputShield() {
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent().changes.forEach { it.consume() }
        }
    })
}

@Composable
internal fun <T : Any> ReviewPopup(
    value: T?, onClose: () -> Unit, section: Boolean = false, content: @Composable ReviewLayout.(T) -> Unit,
) {
    val stack = LocalPopupStack.current
    val latest by rememberUpdatedState(content)
    val parentInput = LocalReviewInput.current
    var retained by remember { mutableStateOf(value) }
    val alpha = remember { Animatable(0f) }
    val interactive by rememberUpdatedState(value != null && parentInput)
    val slot = remember {
        ReviewPopupSlot {
            val item = retained
            if (item != null) {
                val acceptsInput = interactive && LocalForegroundInput.current
                val travel = with(LocalDensity.current) { 32.dp.toPx() }
                Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }
                    .graphicsLayer { if (section) translationY = travel * (1f - alpha.value) }
                    .then(if (acceptsInput) Modifier else Modifier.clearAndSetSemantics {})) {
                    if (!section) ReviewInputShield()
                    ReviewFrame { latest(item) }
                    if (!acceptsInput) ReviewInputShield()
                }
            }
        }
    }
    BackHandler(enabled = !section && value != null && parentInput, onBack = onClose)
    LaunchedEffect(value, stack) {
        if (value != null) {
            retained = value
            if (stack != null && slot !in stack) stack.add(slot)
            alpha.animateTo(1f, tween(if (section) SCREEN_ENTER_MS else POPUP_MS, easing = ReviewEaseOut))
        } else if (retained != null) {
            alpha.animateTo(0f, tween(POPUP_MS, easing = ReviewEaseOut))
            stack?.remove(slot)
            retained = null
        }
    }
    DisposableEffect(stack, slot) { onDispose { stack?.remove(slot) } }
    if (stack == null) slot.draw()
}

/** 可与模型重叠的模块正文放在前景，标题留在主面。 */
@Composable
internal fun ReviewForeground(content: @Composable ReviewLayout.() -> Unit) {
    ReviewPopup(Unit.takeIf { LocalReviewInput.current }, onClose = {}, section = true) { content() }
}
