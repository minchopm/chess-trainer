package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.*
import com.artesoft.brasspawn.training.*
import com.artesoft.brasspawn.data.*
import com.artesoft.brasspawn.ui.training.TrainingModal
import com.artesoft.brasspawn.ui.training.TrainingAllowance
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun RushScreen(navigator: Navigator) {
    val context = LocalContext.current
    val store = TrainingStore.shared(context)
    val settings = Settings.shared(context)
    val scope = rememberCoroutineScope()
    var duration by remember { mutableDoubleStateOf(300.0) }
    var run by remember { mutableStateOf<RushRun?>(null) }
    var finished by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var previousBest by remember { mutableIntStateOf(0) }
    var remaining by remember { mutableIntStateOf(0) }
    var puzzle by remember { mutableStateOf<Puzzle?>(null) }
    var position by remember { mutableStateOf(Position.start) }
    var lastMove by remember { mutableStateOf<Pair<Square, Square>?>(null) }
    var step by remember { mutableIntStateOf(0) }
    var replying by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var denied by remember { mutableStateOf(false) }
    TrainingAllowance(TrainingActivity.RUSH, run != null, navigator, denied)
    val seen = remember { mutableSetOf<String>() }
    fun finish(r: RushRun) {
        if (finished || run !== r) return
        finished = true
        leaving = false
        store.update { it.record(RushRecord(r.solved, r.bestStreak, r.settings.duration, com.artesoft.brasspawn.match.nowSeconds()), r.attempts) }
    }
    fun next(r: RushRun) {
        val rating = store.progress.rating(RatedPool.Rush(r.settings.duration.toInt() / 60))
        val candidate = ItemSelector.nextRushPuzzle(store.library.puzzles, r.targetRating(rating), seen)
        val start = candidate?.let { Position.fromFen(it.fen) }
        if (candidate == null || start == null) { finish(r); return }
        seen.add(candidate.id)
        puzzle = candidate
        position = start
        step = 0
        lastMove = null
    }
    fun start() {
        if (!store.beginAttempt(TrainingActivity.RUSH)) {
            run = null
            finished = false
            denied = true
            return
        }
        denied = false
        previousBest = store.progress.rushRecordsByDuration[duration.toInt()]?.solved ?: 0
        val fresh = RushRun(RushSettings(duration))
        seen.clear()
        flash = null
        run = fresh
        finished = false
        replying = false
        remaining = duration.toInt()
        next(fresh)
    }
    fun score(r: RushRun, p: Puzzle, solved: Boolean) {
        val result = r.record(solved, p.rating)
        run = result
        flash = solved to when {
            !solved -> t("rush.missedLeft", "Missed — %lld left", RushRun.allowedMisses - result.missed)
            result.streak >= 3 -> t("rush.inARow", "%lld in a row", result.streak)
            else -> t("tactics.solved", "Solved")
        }
        if (result.isOver || !result.hasTimeLeft()) finish(result) else next(result)
    }
    fun apply(uci: String): Boolean {
        val move = Move.fromUci(uci)?.let(position::legalMove) ?: return false
        position = position.make(move)
        lastMove = move.from to move.to
        step++
        return true
    }
    LaunchedEffect(run?.startedAt, finished) {
        while (!finished) {
            val current = run ?: break
            remaining = kotlin.math.ceil(current.remaining()).toInt()
            if (remaining <= 0) { finish(current); break }
            delay(150)
        }
    }
    val active = run != null && !finished
    fun back() { if (active) leaving = true else navigator.back() }
    BackHandler(active) { back() }
    Box(Modifier.fillMaxSize()) {
        Screen(t("progress.rush", "Rush"), ::back) {
            val r = run
            Segmented(listOf(t("common.practice", "Practice"), t("rush.rush", "Rush")), 1) { index ->
                if (index == 0) back()
            }
            if (r == null) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Panel(Modifier.fillMaxWidth()) {
                        Body(t("rush.rush", "Rush"), style = LocalFaces.current.display(22))
                        Body(t("rush.solveAsManyAsYou", "Solve as many as you can before the clock runs out. Puzzles start easy and get harder as you go. Three misses ends the run."), size = 14, color = Theatre.ivoryDim)
                        Spacer(Modifier.height(12.dp))
                        Label(t("rush.time", "Time"))
                        Segmented(RushSettings.choices.map(RushSettings::label), RushSettings.choices.indexOf(duration)) { duration = RushSettings.choices[it] }
                        Spacer(Modifier.height(12.dp))
                        ChipButton(t("rush.startRun", "Start run"), enabled = store.library.puzzles.isNotEmpty(), primary = true, onClick = ::start)
                    }
                    val records = store.progress.rushRecordsByDuration
                    if (records.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
                        Label(t("rush.yourBest", "Your best"))
                        records.toSortedMap().forEach { (seconds, record) ->
                            Body(RushSettings.label(seconds.toDouble()) + "   " + t("rush.recordLine", "%lld solved · best streak %lld", record.solved, record.bestStreak))
                        }
                    }
                }
            } else {
                val side = puzzle?.sideToMove ?: PieceColor.WHITE
                BoardScreenLayout(board = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerBar(t("rush.puzzle", "Puzzle"), puzzle?.rating, side.opponent, position = position)
                        ChessBoard(position, Modifier.fillMaxWidth(), orientation = side,
                            legalMoves = if (active && !replying) position.legalMoves() else emptyList(),
                            lastMove = lastMove, showCoordinates = settings.coordinates, darkSet = settings.darkSet) { move ->
                            val p = puzzle ?: return@ChessBoard
                            if (finished || replying || run !== r) return@ChessBoard
                            if (!r.hasTimeLeft()) { finish(r); return@ChessBoard }
                            val expected = p.solution.getOrNull(step) ?: return@ChessBoard
                            if (move.uci.take(4) != expected.take(4)) score(r, p, false)
                            else if (!apply(expected)) finish(r)
                            else if (step == p.solution.size) score(r, p, true)
                            else {
                                replying = true
                                scope.launch {
                                    delay(260)
                                    if (run === r && !finished) {
                                        if (!r.hasTimeLeft() || !apply(p.solution[step])) finish(r)
                                        else if (step == p.solution.size) score(r, p, true)
                                        replying = false
                                    }
                                }
                            }
                        }
                        PlayerBar(t("rush.you", "You"), store.progress.rating(TrainingMode.TACTICS), side, position = position)
                    }
                }, panel = {
                    Panel(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Body("%d:%02d".format(remaining / 60, remaining % 60), style = LocalFaces.current.figures(34, if (remaining <= 30) Theatre.bad else Theatre.ivory))
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                Body("${r.solved} / ${r.settings.target}", style = LocalFaces.current.figures(22, Theatre.ivory))
                                Body(t("rush.remainingMisses", "Mistakes remaining: %lld", RushRun.allowedMisses - r.missed), size = 13)
                            }
                        }
                        flash?.let { (solved, message) ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                BrassIcon(if (solved) "checkmark.circle.fill" else "xmark.circle.fill", 18.dp)
                                Body(message, color = if (solved) Theatre.good else Theatre.bad)
                            }
                        }
                        Body(t("common.sideToPlay", "%@ to play", com.artesoft.brasspawn.match.L.color(side)))
                    }
                }, controls = {
                    ChipButton(t("rush.endRun", "End run"), icon = "stop.circle", destructive = true) { finish(r) }
                })
            }
        }
        run?.takeIf { finished }?.let { result ->
            TrainingModal(tint = if (result.completedTarget) Theatre.warn else Theatre.brass) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    BrassIcon(if (result.completedTarget) "trophy.fill" else "flag.checkered", 34.dp)
                    Body(when {
                        result.completedTarget -> t("rush.allDone", "All %lld done", result.settings.target)
                        result.endedByMisses -> t("rush.threeMisses", "Three misses")
                        else -> t("rush.time", "Time")
                    }, style = LocalFaces.current.display(26))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    listOf(result.solved to t("progress.solved", "Solved"), result.bestStreak to t("rush.bestStreak", "Best streak"),
                        result.missed to t("rush.missed", "Missed")).forEach { (count, label) ->
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Body(count.toString(), size = 22)
                            Body(label, size = 13, color = Theatre.ivoryDim)
                        }
                    }
                }
                if (result.solved >= previousBest) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BrassIcon("sparkles", 20.dp)
                    Body(t("rush.newPersonalBest", "New personal best"), color = Theatre.warn)
                }
                ChipButton(t("common.tryAgain", "Try again"), Modifier.fillMaxWidth(), primary = true, onClick = ::start)
            }
        }
    }
    if (leaving) ConfirmDialog(t("rush.endYourRun", "End your run?"),
        t("rush.theClockIsStillGoing", "The clock is still going. Leaving now ends the run and keeps the score so far."),
        t("rush.endRun", "End run"), t("common.back", "Back"), { run?.let(::finish); navigator.back() }, { leaving = false }, destructive = true)
}
