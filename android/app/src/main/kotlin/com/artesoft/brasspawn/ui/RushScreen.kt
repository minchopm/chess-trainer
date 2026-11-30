package com.artesoft.brasspawn.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.artesoft.brasspawn.chess.*
import com.artesoft.brasspawn.training.*
import com.artesoft.brasspawn.data.*
import kotlinx.coroutines.delay

@Composable
fun RushScreen(navigator: Navigator) {
    val context = LocalContext.current
    val store = TrainingStore.shared(context)
    val settings = Settings.shared(context)
    var duration by remember { mutableDoubleStateOf(300.0) }
    var run by remember { mutableStateOf<RushRun?>(null) }
    var finished by remember { mutableStateOf(false) }
    var remaining by remember { mutableIntStateOf(0) }
    var puzzle by remember { mutableStateOf<Puzzle?>(null) }
    var position by remember { mutableStateOf(Position.start) }
    var step by remember { mutableIntStateOf(0) }
    val seen = remember { mutableSetOf<String>() }
    fun next(r: RushRun) {
        puzzle = ItemSelector.nextRushPuzzle(store.library.puzzles, r.targetRating(store.progress.rating(TrainingMode.TACTICS)), seen)
        puzzle?.let { p ->
            seen.add(p.id)
            position = Position.fromFen(p.fen) ?: Position.start
            step = 0
        }
    }
    fun finish(r: RushRun) {
        if (finished) return
        finished = true
        store.update { it.record(RushRecord(r.solved, r.bestStreak, r.settings.duration, com.artesoft.brasspawn.match.nowSeconds()), r.attempts) }
    }
    fun score(r: RushRun, p: Puzzle, solved: Boolean) {
        val result = r.record(solved, p.rating)
        run = result
        if (result.isOver) finish(result) else next(result)
    }
    LaunchedEffect(run?.startedAt, finished) {
        while (!finished) {
            val r = run ?: break
            remaining = kotlin.math.ceil(r.remaining()).toInt()
            if (remaining <= 0) { finish(r); break }
            delay(150)
        }
    }
    Screen(t("progress.rush", "Rush"), navigator::back) {
        BoardScreenLayout(board = {
            ChessBoard(position, Modifier.fillMaxWidth(), orientation = puzzle?.sideToMove ?: PieceColor.WHITE,
                legalMoves = if (run != null && !finished) position.legalMoves() else emptyList(),
                showCoordinates = settings.coordinates, darkSet = settings.darkSet) { move ->
                val r = run ?: return@ChessBoard
                val p = puzzle ?: return@ChessBoard
                if (finished) return@ChessBoard
                if (!r.hasTimeLeft()) { finish(r); return@ChessBoard }
                val after = position.make(move)
                if (p.solution.getOrNull(step) != move.uci && !(p.mate && after.isCheckmate)) {
                    score(r, p, false)
                } else {
                    position = after
                    step++
                    if (step < p.solution.size && !after.isCheckmate) {
                        position.makeUci(p.solution[step])?.let { position = it }
                        step++
                    }
                    if (step >= p.solution.size || after.isCheckmate) score(r, p, true)
                }
            }
        }, panel = {
            val r = run
            if (r == null || finished) {
                if (r != null) Body(t("rush.solved", "Solved") + " · " + r.solved)
                Segmented(RushSettings.choices.map(RushSettings::label), RushSettings.choices.indexOf(duration)) { duration = RushSettings.choices[it] }
                ChipButton(t("rush.startRun", "Start run"), enabled = store.library.puzzles.isNotEmpty(), primary = true) {
                    val pro = Billing.shared(context).hasAccess
                    if (!pro && store.progress.freeRemaining(TrainingActivity.RUSH) == 0) navigator.open(Destination.PURCHASES)
                    else {
                        if (!pro) store.update { it.recordFreeUse(TrainingActivity.RUSH) }
                        seen.clear()
                        val fresh = RushRun(RushSettings(duration))
                        run = fresh
                        finished = false
                        remaining = duration.toInt()
                        next(fresh)
                    }
                }
            } else {
                Body("%d:%02d".format(remaining / 60, remaining % 60), size = 26)
                Body(t("rush.solved", "Solved") + " · " + r.solved + "     " + t("rush.missed", "Missed") + " · " + r.missed)
                ChipButton(t("rush.finish", "Finish run")) { finish(r) }
            }
        })
    }
}
