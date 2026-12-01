@file:OptIn(ExperimentalLayoutApi::class)

package com.artesoft.brasspawn.ui.training

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.ui.BoardScreenLayout
import com.artesoft.brasspawn.ui.ModalPanel
import com.artesoft.brasspawn.ui.ChipButton
import com.artesoft.brasspawn.ui.Body
import com.artesoft.brasspawn.ui.Label
import com.artesoft.brasspawn.ui.LocalFaces
import com.artesoft.brasspawn.ui.Panel
import com.artesoft.brasspawn.ui.Theatre
import kotlin.math.abs

enum class FeedbackTone {
    CORRECT, PARTIAL, WRONG, NEUTRAL;

    val color: Color
        get() = when (this) {
            CORRECT -> Theatre.good
            PARTIAL -> Theatre.warn
            WRONG -> Theatre.bad
            NEUTRAL -> Theatre.ivoryDim
        }
}

/**
 * The shared frame of every training mode: the board and its two player rows,
 * the scrollable coach/prompt cards, and the action bar anchored at the foot.
 *
 * In portrait the board sits on top, sized so the cards and controls remain
 * reachable below it; in landscape or wide tablet windows the reading column
 * stands beside the board.
 */
@Composable
fun TrainingLayout(
    modifier: Modifier = Modifier,
    board: @Composable (Dp) -> Unit,
    panel: @Composable ColumnScope.() -> Unit,
    controls: @Composable () -> Unit,
) {
    BoardScreenLayout(modifier, board, panel, controls)
}

/** Small uppercase brass pills that wrap cleanly onto new lines when needed. */
@Composable
fun TagRow(tags: List<String>, modifier: Modifier = Modifier) {
    if (tags.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (tag in tags) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Theatre.brass.copy(alpha = 0.10f))
                    .border(0.7.dp, Theatre.brass.copy(alpha = 0.28f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Label(tag, size = 9, color = Theatre.brassHot)
            }
        }
    }
}

/** A card marked along its leading edge with a verdict colour. */
@Composable
fun VerdictCard(
    tone: FeedbackTone,
    title: String,
    lines: List<String> = emptyList(),
    modifier: Modifier = Modifier,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Panel(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(tone.color),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Body(
                    title,
                    size = 21,
                    style = LocalFaces.current.body(21, weight = FontWeight.SemiBold, color = Theatre.ivory),
                )
                for (line in lines) {
                    Body(line, size = 13, color = Theatre.ivoryDim)
                }
                extra?.invoke(this)
            }
        }
    }
}

/** Shown while a JSON library is decoding on the background thread, or if absent. */
@Composable
fun LibraryNotice(isLoaded: Boolean, what: String) {
    Panel(Modifier.fillMaxWidth()) {
        Body(
            if (!isLoaded) t("common.loading", "Loading %@…", what)
            else t("common.nothingBundled", "No %@ bundled", what),
            color = Theatre.ivoryDim,
        )
    }
}

/** Formats "1200 → 1232 (+32)" in the monospaced figure face. */
@Composable
fun RatingDeltaRow(before: Int, after: Int) {
    val delta = after - before
    val sign = if (delta >= 0) "+" else "−"
    val tone = when {
        delta > 0 -> Theatre.good
        delta < 0 -> Theatre.bad
        else -> Theatre.ivoryDim
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(t("progress.rating", "Rating"), size = 9, color = Theatre.ivoryFaint)
        BasicText(
            "\u2066$before → $after ($sign${abs(delta)})\u2069",
            style = LocalFaces.current.figures(13, tone),
        )
    }
}

/**
 * Full-screen dimmed theatre backdrop for wrong-move interruptions and puzzle
 * completions. Drawn in-tree rather than in a separate window so the dimmed
 * board remains visible behind it.
 */
@Composable
fun TrainingModal(
    tint: Color = Theatre.brassHot,
    onBackdropTap: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Theatre.shadow.copy(alpha = 0.84f))
            .background(
                Brush.radialGradient(
                    colors = listOf(Theatre.brassGlow.copy(alpha = 0.14f), Color.Transparent),
                    radius = 680f,
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onBackdropTap?.invoke() }
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        ModalPanel(Modifier.widthIn(max = 400.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}, tint) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        }
    }
}

/** A modal action button whose text scales/ellipsizes gracefully in long locales. */
@Composable
fun ModalButton(
    title: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: String? = null,
    onClick: () -> Unit,
) {
    ChipButton(title, modifier, primary = primary, enabled = enabled, icon = icon, bodySize = true, onClick = onClick)
}
