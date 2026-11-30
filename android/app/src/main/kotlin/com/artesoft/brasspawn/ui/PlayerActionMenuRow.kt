package com.artesoft.brasspawn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.artesoft.brasspawn.data.t

@Composable
internal fun BrassArtworkButton(symbol: String, label: String, enabled: Boolean = true, selected: Boolean = false,
                               directional: Boolean = false, onClick: () -> Unit) {
    val rtl = directional && LocalLayoutDirection.current == LayoutDirection.Rtl
    val shape = CutCornerShape(7.dp)
    Box(Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)
        .background(if (selected) Theatre.brassGlow else Theatre.ink3, shape)
        .border(1.dp, if (selected) Theatre.brass else Theatre.rule, shape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        BrassIcon(symbol, 18.dp, if (rtl) Modifier.scale(-1f, 1f) else Modifier)
    }
}

private object PlayerMenuPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
                                   popupContentSize: IntSize): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val y = if (anchorBounds.bottom + popupContentSize.height <= windowSize.height) anchorBounds.bottom
            else anchorBounds.top - popupContentSize.height
        return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

@Composable
fun PlayerActionMenuRow(alias: String, actionTitle: String, onConfirm: () -> Unit,
                        content: @Composable RowScope.() -> Unit) {
    var open by remember(alias, actionTitle) { mutableStateOf(false) }
    var confirming by remember(alias, actionTitle) { mutableStateOf(false) }
    val label = t("online.playerActions", "Actions for %@", alias)
    Box(Modifier.fillMaxWidth()
        .pointerInput(alias) { detectTapGestures(onLongPress = { open = true }) }
        .pointerInput(alias) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        open = true
                        event.changes.forEach { it.consume() }
                    }
                }
            }
        }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            content()
            BrassArtworkButton("ellipsis", label) { open = true }
        }
        if (open) Popup(PlayerMenuPosition, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
            Panel(Modifier.widthIn(min = 160.dp, max = 260.dp), padding = PaddingValues(6.dp)) {
                ChipButton(actionTitle, destructive = true) { open = false; confirming = true }
            }
        }
    }
    if (confirming) ConfirmDialog(title = actionTitle, message = alias, confirm = actionTitle, dismiss = t("common.back", "Back"),
        destructive = true, onConfirm = { confirming = false; onConfirm() }, onDismiss = { confirming = false })
}
