package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.*
import com.artesoft.brasspawn.data.*
import com.artesoft.brasspawn.engine.StockfishEngine
import com.artesoft.brasspawn.training.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun WatchLibrary(navigator: Navigator) {
    val store = TrainingStore.shared(LocalContext.current)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var shelf by rememberSaveable { mutableIntStateOf(0) }
    var category by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val saved = store.history.firstOrNull { it.id == selected }
    if (saved != null) {
        BackHandler { selected = null }
        val pgn = "[FEN \"" + saved.startFEN + "\"]\n\n" + saved.notation
        ReplayScreen(saved.players, pgn, navigator, { selected = null },
            initialPly = store.progress.watchMark(saved.id)?.ply ?: 0,
            onStep = { ply, total -> store.update { it.mark(saved.id, ply, total) } }) { Body(saved.result) }
        return
    }
    val game = store.library.classics.firstOrNull { it.id == selected }
    if (game != null) {
        BackHandler { selected = null }
        ReplayScreen(game.players, game.moves, navigator, { selected = null },
            initialPly = store.progress.watchMark(game.id)?.ply ?: 0,
            onStep = { ply, total -> store.update { it.mark(game.id, ply, total) } }) {
            Body(game.occasion)
            ChipButton(t("watch.saved", "Saved"), primary = store.progress.isFavourite(game.id)) {
                store.update { it.toggleFavourite(game.id) }
            }
        }
    } else {
        Screen(t("progress.watch", "Watch"), navigator::back, maxWidth = readingWidth) {
            Segmented(listOf(t("progress.watch", "Watch"), t("watch.saved", "Saved"), t("history.yours", "Your games")), shelf) { shelf = it }
            TextInput(query, { query = it }, t("watch.search", "Player, event or year"), Modifier.fillMaxWidth())
            if (shelf == 0 && query.isBlank()) Segmented(
                listOf(t("watch.named", "Named games"), t("watch.everything", "Everything"), t("watch.continue", "Continue")),
                category) { category = it }
            if (shelf != 2) Segmented(listOf(t("watch.byLength", "Shortest"), t("watch.byYear", "Newest"), t("watch.byRecent", "Last opened")),
                sort) { sort = it }
            val games = remember(store.library.classics, query, shelf, category, sort, store.progress.favourites, store.progress.watched) {
                val filtered = store.library.classics.filter {
                    query.trim().lowercase() in it.haystack && when {
                        shelf == 1 -> store.progress.isFavourite(it.id)
                        query.isNotBlank() || category == 1 -> true
                        category == 0 -> it.notable
                        else -> store.progress.watchMark(it.id) != null
                    }
                }
                when (sort) {
                    1 -> filtered.sortedByDescending { it.year }
                    2 -> filtered.sortedByDescending { store.progress.watchMark(it.id)?.at ?: 0.0 }
                    else -> filtered.sortedBy { it.moveCount }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                if (shelf == 2) {
                    val own = store.history.filter { it.players.contains(query.trim(), ignoreCase = true) }
                    if (own.isEmpty()) item { Body(t("history.none", "Games you play are kept here.")) }
                    items(own, key = { it.id }) { g -> ChipButton(g.players + " · " + g.result) { selected = g.id } }
                } else items(games, key = { it.id }) { g ->
                    Panel(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { selected = g.id }) {
                        Body(g.players, size = 16); Body(g.occasion, size = 13, color = Theatre.ivoryDim)
                        Body(t("watch.moveCount", "%lld moves", g.moveCount), size = 12, color = Theatre.brassHot)
                    }
                }
            }
        }
    }
}

@Composable
fun GuessGame(navigator: Navigator) {
    val context = LocalContext.current
    val store = TrainingStore.shared(context)
    val games = store.library.games
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    fun next() {
        val seen = store.progress.eloGuesses.mapTo(HashSet()) { it.gameID }
        id = (games.filter { it.id !in seen }.randomOrNull() ?: games.randomOrNull())?.id
    }
    LaunchedEffect(games) { if (id == null && games.isNotEmpty()) next() }
    val game = games.firstOrNull { it.id == id }
    if (game == null) { Screen(t("progress.guessTheElo", "Guess the Elo"), navigator::back) {}; return }
    key(game.id) {
        var white by rememberSaveable { mutableIntStateOf(1500) }
        var black by rememberSaveable { mutableIntStateOf(1500) }
        var submitted by rememberSaveable { mutableStateOf(false) }
        ReplayScreen(t("progress.guessTheElo", "Guess the Elo"), game.moves, navigator, navigator::back) {
            Body(game.subtitle)
            if (submitted) {
                val result = EloPairGuess(white, black, game.white, game.black)
                Body(result.verdict.title + " · " + result.summary)
                Body(t("color.white", "White") + " · " + game.white + "     " + t("color.black", "Black") + " · " + game.black)
                ChipButton(t("common.next", "Next"), onClick = ::next)
            } else {
                GuessSlider(t("color.white", "White"), white) { white = it }
                GuessSlider(t("color.black", "Black"), black) { black = it }
                ChipButton(t("guess.lockIn", "Lock in"), primary = true) {
                    val billing = Billing.shared(context)
                    if (!billing.hasAccess && store.progress.freeRemaining(TrainingActivity.GUESS_THE_ELO) <= 0) {
                        navigator.open(Destination.PURCHASES)
                    } else {
                        submitted = true
                        store.update { old ->
                            val progress = if (billing.hasAccess) old else old.recordFreeUse(TrainingActivity.GUESS_THE_ELO)
                            progress.copy(eloGuesses = progress.eloGuesses + EloGuessRecord(gameID = game.id,
                                whiteGuess = white, blackGuess = black, whiteActual = game.white, blackActual = game.black))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuessSlider(label: String, value: Int, change: (Int) -> Unit) {
    Body("$label · $value")
    Slider(value.toFloat(), { change((it / EloGuess.step).roundToInt() * EloGuess.step) },
        valueRange = EloGuess.range.first.toFloat()..EloGuess.range.last.toFloat())
}

@Composable
fun ReplayScreen(title: String, moves: String, navigator: Navigator, back: () -> Unit,
                 initialPly: Int = 0, continueLocked: Boolean = false, onStep: (Int, Int) -> Unit = { _, _ -> },
                 content: @Composable ColumnScope.() -> Unit) {
    val line by produceState<List<Position>>(emptyList(), moves) {
        value = withContext(Dispatchers.Default) {
            val game = GameImport.read(moves) ?: return@withContext emptyList()
            game.moves.runningFold(game.start) { p, m -> p.make(m) }
        }
    }
    var ply by rememberSaveable(moves) { mutableIntStateOf(initialPly) }
    var playing by rememberSaveable(moves) { mutableStateOf(false) }
    val index = ply.coerceIn(0, maxOf(0, line.lastIndex))
    fun step(i: Int) { if (i in line.indices) { ply = i; onStep(i, line.lastIndex) } }
    LaunchedEffect(playing, index, line) {
        if (playing && index < line.lastIndex) { delay(900); step(index + 1) } else playing = false
    }
    val position = line.getOrNull(index) ?: Position.start
    Screen(title, back) {
        BoardScreenLayout(board = { ChessBoard(position, Modifier.fillMaxWidth()) }, panel = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChipButton("◀", enabled = index > 0) { playing = false; step(index - 1) }
                ChipButton(if (playing) "Ⅱ" else "▶", enabled = line.size > 1) {
                    if (!playing && index == line.lastIndex) step(0)
                    playing = !playing
                }
                ChipButton("▶|", enabled = index < line.lastIndex) { playing = false; step(index + 1) }
                Body("$index / " + maxOf(0, line.lastIndex))
            }
            if (line.size > 1) Slider(index.toFloat(), { playing = false; step(it.roundToInt()) }, valueRange = 0f..line.lastIndex.toFloat())
            content()
            ChipButton(t("board.continue", "Continue on board")) {
                if (continueLocked) navigator.open(Destination.PURCHASES)
                else navigator.openBoard(line.take(index + 1).map { it.fen })
            }
        })
    }
}

@Composable
fun AnalysisBoard(navigator: Navigator) {
    val context = LocalContext.current
    val settings = Settings.shared(context)
    var history by rememberSaveable { mutableStateOf(ArrayList(navigator.boardLine.ifEmpty { listOf(Position.start.fen) })) }
    var ply by rememberSaveable { mutableIntStateOf(history.lastIndex) }
    var flipped by rememberSaveable { mutableStateOf(false) }
    var paste by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var engineWhite by rememberSaveable { mutableStateOf(false) }
    var engineBlack by rememberSaveable { mutableStateOf(false) }
    val position = remember(history, ply) { Position.fromFen(history[ply]) ?: Position.start }
    fun push(next: Position) { history = ArrayList(history.take(ply + 1) + next.fen); ply++ }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) {
        PositionEditor(position.fen, cancel = { editing = false }) { next ->
            history = arrayListOf(next.fen); ply = 0
            engineWhite = false; engineBlack = false; editing = false
        }
        return
    }
    var gameId by rememberSaveable(history.first()) { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var savedLine by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(history, ply) {
        if (!position.isGameOver || ply != history.lastIndex || history.size <= 1 || position.fen == savedLine) return@LaunchedEffect
        val sans = withContext(Dispatchers.Default) {
            history.zipWithNext().map { (before, after) ->
                val p = Position.fromFen(before) ?: return@withContext null
                val move = p.legalMoves().firstOrNull { p.make(it).fen == after } ?: return@withContext null
                p.san(move)
            }.joinToString(" ")
        } ?: return@LaunchedEffect
        val yours = if (!engineWhite) PieceColor.WHITE else if (!engineBlack) PieceColor.BLACK else null
        val winner = if (position.isCheckmate) position.sideToMove.opponent else null
        val result = when { winner == null -> "draw"; yours != null -> if (yours == winner) "win" else "loss"
            winner == PieceColor.WHITE -> "1-0"; else -> "0-1" }
        val engineName = if (settings.reckless) "Reckless" else "Stockfish"
        TrainingStore.shared(context).saveGame(SavedGame(id = gameId, startFEN = history.first(), notation = sans,
            result = result, white = if (engineWhite) engineName else "", black = if (engineBlack) engineName else "",
            yourColor = yours?.name?.lowercase(), source = "board"))
        savedLine = position.fen
    }
    val engineTurn = if (position.sideToMove == PieceColor.WHITE) engineWhite else engineBlack
    LaunchedEffect(position, engineTurn) {
        if (engineTurn && !position.isGameOver && ply == history.lastIndex) {
            try {
                val move = StockfishEngine.shared(context).chooseMove(position.fen, movetimeMs = 500)
                move?.let(position::makeUci)?.let(::push)
            } catch (e: com.artesoft.brasspawn.engine.EngineException) {
                note = e.localizedMessage.orEmpty()
                engineWhite = false; engineBlack = false
            }
        }
    }
    Screen(t("play.board", "Board"), navigator::back) {
        BoardScreenLayout(board = {
            ChessBoard(position, Modifier.fillMaxWidth(), orientation = if (flipped) PieceColor.BLACK else PieceColor.WHITE,
                showCoordinates = settings.coordinates, darkSet = settings.darkSet,
                legalMoves = if (engineTurn) emptyList() else position.legalMoves(), onMove = { push(position.make(it)) })
        }, panel = {
            Row {
                ChipButton("◀", enabled = ply > 0) { ply-- }
                ChipButton("▶", enabled = ply < history.lastIndex) { ply++ }
                ChipButton(t("board.flip", "Flip")) { flipped = !flipped }
            }
            for (white in listOf(true, false)) {
                val engine = if (white) engineWhite else engineBlack
                ChipButton((if (white) t("color.white", "White") else t("color.black", "Black")) + " · " +
                    if (engine) (if (settings.reckless) "Reckless" else "Stockfish") else t("play.you", "You")) {
                    if (white) engineWhite = !engineWhite else engineBlack = !engineBlack
                }
            }
            ChipButton(t("editor.title", "Set the position up")) { editing = true }
            TextInput(paste, { paste = it }, "FEN / PGN / UCI", Modifier.fillMaxWidth())
            ChipButton(t("board.import", "Import"), enabled = paste.isNotBlank()) {
                val game = GameImport.read(paste)
                if (game == null) note = t("board.invalidPosition", "Invalid position") else {
                    engineWhite = false; engineBlack = false
                    gameId = java.util.UUID.randomUUID().toString(); savedLine = ""
                    history = ArrayList(game.moves.runningFold(game.start) { p, m -> p.make(m) }.map { it.fen })
                    ply = history.lastIndex
                    note = game.stoppedAt?.token.orEmpty()
                }
            }
            if (note.isNotEmpty()) Body(note)
            ScanButton(navigator)
        })
    }
}
