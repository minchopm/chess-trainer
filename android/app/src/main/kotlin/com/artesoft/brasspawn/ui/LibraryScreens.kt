package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import com.artesoft.brasspawn.online.OnlineModel
import com.artesoft.brasspawn.online.PlayGamesAccount
import kotlinx.coroutines.CancellationException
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
    var mine by rememberSaveable { mutableStateOf(false) }
    var kept by rememberSaveable { mutableStateOf(false) }
    val shelf = if (mine) 2 else if (kept) 1 else 0
    var category by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val model = OnlineModel.shared(context)
    var onlineGames by remember(model, model.account) { mutableStateOf(emptyList<SavedGame>()) }
    var offset by remember(model, model.account) { mutableIntStateOf(0) }
    var nextOffset by remember(model, model.account) { mutableStateOf<Int?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var historyFailed by remember { mutableStateOf(false) }
    LaunchedEffect(model, shelf, retry) {
        if (shelf == 2 && (model.state == OnlineModel.State.Idle || model.state is OnlineModel.State.Offline) &&
            (PlayGamesAccount.player != null || (model.alias.isNotBlank() && !PlayGamesAccount.connected(context)))) model.connect()
    }
    LaunchedEffect(model, model.isSignedIn, shelf, offset, retry) {
        if (shelf != 2 || !model.isSignedIn) return@LaunchedEffect
        historyFailed = false
        try {
            val page = model.history(offset) ?: return@LaunchedEffect
            onlineGames = (page.games + onlineGames).distinctBy { it.id }
            nextOffset = page.nextOffset.takeIf { it - offset >= 50 }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { historyFailed = true }
    }
    val history = remember(store.history, onlineGames) { (store.history + onlineGames).distinctBy { it.id }.sortedByDescending { it.playedAt } }
    var selectedArchive by rememberSaveable { mutableStateOf<String?>(null) }
    var archiveAccount by rememberSaveable { mutableStateOf<String?>(null) }
    val restored = remember(selectedArchive, archiveAccount, model.account) {
        if (model.account.isNotEmpty() && model.account == archiveAccount) selectedArchive?.let { runCatching { SavedGame.decode(it) }.getOrNull() } else null
    }
    val saved = history.firstOrNull { it.id == selected } ?: restored?.takeIf { it.id == selected }
    if (saved != null) {
        BackHandler { selected = null }
        val pgn = "[FEN \"" + saved.startFEN + "\"]\n\n" + saved.notation
        ReplayScreen(saved.players, pgn, navigator, { selected = null },
            initialPly = store.progress.watchMark(saved.id)?.takeUnless { it.isFinished }?.ply ?: 0,
            onStep = { ply, total -> store.update { it.mark(saved.id, ply, total) } }) { Body(savedResult(saved)) }
        return
    }
    val game = store.library.classics.firstOrNull { it.id == selected }
    if (game != null) {
        BackHandler { selected = null }
        ReplayScreen(game.players, game.moves, navigator, { selected = null },
            initialPly = store.progress.watchMark(game.id)?.takeUnless { it.isFinished }?.ply ?: 0,
            onStep = { ply, total -> store.update { it.mark(game.id, ply, total) } }) {
            Body(game.occasion)
            ChipButton(t("watch.saved", "Saved"), primary = store.progress.isFavourite(game.id)) {
                store.update { it.toggleFavourite(game.id) }
            }
        }
    } else {
        Screen(t("progress.watch", "Watch"), navigator::back, maxWidth = readingWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mine) Body(t("history.yours", "Your games"), Modifier.weight(1f))
                else TextInput(query, { query = it }, t("watch.search", "Player, event or year"), Modifier.weight(1f))
                BrassArtworkButton(if (mine) "clock.arrow.circlepath" else "clock", t("history.yours", "Your games"), selected = mine) {
                    mine = !mine
                }
                if (!mine) BrassArtworkButton(if (kept) "star.fill" else "star", t("watch.savedOnly", "Saved games only"), selected = kept) {
                    kept = !kept
                }
            }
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
                        else -> store.progress.watchMark(it.id)?.isFinished == false
                    }
                }
                when (sort) {
                    1 -> filtered.sortedByDescending { it.year }
                    2 -> filtered.sortedByDescending { store.progress.watchMark(it.id)?.at ?: 0.0 }
                    else -> filtered
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                if (shelf == 2) {
                    val own = history
                    if (own.isEmpty()) item { Body(t("history.none", "Games you play are kept here.")) }
                    items(own, key = { it.id }) { g ->
                        Panel(Modifier.fillMaxWidth().clickable {
                            selected = g.id
                            selectedArchive = if (g.source == "online") g.encode() else null
                            archiveAccount = model.account
                        }) {
                            Body(g.players)
                            val date = java.text.DateFormat.getDateInstance().format(java.util.Date((g.playedAt * 1000).toLong()))
                            Body(listOf(date, savedResult(g), t("watch.moveCount", "%lld moves", (g.moveCount + 1) / 2)).joinToString(" · "), size = 13)
                        }
                    }
                    if (historyFailed || model.state is OnlineModel.State.Offline) item {
                        ChipButton(t("common.tryAgain", "Try again")) { retry++ }
                    } else nextOffset?.let { next -> item { ChipButton(t("settings.more", "More")) { offset = next } } }
                } else if (games.isEmpty()) item {
                    if (store.library.classics.isEmpty()) com.artesoft.brasspawn.ui.training.LibraryNotice(store.isLibraryLoaded, t("watch.games", "games"))
                    else Body(t("watch.nothingFound", "No game matches that."))
                } else items(games, key = { it.id }) { g ->
                    Panel(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { selected = g.id }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Body(g.players, size = 16); Body(g.occasion, size = 13, color = Theatre.ivoryDim) }
                            val favourite = store.progress.isFavourite(g.id)
                            BrassArtworkButton(if (favourite) "star.fill" else "star", t("watch.keep", "Save this game"), selected = favourite) {
                                store.update { it.toggleFavourite(g.id) }
                            }
                        }
                        store.progress.watchMark(g.id)?.let { mark -> Body("${(mark.fraction * 100).roundToInt()}%", size = 12) }
                        Body(t("watch.moveCount", "%lld moves", g.moveCount), size = 12, color = Theatre.brassHot)
                    }
                }
            }
        }
    }
}

private fun savedResult(game: SavedGame): String = when (game.result) {
    "win" -> t("history.won", "Won")
    "loss" -> t("history.lost", "Lost")
    "draw" -> t("history.drew", "Drawn")
    else -> game.result
}

@Composable
fun GuessGame(navigator: Navigator) {
    val context = LocalContext.current
    val store = TrainingStore.shared(context)
    val games = store.library.games
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    fun next() {
        attempt++
        val seen = store.progress.eloGuesses.mapTo(HashSet()) { it.gameID }
        id = (games.filter { it.id !in seen }.randomOrNull() ?: games.randomOrNull())?.id
    }
    LaunchedEffect(games) { if (id == null && games.isNotEmpty()) next() }
    val game = games.firstOrNull { it.id == id }
    if (game == null) {
        Screen(t("progress.guessTheElo", "Guess the Elo"), navigator::back) {
            com.artesoft.brasspawn.ui.training.LibraryNotice(store.isLibraryLoaded, t("progress.games", "Games"))
        }
        return
    }
    key(game.id, attempt) {
        var white by rememberSaveable { mutableIntStateOf(1600) }
        var black by rememberSaveable { mutableIntStateOf(1600) }
        var submitted by rememberSaveable { mutableStateOf(false) }
        var denied by rememberSaveable { mutableStateOf(false) }
        com.artesoft.brasspawn.ui.training.TrainingAllowance(TrainingActivity.GUESS_THE_ELO, submitted, navigator, denied)
        ReplayScreen(t("progress.guessTheElo", "Guess the Elo"), game.moves, navigator, navigator::back, guessMode = true, pause = submitted || denied, allowContinue = false, guessRatings = if (submitted) game.white to game.black else null) {
            Body(game.subtitle)
            if (submitted) {
                val result = EloPairGuess(white, black, game.white, game.black)
                androidx.compose.ui.window.Dialog(onDismissRequest = navigator::back) {
                    Panel(Modifier.fillMaxWidth().widthIn(max = 420.dp)) {
                        Body(result.verdict.title, size = 25)
                        Body(result.summary)
                        listOf(Triple(t("guess.white", "White"), white, game.white), Triple(t("guess.black", "Black"), black, game.black)).forEach { (side, guess, actual) ->
                            Label(side)
                            Body(t("guess.youSaid", "You said") + " · " + guess + "    " + t("guess.actual", "Actual") + " · " + actual)
                        }
                        val stats = store.progress.eloGuessStats
                        if (stats.judged > 1) Body(t("guess.judgedSummary", "%lld games judged · average miss %lld points", stats.judged, stats.averageError), size = 13)
                        ChipButton(t("guess.newGame", "New game"), primary = true, onClick = ::next)
                    }
                }
            } else {
                GuessSlider(t("color.white", "White"), white) { white = it }
                GuessSlider(t("color.black", "Black"), black) { black = it }
                ChipButton(t("guess.lockIn", "Lock in"), primary = true) {
                    if (!store.beginAttempt(TrainingActivity.GUESS_THE_ELO)) {
                        denied = true
                    } else {
                        submitted = true
                        store.update { old ->
                            old.copy(eloGuesses = old.eloGuesses + EloGuessRecord(gameID = game.id,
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
                 orientation: PieceColor = PieceColor.WHITE, guessMode: Boolean = false, pause: Boolean = false,
                 allowContinue: Boolean = true, guessRatings: Pair<Int, Int>? = null, content: @Composable ColumnScope.() -> Unit) {
    val game by produceState<GameImport?>(null, moves) {
        value = withContext(Dispatchers.Default) { GameImport.read(moves) }
    }
    val line by produceState<List<Position>>(emptyList(), game) {
        value = withContext(Dispatchers.Default) {
            val parsed = game ?: return@withContext emptyList()
            parsed.moves.runningFold(parsed.start) { p, m -> p.make(m) }
        }
    }
    var ply by rememberSaveable(moves) { mutableIntStateOf(initialPly) }
    var playing by rememberSaveable(moves) { mutableStateOf(true) }
    val rates = if (guessMode) listOf(.5, 1.0, 2.0) else listOf(.5, 1.0, 1.5, 2.0, 3.0)
    var rateIndex by rememberSaveable(moves) { mutableIntStateOf(1) }
    LaunchedEffect(pause) { if (pause) playing = false }
    val index = ply.coerceIn(0, maxOf(0, line.lastIndex))
    fun step(i: Int) { if (i in line.indices) { ply = i; onStep(i, line.lastIndex) } }
    LaunchedEffect(playing, index, line, rateIndex) {
        if (line.isEmpty()) return@LaunchedEffect
        if (playing && index < line.lastIndex) { delay((900 / rates[rateIndex]).toLong()); step(index + 1) } else playing = false
    }
    val position = line.getOrNull(index) ?: Position.start
    Screen(title, back) {
        BoardScreenLayout(board = {
            val last = game?.moves?.getOrNull(index - 1)
            Column {
                if (guessMode) PlayerBar(t("guess.black", "Black"), guessRatings?.second, PieceColor.BLACK, position = position)
                ChessBoard(position, Modifier.fillMaxWidth(), orientation = orientation, lastMove = last?.let { it.from to it.to })
                if (guessMode) PlayerBar(t("guess.white", "White"), guessRatings?.first, PieceColor.WHITE, position = position)
            }
        }, panel = {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                BrassArtworkButton("backward.end.fill", t("board.startOver", "Start over"), index > 0, directional = true) { playing = false; step(0) }
                BrassArtworkButton("backward.fill", t("guess.back", "Back"), index > 0, directional = true) { playing = false; step(index - 1) }
                BrassArtworkButton(if (playing) "pause.fill" else "play.fill", if (playing) t("guess.pause", "Pause") else t("guess.play", "Play"),
                    line.size > 1) {
                    if (!playing && index == line.lastIndex) step(0)
                    playing = !playing
                }
                BrassArtworkButton("forward.fill", t("guess.forward", "Forward"), index < line.lastIndex, directional = true) { playing = false; step(index + 1) }
                BrassArtworkButton("forward.end.fill", t("guess.forward", "Forward") + " · " + maxOf(0, line.lastIndex), index < line.lastIndex, directional = true) { playing = false; step(line.lastIndex) }
                ChipButton("${rates[rateIndex].toString().removeSuffix(".0")}×") { rateIndex = (rateIndex + 1) % rates.size }
            }
            val san = remember(line, index) {
                game?.moves?.getOrNull(index - 1)?.let { move -> line.getOrNull(index - 1)?.san(move) }
            }
            Body(listOfNotNull(san, "$index / ${maxOf(0, line.lastIndex)}").joinToString(" · "), size = 13)
            if (line.size > 1) Slider(index.toFloat(), { playing = false; step(it.roundToInt()) }, valueRange = 0f..line.lastIndex.toFloat())
            content()
            if (allowContinue) ChipButton(t("watch.continueHere", "Play on from here"), enabled = line.isNotEmpty()) {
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
                BrassArtworkButton("backward.fill", t("guess.back", "Back"), enabled = ply > 0, directional = true) { ply-- }
                BrassArtworkButton("forward.fill", t("guess.forward", "Forward"), enabled = ply < history.lastIndex, directional = true) { ply++ }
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
