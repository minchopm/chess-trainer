package com.artesoft.brasspawn.ui

import android.view.Window
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal fun Window.hideGameNavigationBar() {
    WindowCompat.getInsetsController(this, decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.navigationBars())
    }
}

@Composable
internal fun BrassDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        LaunchedEffect(window) { window.hideGameNavigationBar() }
        content()
    }
}

internal data class BrassPlateShape(val cut: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val c = minOf(with(density) { cut.toPx() }, w / 2, h / 2)
        val q = c * .65f
        return Outline.Generic(Path().apply {
            moveTo(c, 0f)
            lineTo(w - c, 0f)
            quadraticTo(w - q, q, w, c)
            lineTo(w, h - c)
            quadraticTo(w - q, h - q, w - c, h)
            lineTo(c, h)
            quadraticTo(q, h - q, 0f, h - c)
            lineTo(0f, c)
            quadraticTo(q, q, c, 0f)
            close()
        })
    }
}

internal fun Modifier.shelfCard(): Modifier {
    val shape = BrassPlateShape(10.dp)
    return clip(shape).background(Brush.linearGradient(listOf(Theatre.ink3, Theatre.ink2)))
        .border(.65.dp, Theatre.brassDeep.copy(alpha = .45f), shape)
}

@Composable
internal fun Modifier.brassButton(
    shape: Shape, primary: Boolean, destructive: Boolean, enabled: Boolean, onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .98f else 1f, tween(160))
    val edge = when {
        destructive -> Theatre.bad.copy(alpha = .75f)
        primary -> Theatre.brassHot.copy(alpha = .82f)
        else -> Theatre.brassDeep.copy(alpha = .55f)
    }
    val fill = when {
        destructive -> Theatre.bad.copy(alpha = .18f)
        primary -> Theatre.ink4
        else -> Theatre.ink3
    }
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = if (!enabled) .35f else if (pressed) .75f else 1f
    }.clip(shape)
        .background(Brush.linearGradient(listOf(fill, Theatre.ink2)))
        .border(.8.dp, edge, shape)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
internal fun ModalPanel(modifier: Modifier = Modifier, tint: Color = Theatre.brassHot, content: @Composable ColumnScope.() -> Unit) {
    val shape = BrassPlateShape(20.dp)
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(Theatre.ink4, Theatre.ink2)))
        .background(Brush.radialGradient(listOf(tint.copy(alpha = .11f), Color.Transparent)))
        .border(.9.dp, Theatre.brassDeep.copy(alpha = .72f), shape).padding(5.dp)
        .border(.5.dp, tint.copy(alpha = .12f), BrassPlateShape(16.dp)).padding(15.dp)) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrassSlider(value: Float, onValueChange: (Float) -> Unit, valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
                         steps: Int = 0, onValueChangeFinished: (() -> Unit)? = null) {
    Slider(value, onValueChange, valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished,
        thumb = { Box(Modifier.size(20.dp).background(Theatre.ivory, CircleShape).border(1.dp, Theatre.brassDeep, CircleShape)) },
        track = {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Theatre.ink4), contentAlignment = Alignment.CenterStart) {
                val fraction = (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)
                Spacer(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Theatre.brass, CircleShape))
            }
        })
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrassPullToRefresh(refreshing: Boolean, onRefresh: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { if (!refreshing) onRefresh() },
        modifier = Modifier.fillMaxSize(), state = pull, indicator = {
            if (refreshing || pull.distanceFraction > 0f) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(36.dp)
                    .background(Theatre.ink3, CircleShape).border(.7.dp, Theatre.brassDeep, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (refreshing) CircularProgressIndicator(Modifier.size(16.dp), color = Theatre.brass, strokeWidth = 2.dp)
                    else BrassIcon("arrow.clockwise", 18.dp, Modifier.rotate(180f * pull.distanceFraction))
                }
            }
        }, content = content)
}
