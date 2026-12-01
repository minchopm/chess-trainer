package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.key
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.PieceColor
import com.artesoft.brasspawn.training.MoveGrade
import androidx.compose.foundation.layout.Arrangement
import com.artesoft.brasspawn.data.Settings
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.engine.StockfishEngine
import kotlinx.coroutines.launch

/** A full game against Stockfish at a strength the player chooses. */
@Composable
fun PlayScreen(navigator: Navigator) {
    var game by remember { mutableStateOf(0) }
    key(game) { PlayGame(navigator) { game++ } }
}

@Composable
private fun PlayGame(navigator: Navigator, reset: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings.shared(context) }
    val model = remember { PlayModel(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var engine by remember { mutableStateOf<StockfishEngine?>(null) }
    var showValues by remember { mutableStateOf(false) }
    var engineFailed by remember { mutableStateOf(false) }
    var preparing by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(settings.reckless) {
        if (settings.reckless) model.level = OpponentLevel.all.last()
        engine = runCatching { StockfishEngine.shared(context) { preparing = it } }
            .onFailure { engineFailed = true }.getOrNull()
    }

    var leaveAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val active = model.hasStarted && !model.isOver
    fun leave(action: () -> Unit) { if (active) leaveAction = action else action() }
    BackHandler(active) { leave(navigator::back) }
    leaveAction?.let { action ->
        ConfirmDialog(t("play.abandonThisGame", "Abandon this game?"),
            t("play.abandonReason", "You are %lld moves in. Leaving now loses the game and it will not be recorded.", model.moves.size / 2 + 1),
            t("progress.leave", "Leave"), t("common.back", "Back"), { leaveAction = null; action() }, { leaveAction = null }, destructive = true)
    }
    Screen(title = t("play.vsAI", "VS AI"), onBack = { leave(navigator::back) }) {
        val ready = engine
        BoardScreenLayout(
            board = {
                Column {
                    PlayerBar(
                        name = if (model.level.elo == null) engine?.name ?: "Stockfish" else model.level.name,
                        rating = model.level.elo, position = model.position, color = if (model.side == PieceColor.WHITE) PieceColor.BLACK else PieceColor.WHITE,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                        EvaluationBar(model.evaluation?.winProbability, playerIsWhite = model.side == PieceColor.WHITE, score = model.evaluation?.text)
                        Spacer(Modifier.width(6.dp))
                        ChessBoard(
                            position = model.position,
                            orientation = model.side,
                            legalMoves = model.boardMoves,
                            rings = model.rings,
                            premoveSquares = model.premoves.squares,
                            lastMove = model.lastMove,
                            arrows = model.arrows,
                            showCoordinates = settings.coordinates,
                            darkSet = settings.darkSet,
                            showValues = showValues && model.position.sideToMove == model.side,
                            modifier = Modifier.weight(1f),
                            onMove = { move ->
                                if (model.position.sideToMove != model.side) model.queue(move)
                                else engine?.let { r -> scope.launch { model.play(move, r) } }
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    PlayerBar(name = t("play.you", "You"), rating = com.artesoft.brasspawn.data.TrainingStore.shared(context).progress.overallRating, color = model.side, position = model.position)
                }
            },
            panel = {
                when {
                    engineFailed -> Panel(Modifier.fillMaxWidth()) {
                        Body(t("engine.failed", "The engine could not be started."), color = Theatre.bad)
                    }
                    ready == null -> Panel(Modifier.fillMaxWidth()) {
                        Body(t("engine.preparing", "Preparing the engine…") + "  ${(preparing * 100).toInt()}%", color = Theatre.ivoryDim)
                    }
                    !model.hasStarted -> {
                        SetupPanel(model, scan = { ScanButton(navigator, Modifier.fillMaxWidth(), fromSetup = true) }) { scope.launch { model.start(ready) } }
                    }
                    else -> {
                        Panel(Modifier.fillMaxWidth()) {
                            BasicText(model.statusText, style = LocalFaces.current.display(24))
                            Body(
                                t("play.opponentIs", "Opponent: %@", model.level.elo?.let { "${model.level.name} ($it)" } ?: ready.name),
                                size = 13, color = Theatre.ivoryDim,
                            )
                        }
                        if (!model.premoves.isEmpty || model.premoves.wasDropped) {
                            val count = model.premoves.count
                            Body(when (count) {
                                0 -> t("play.theQueueWasDroppedThe", "The queue was dropped — the engine's move made it impossible.")
                                1 -> t("play.oneQueued", "1 move queued — it plays as soon as the engine has moved.")
                                else -> t("play.movesQueued", "%lld moves queued — they play in order, and stop if one becomes impossible.", count)
                            }, size = 13, color = Theatre.brass)
                        }
                        model.summary?.let { summary ->
                            Panel(Modifier.fillMaxWidth()) {
                                BasicText(
                                    when (summary.result) {
                                        "win" -> t("play.gameOverWon", "Game over — you won")
                                        "loss" -> t("play.gameOverLost", "Game over — you lost")
                                        else -> t("play.gameOverDraw", "Game over — draw")
                                    },
                                    style = LocalFaces.current.display(22),
                                )
                                Spacer(Modifier.height(6.dp))
                                Body(t("play.errorBreakdown", "Accuracy: %1\$lld%% · Blunders: %2\$lld · Mistakes: %3\$lld · Inaccuracies: %4\$lld",
                                    summary.accuracy, summary.blunders, summary.mistakes, summary.inaccuracies), size = 13, color = Theatre.ivoryDim)
                                if (summary.noSeriousErrors) Body(t("play.noSeriousErrors", "No serious errors — that is the game to build on."), size = 13, color = Theatre.ivoryDim)
                            }
                        }
                        model.latestReview?.takeIf { model.coachingEnabled && model.summary == null }?.let { review ->
                            Panel(Modifier.fillMaxWidth()) {
                                Label(t("play.coach", "Coach"))
                                Spacer(Modifier.height(6.dp))
                                val grade = review.assessment.grade
                                Body(
                                    "${review.playedSan} — ${grade.label}", size = 15,
                                    style = LocalFaces.current.body(
                                        15, weight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                        color = when {
                                            grade == com.artesoft.brasspawn.training.MoveGrade.BLUNDER || grade == com.artesoft.brasspawn.training.MoveGrade.MISTAKE -> Theatre.bad
                                            grade == com.artesoft.brasspawn.training.MoveGrade.INACCURACY -> Theatre.warn
                                            else -> Theatre.good
                                        },
                                    ),
                                )
                                if (review.sentence.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Body(review.sentence, size = 13, color = Theatre.ivoryDim)
                                }
                                if (grade != com.artesoft.brasspawn.training.MoveGrade.BEST && review.principalVariation.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Body(t("play.mainLine", "Main line: %@", review.principalVariation), size = 12, color = Theatre.ivoryFaint)
                                }
                            }
                        }
                        Panel(Modifier.fillMaxWidth()) {
                            Label(t("play.moves", "Moves"))
                            model.moves.chunked(2).forEachIndexed { index, pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Body("${index + 1}.", Modifier.width(28.dp), size = 13, color = Theatre.ivoryDim)
                                    pair.forEach { move ->
                                        val color = when (move.grade) {
                                            MoveGrade.INACCURACY -> Theatre.warn
                                            MoveGrade.MISTAKE, MoveGrade.BLUNDER -> Theatre.bad
                                            else -> Theatre.ivory
                                        }
                                        Body(move.san, Modifier.width(62.dp), size = 13, color = color)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            controls = if (ready != null && model.hasStarted) {
                {
                    ActionBar {
                        if (!model.premoves.isEmpty) ChipButton(t("play.cancelPremoves", "Cancel %lld", model.premoves.count), icon = "xmark.circle", destructive = true) { model.clearQueue() }
                        else ActionButton(t("play.takeback", "Takeback"), "arrow.uturn.backward", enabled = model.moves.size >= 2 && !model.isThinking) { model.takeBack() }
                        ActionButton(t("play.hint", "Hint"), "lightbulb", enabled = !model.isThinking && !model.isOver) { scope.launch { model.hint(ready) } }
                        ActionButton(if (showValues) t("common.hide", "Hide") else t("common.values", "Values"), "number.square", enabled = !model.isThinking) { showValues = !showValues }
                        ActionButton(t("play.newGame", "New game"), "plus.circle", primary = true, onClick = reset)
                    }
                }
            } else null,
        )
    }
}

/**
 * How the game stands, as a column beside the board: the player's share of it
 * rises from their own edge. `share` is the player's winning chance, 0…1.
 */
@Composable
fun EvaluationBar(share: Double?, playerIsWhite: Boolean, score: String? = null) {
    val level by androidx.compose.animation.core.animateFloatAsState((share ?: 0.5).toFloat().coerceIn(0.03f, 0.97f), label = "evaluation")
    val mine = if (playerIsWhite) Theatre.ivory else Theatre.ink4
    val theirs = if (playerIsWhite) Theatre.ink4 else Theatre.ivory
    Column(
        Modifier.width(14.dp).fillMaxHeight().semantics { contentDescription = t("endgame.evaluation", "Evaluation %@", score ?: t("endgame.unknown", "unknown")) }
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
            .border(1.dp, Theatre.rule, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
    ) {
        Box(Modifier.fillMaxWidth().weight(1f - level).background(theirs))
        Box(Modifier.fillMaxWidth().weight(level).background(mine))
    }
}

@Composable
internal fun SetupPanel(model: PlayModel, scan: (@Composable () -> Unit)? = null, onStart: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        BasicText(t("play.newGame", "New game"), style = LocalFaces.current.display(24))
        Spacer(Modifier.height(4.dp))
        val reckless = Settings.shared(LocalContext.current).reckless
        if (reckless) Body(t("play.engineHasNoLadder", "%@ plays at full strength — it has no rating limiter. Change the engine in Settings to play a rated opponent.", "Reckless"), size = 13, color = Theatre.ivoryDim)
        else {
            Body(t("play.theEnginePlaysAtThe", "The engine plays at the strength you choose. Coaching grades each of your moves as you make it."), size = 13, color = Theatre.ivoryDim)
            Spacer(Modifier.height(12.dp))
            Label(t("play.strength", "Strength"))
            Spacer(Modifier.height(8.dp))
            val levels = OpponentLevel.all
            val index = levels.indexOf(model.level)
            Row(Modifier.fillMaxWidth().background(Theatre.ink2, BrassPlateShape(9.dp))
                .border(.75.dp, Theatre.brassDeep.copy(alpha = .48f), BrassPlateShape(9.dp)).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                BrassArtworkButton("chevron.left", t("guess.back", "Back")) { model.level = levels[(index - 1 + levels.size) % levels.size] }
                Body(model.level.elo?.let { "${model.level.name} ($it)" } ?: model.level.name,
                    Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center)
                BrassArtworkButton("chevron.right", t("guess.forward", "Forward")) { model.level = levels[(index + 1) % levels.size] }
            }
        }
        Spacer(Modifier.height(12.dp))
        Segmented(
            listOf(t("play.white", "White"), t("play.black", "Black")),
            if (model.side == PieceColor.WHITE) 0 else 1, Modifier.fillMaxWidth(),
        ) { model.side = if (it == 0) PieceColor.WHITE else PieceColor.BLACK }
        Spacer(Modifier.height(6.dp))
        Toggle(t("play.coachToggle", "Coach me after every move"), model.coachingEnabled) { model.coachingEnabled = it }
        Spacer(Modifier.height(8.dp))
        ChipButton(t("play.startGame", "Start game"), primary = true, onClick = onStart)
        if (scan != null) {
            Spacer(Modifier.height(8.dp))
            scan()
        }
    }
}
