package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import com.artesoft.brasspawn.online.OnlineModel
import com.artesoft.brasspawn.online.PlayGamesAccount
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.*
import com.artesoft.brasspawn.data.*
import com.artesoft.brasspawn.engine.SearchBudget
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
    var selectedMoves by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var mine by rememberSaveable { mutableStateOf(false) }
    var kept by rememberSaveable { mutableStateOf(false) }
    val shelf = if (mine) 2 else if (kept) 1 else 0
    var category by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    val listState = key(query, shelf, category, sort) { rememberLazyListState() }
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
            subtitle = listOfNotNull(savedGameDate(saved), saved.opponentElo?.toString()).joinToString(" · "),
            onStep = { ply, total -> store.update { it.mark(saved.id, ply, total) } })
        return
    }
    val game = store.library.classics.firstOrNull { it.id == selected && (selectedMoves == null || it.moves == selectedMoves) }
    if (game != null) {
        BackHandler { selected = null }
        ReplayScreen(game.players, game.moves, navigator, { selected = null },
            initialPly = store.progress.watchMark(game.id)?.takeUnless { it.isFinished }?.ply ?: 0,
            subtitle = game.occasion,
            onStep = { ply, total -> store.update { it.mark(game.id, ply, total) } }) {
            ChipButton(t("watch.saved", "Saved"), primary = store.progress.isFavourite(game.id)) {
                store.update { it.toggleFavourite(game.id) }
            }
        }
    } else {
        Screen(null, navigator::back, maxWidth = readingWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mine) Body(t("history.yours", "Your games"), Modifier.weight(1f))
                else TextInput(query, { query = it }, t("watch.search", "Player, event or year"), Modifier.weight(1f), search = true)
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
            if (shelf != 2) Row(Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Label(t("watch.sortBy", "Order"), size = 9, color = Theatre.ivoryFaint)
                listOf(t("watch.byLength", "Shortest"), t("watch.byYear", "Newest"), t("watch.byRecent", "Last opened")).forEachIndexed { index, title ->
                    val chosen = sort == index
                    Box(Modifier.heightIn(min = 44.dp).selectable(chosen, role = Role.RadioButton) { sort = index }, contentAlignment = Alignment.Center) {
                        val pill = if (chosen) Modifier.background(Theatre.brassGlow, CircleShape)
                            .border(.6.dp, Theatre.brassDeep.copy(alpha = .8f), CircleShape) else Modifier
                        Body(title, pill.padding(horizontal = 9.dp, vertical = 4.dp),
                            style = LocalFaces.current.body(10, if (chosen) Theatre.brass else Theatre.ivoryDim,
                                if (chosen) FontWeight.SemiBold else FontWeight.Normal))
                    }
                }
            }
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
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (shelf == 2) {
                    val own = history
                    if (own.isEmpty()) item { Body(t("history.none", "Games you play are kept here.")) }
                    items(own, key = { it.id }) { g ->
                        Row(Modifier.fillMaxWidth().shelfCard().clickable(role = Role.Button) {
                            selected = g.id
                            selectedArchive = if (g.source == "online") g.encode() else null
                            archiveAccount = model.account
                        }.padding(13.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Body(g.players, style = LocalFaces.current.body(15, weight = FontWeight.Medium), maxLines = 1)
                                Body(savedGameDate(g) + " · " + t("watch.moveCount", "%lld moves", g.moveCount), size = 12, color = Theatre.ivoryDim, maxLines = 1)
                            }
                            val tint = when (g.result) { "win" -> Theatre.brass; "loss" -> Theatre.bad; else -> Theatre.ivoryDim }
                            Body(savedResult(g), style = LocalFaces.current.body(12, tint, FontWeight.Medium))
                        }
                    }
                    if (historyFailed || model.state is OnlineModel.State.Offline) item {
                        ChipButton(t("common.tryAgain", "Try again")) { retry++ }
                    } else nextOffset?.let { next -> item { ChipButton(t("settings.more", "More")) { offset = next } } }
                } else if (games.isEmpty()) item {
                    if (store.library.classics.isEmpty()) com.artesoft.brasspawn.ui.training.LibraryNotice(store.isLibraryLoaded, t("watch.games", "games"))
                    else Body(t("watch.nothingFound", "No game matches that."))
                } else items(games, key = { it.id + "|" + it.moves }) { g ->
                    WatchGameRow(g, store.progress.isFavourite(g.id), store.progress.watchMark(g.id),
                        onOpen = { selected = g.id; selectedMoves = g.moves },
                        onFavourite = { store.update { it.toggleFavourite(g.id) } })
                }
            }
        }
    }
}

@Composable
private fun WatchGameRow(game: ClassicGame, favourite: Boolean, mark: WatchMark?, onOpen: () -> Unit, onFavourite: () -> Unit) {
    Column(Modifier.fillMaxWidth().shelfCard().clickable(role = Role.Button, onClick = onOpen)
        .padding(horizontal = 13.dp, vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Body(game.players, style = LocalFaces.current.body(17, weight = FontWeight.SemiBold), maxLines = 1)
                Body(game.occasion, style = LocalFaces.current.body(9, Theatre.ivoryFaint).copy(letterSpacing = 1.3.sp), maxLines = 1)
            }
            Body(t("watch.moveCount", "%lld moves", game.moveCount),
                style = LocalFaces.current.body(9, Theatre.ivoryDim).copy(letterSpacing = 1.2.sp))
            val save = t("watch.keep", "Save this game")
            Box(Modifier.size(44.dp).toggleable(value = favourite, role = Role.Checkbox, onValueChange = { onFavourite() })
                .semantics { contentDescription = save }, contentAlignment = Alignment.Center) {
                BrassIcon(if (favourite) "star.fill" else "star", 14.dp)
            }
        }
        if (mark != null && mark.ply > 0) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(2.5.dp).background(Theatre.rule, CircleShape)) {
                Spacer(Modifier.fillMaxWidth(mark.fraction.toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Theatre.brass, CircleShape))
            }
            Label(if (mark.isFinished) t("watch.watched", "Watched") else t("watch.partway", "%lld%%", (mark.fraction * 100).toInt()),
                Modifier.padding(top = 3.dp), size = 8, color = if (mark.isFinished) Theatre.brassDeep else Theatre.brass)
        }
    }
}

@Composable
private fun savedGameDate(game: SavedGame): String {
    val locale = java.util.Locale.forLanguageTag(Strings.language)
    return remember(game.playedAt, locale) {
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT, locale)
            .format(java.util.Date((game.playedAt * 1000).toLong()))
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
    var white by rememberSaveable { mutableIntStateOf(1600) }
    var black by rememberSaveable { mutableIntStateOf(1600) }
    var recent by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun next() {
        val game = games.filter { it.id !in recent }.randomOrNull() ?: games.randomOrNull() ?: return
        attempt++
        id = game.id
        recent = ArrayList((recent + game.id).takeLast(40))
    }
    LaunchedEffect(games) { if (id == null && games.isNotEmpty()) next() }
    val game = games.firstOrNull { it.id == id }
    if (game == null) {
        Screen(t("progress.guessTheElo", "Guess the Elo"), navigator::back) {
            com.artesoft.brasspawn.ui.training.LibraryNotice(store.isLibraryLoaded, t("progress.games", "Games"))
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        var submitted by rememberSaveable(attempt) { mutableStateOf(false) }
        var denied by rememberSaveable(attempt) { mutableStateOf(false) }
        com.artesoft.brasspawn.ui.training.TrainingAllowance(TrainingActivity.GUESS_THE_ELO, submitted, navigator, denied)
        fun lockIn() {
            if (submitted) return
            if (!store.beginAttempt(TrainingActivity.GUESS_THE_ELO)) {
                denied = true
                return
            }
            submitted = true
            store.update { old ->
                old.copy(eloGuesses = old.eloGuesses + EloGuessRecord(gameID = game.id,
                    whiteGuess = white, blackGuess = black, whiteActual = game.white, blackActual = game.black))
            }
        }
        ReplayScreen(t("progress.guessTheElo", "Guess the Elo"), game.moves, navigator, navigator::back, guessMode = true, round = attempt, pause = submitted || denied, allowContinue = false, lockIn = ::lockIn, guessRatings = if (submitted) game.white to game.black else null) {
            Label(t("guess.yourGuessLichessRating", "Your guess, Lichess rating"))
            GuessSlider(t("color.white", "White"), white) { white = it }
            GuessSlider(t("color.black", "Black"), black) { black = it }
        }
        if (submitted) {
            val result = EloPairGuess(white, black, game.white, game.black)
            val tint = when (result.verdict) {
                EloGuess.Verdict.SPOT, EloGuess.Verdict.CLOSE -> Theatre.good
                EloGuess.Verdict.FAIR -> Theatre.warn
                EloGuess.Verdict.OFF -> Theatre.bad
            }
            com.artesoft.brasspawn.ui.training.TrainingModal(tint) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Body(result.verdict.title, size = 25)
                        Body(result.summary, size = 14, color = Theatre.ivoryDim)
                    }
                    Body("+${result.points}", color = tint)
                }
                Panel(Modifier.fillMaxWidth()) {
                    listOf(Triple(t("guess.white", "White"), white, game.white),
                        Triple(t("guess.black", "Black"), black, game.black)).forEach { (side, guess, actual) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Body(side, Modifier.weight(1f))
                            Column {
                                Label(t("guess.youSaid", "You said"))
                                Body(guess.toString(), size = 20)
                            }
                            Column {
                                Label(t("guess.actual", "Actual"))
                                Body(actual.toString(), size = 20)
                            }
                        }
                    }
                }
                val stats = store.progress.eloGuessStats
                if (stats.judged > 1) Body(t("guess.judgedSummary", "%lld games judged · average miss %lld points", stats.judged, stats.averageError), size = 13)
                ChipButton(t("guess.newGame", "New game"), Modifier.fillMaxWidth(), primary = true, icon = "arrow.clockwise", onClick = ::next)
            }
        }
    }
}

@Composable
private fun GuessSlider(label: String, value: Int, change: (Int) -> Unit) {
    Body("$label · $value")
    BrassSlider(value.toFloat(), { change((it / EloGuess.step).roundToInt() * EloGuess.step) },
        steps = (EloGuess.range.last - EloGuess.range.first) / EloGuess.step - 1,
        valueRange = EloGuess.range.first.toFloat()..EloGuess.range.last.toFloat())
}

@Composable
fun ReplayScreen(title: String, moves: String, navigator: Navigator, back: () -> Unit,
                 initialPly: Int = 0, continueLocked: Boolean = false, onStep: (Int, Int) -> Unit = { _, _ -> },
                 orientation: PieceColor = PieceColor.WHITE, guessMode: Boolean = false, pause: Boolean = false,
                 allowContinue: Boolean = true, round: Int = 0, lockIn: (() -> Unit)? = null, guessRatings: Pair<Int, Int>? = null, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit = {}) {
    val replay = key(moves) {
        produceState<BoardLine?>(null) {
            value = withContext(Dispatchers.Default) { GameImport.read(moves)?.let { BoardLine(it.start, it.moves) } }
        }.value
    }
    val lastPly = replay?.lastPly ?: 0
    var ply by rememberSaveable(moves, round) { mutableIntStateOf(initialPly) }
    var playing by rememberSaveable(moves, round) { mutableStateOf(!guessMode) }
    val rates = if (guessMode) listOf(.5, 1.0, 2.0) else listOf(.5, 1.0, 1.5, 2.0, 3.0)
    var rateIndex by rememberSaveable { mutableIntStateOf(1) }
    LaunchedEffect(pause) { if (pause) playing = false }
    val index = ply.coerceIn(0, lastPly)
    fun step(i: Int) { if (replay != null && i in 0..lastPly) { ply = i; onStep(i, lastPly) } }
    LaunchedEffect(playing, index, replay, rateIndex) {
        if (replay == null) return@LaunchedEffect
        if (playing && index < lastPly) {
            val intervalMs = if (guessMode) 900 else 720
            delay((intervalMs / rates[rateIndex]).toLong())
            step(index + 1)
        } else playing = false
    }
    val position = replay?.positions?.getOrNull(index) ?: Position.start
    Screen(title, back, subtitle = subtitle) {
        BoardScreenLayout(board = {
            val last = replay?.moves?.getOrNull(index - 1)
            Column {
                if (guessMode) PlayerBar(t("guess.black", "Black"), guessRatings?.second, PieceColor.BLACK, position = position, mysteryRating = guessRatings == null)
                ChessBoard(position, Modifier.fillMaxWidth(), orientation = orientation, lastMove = last?.let { it.from to it.to })
                if (guessMode) PlayerBar(t("guess.white", "White"), guessRatings?.first, PieceColor.WHITE, position = position, mysteryRating = guessRatings == null)
            }
        }, panel = {
            Panel(Modifier.fillMaxWidth()) {
                content()
                if (allowContinue) ChipButton(t("watch.continueHere", "Play on from here"), enabled = replay != null) {
                    if (continueLocked) navigator.openPurchases(t("store.playOnLocked", "Playing on from an older story is part of Pro."))
                    else replay?.let { navigator.openBoard(it.through(index)) }
                }
            }
        }, controls = {
            Column {
                if (!guessMode && replay != null && lastPly > 0) ReplayMoveStrip(replay, index, ::step)
                if (!guessMode && lastPly > 0) BrassSlider(index.toFloat(), { playing = false; step(it.roundToInt()) }, valueRange = 0f..lastPly.toFloat())
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!guessMode) BrassArtworkButton("backward.end.fill", t("board.startOver", "Start over"), index > 0, directional = true) { step(0) }
                    BrassArtworkButton("backward.fill", t("guess.back", "Back"), index > 0, directional = true) { if (guessMode) playing = false; step(index - 1) }
                    BrassArtworkButton(if (playing) "pause.fill" else "play.fill", if (playing) t("guess.pause", "Pause") else t("guess.play", "Play"),
                        lastPly > 0 && (playing || index < lastPly)) {
                        playing = !playing
                    }
                    BrassArtworkButton("forward.fill", t("guess.forward", "Forward"), index < lastPly, directional = true) { if (guessMode) playing = false; step(index + 1) }
                    if (!guessMode) BrassArtworkButton("forward.end.fill", t("guess.forward", "Forward") + " · " + lastPly, index < lastPly, directional = true) { step(lastPly) }
                    ChipButton("${rates[rateIndex].toString().removeSuffix(".0")}×") { rateIndex = (rateIndex + 1) % rates.size }
                    if (lockIn != null) ChipButton(t("guess.lockIn", "Lock in"), primary = true, icon = "checkmark.circle", enabled = !pause, onClick = lockIn)
                }
            }
        })
    }
}

@Composable
private fun ReplayMoveStrip(line: BoardLine, ply: Int, seek: (Int) -> Unit) {
    val scroll = rememberLazyListState()
    LaunchedEffect(line, ply) {
        val index = (ply - 1).coerceAtLeast(0)
        val view = scroll.layoutInfo
        val width = view.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
        scroll.animateScrollToItem(index, -((view.viewportSize.width - width) / 2).coerceAtLeast(0))
    }
    LazyRow(Modifier.fillMaxWidth(), state = scroll, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(line.lastPly) { index ->
            val selected = index + 1 == ply
            val shape = BrassPlateShape(6.dp)
            val highlight = if (selected) Modifier.background(Theatre.brassGlow, shape).border(.65.dp, Theatre.brassDeep, shape) else Modifier
            Box(Modifier.heightIn(min = 44.dp).selectable(selected, role = Role.Button) { seek(index + 1) }, contentAlignment = Alignment.Center) {
                Body(remember(line, index) { line.moveLabel(index) }, highlight.padding(horizontal = 7.dp, vertical = 5.dp),
                    style = LocalFaces.current.body(11, if (selected) Theatre.brassHot else Theatre.ivoryDim,
                        if (selected) FontWeight.SemiBold else FontWeight.Normal))
            }
        }
    }
}

private val boardLineSaver = Saver<BoardLine, ArrayList<String>>(save = { it.save() }, restore = { BoardLine.restore(it) })

@Composable
fun AnalysisBoard(navigator: Navigator) {
    val context = LocalContext.current
    val settings = Settings.shared(context)
    var history by rememberSaveable(stateSaver = boardLineSaver) { mutableStateOf(navigator.boardLine) }
    var ply by rememberSaveable { mutableIntStateOf(history.lastPly) }
    var flipped by rememberSaveable { mutableStateOf(navigator.boardFlipped) }
    var paste by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var whiteSeat by rememberSaveable { mutableIntStateOf(0) }
    var blackSeat by rememberSaveable { mutableIntStateOf(0) }
    val seats = listOf(t("board.seatYou", "You")) + EngineChoice.entries.map { it.displayName }
    val orientation = if (flipped) PieceColor.BLACK else PieceColor.WHITE
    var importing by rememberSaveable { mutableStateOf(false) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val position = history.positions[ply]
    val lastMove = history.moves.getOrNull(ply - 1)?.let { it.from to it.to }
    val sounds = remember(context) { SoundBoard.shared(context) }
    fun push(move: Move) {
        val captured = position.pieceAt(move.to) != null || move.isCapture
        history = history.play(ply, move)
        ply++
        sounds.play(move, captured, history.positions[ply])
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) {
        PositionEditor(position.fen, initiallyFlipped = flipped, cancel = { editing = false }) { next ->
            history = BoardLine(next); ply = 0
            note = ""; editing = false
        }
        return
    }
    var gameId by rememberSaveable(history.positions.first().fen) { mutableStateOf(java.util.UUID.randomUUID().toString()) }
    var savedLine by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(history, ply) {
        val completed = history
        if (!position.isGameOver || ply != completed.lastPly || completed.moves.isEmpty() || position.fen == savedLine) return@LaunchedEffect
        val sans = withContext(Dispatchers.Default) {
            completed.moves.mapIndexed { index, move -> completed.positions[index].san(move) }.joinToString(" ")
        }
        val yours = if (whiteSeat == 0) PieceColor.WHITE else if (blackSeat == 0) PieceColor.BLACK else null
        val winner = if (position.isCheckmate) position.sideToMove.opponent else null
        val result = when { winner == null -> "draw"; yours != null -> if (yours == winner) "win" else "loss"
            winner == PieceColor.WHITE -> "1-0"; else -> "0-1" }
        TrainingStore.shared(context).saveGame(SavedGame(id = gameId, startFEN = completed.positions.first().fen, notation = sans,
            result = result, white = if (whiteSeat > 0) seats[whiteSeat] else "", black = if (blackSeat > 0) seats[blackSeat] else "",
            yourColor = yours?.name?.lowercase(), source = "board"))
        savedLine = position.fen
    }
    val seat = if (position.sideToMove == PieceColor.WHITE) whiteSeat else blackSeat
    val engineTurn = seat > 0 && ply == history.lastPly && !position.isGameOver
    LaunchedEffect(position, seat, engineTurn, importing) {
        if (engineTurn && !importing) {
            try {
                val engine = StockfishEngine.shared(context, reckless = EngineChoice.entries[seat - 1] == EngineChoice.RECKLESS)
                engine.chooseMove(position.fen, elo = null, budget = SearchBudget.fullStrength)?.let(Move::fromUci)?.let(position::legalMove)?.let(::push)
            } catch (e: com.artesoft.brasspawn.engine.EngineException) {
                note = e.localizedMessage.orEmpty()
                if (position.sideToMove == PieceColor.WHITE) whiteSeat = 0 else blackSeat = 0
            }
        }
    }
    val notation by produceState<List<String>>(emptyList(), history) {
        val current = history
        value = withContext(Dispatchers.Default) { current.moves.indices.map(current::moveLabel) }
    }
    Screen(t("play.board", "Board"), navigator::back) {
        BoardScreenLayout(board = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                PlayerBar(seats[if (flipped) whiteSeat else blackSeat], null, orientation.opponent, position = position)
                ChessBoard(position, Modifier.fillMaxWidth(), orientation = orientation, lastMove = lastMove,
                    showCoordinates = settings.coordinates, darkSet = settings.darkSet,
                    legalMoves = if (seat > 0 || position.isGameOver) emptyList() else position.legalMoves(), onMove = ::push)
                PlayerBar(seats[if (flipped) blackSeat else whiteSeat], null, orientation, position = position)
            }
        }, panel = {
            Panel(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Body(when {
                        position.isCheckmate -> t("board.checkmate", "Checkmate — %@ wins.", com.artesoft.brasspawn.match.L.color(position.sideToMove.opponent))
                        position.isGameOver -> t("board.draw", "Drawn.")
                        engineTurn -> t("board.thinking", "Thinking…")
                        ply < history.lastPly -> t("board.reviewing", "Looking back — play a move to branch from here.")
                        else -> t("board.toMove", "%@ to move.", com.artesoft.brasspawn.match.L.color(position.sideToMove))
                    }, size = 22)
                    if (note.isNotEmpty()) Body(note, size = 13, color = Theatre.ivoryDim)
                    Label(t("color.white", "White"))
                    Segmented(seats, whiteSeat) { whiteSeat = it }
                    Label(t("color.black", "Black"))
                    Segmented(seats, blackSeat) { blackSeat = it }
                    if (notation.isEmpty()) Body(t("board.empty", "Paste a game or a position to start from, or just play moves."), size = 13)
                    else notation.chunked(2).forEachIndexed { index, pair ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            pair.forEachIndexed { offset, san ->
                                val target = index * 2 + offset + 1
                                Body(san, Modifier.weight(1f).clickable { ply = target }.padding(6.dp),
                                    color = if (ply == target) Theatre.brassHot else Theatre.ivory)
                            }
                        }
                    }
                }
            }
        }, controls = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BrassArtworkButton("backward.end.fill", t("board.startOver", "Start over"), ply > 0, directional = true) { ply = 0 }
                    BrassArtworkButton("chevron.left", t("guess.back", "Back"), ply > 0) { ply-- }
                    BrassArtworkButton("chevron.right", t("guess.forward", "Forward"), ply < history.lastPly) { ply++ }
                    BrassArtworkButton("forward.end.fill", t("guess.forward", "Forward") + " · " + history.lastPly, ply < history.lastPly, directional = true) { ply = history.lastPly }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChipButton(t("board.import", "Paste a game"), Modifier.weight(1f), primary = true) { paste = ""; invalid = false; importing = true }
                    ChipButton(t("board.setUp", "Set up"), Modifier.weight(1f), primary = true) { editing = true }
                    ScanButton(navigator, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton(t("board.flip", "Flip")) { flipped = !flipped }
                    ChipButton(t("board.startOver", "Start over")) {
                        history = BoardLine(); ply = 0; note = ""
                        gameId = java.util.UUID.randomUUID().toString(); savedLine = ""
                    }
                }
            }
        })
    }
    if (importing) BrassDialog(onDismissRequest = { importing = false }) {
        ModalPanel(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Body(t("board.importTitle", "Paste a game or a position"), size = 22)
                Body(t("board.importHint", "A FEN, a PGN, or just the moves — 1.e4 e5 or e2e4 e7e5. Comments, move numbers and variations are ignored."), size = 13)
                TextInput(paste, { paste = it; invalid = false }, "FEN / PGN / UCI", Modifier.fillMaxWidth(), multiline = true)
                if (invalid) Body(t("board.unreadable", "That did not read as a game or a position."), color = Theatre.bad)
                ChipButton(t("board.fromClipboard", "From clipboard")) {
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.let { paste = it.toString(); invalid = false }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton(t("common.cancel", "Cancel"), Modifier.weight(1f)) { importing = false }
                    ChipButton(t("board.readIt", "Read it"), Modifier.weight(1f), primary = true, enabled = paste.isNotBlank()) {
                        val game = GameImport.read(paste)
                        if (game == null) invalid = true else {
                            gameId = java.util.UUID.randomUUID().toString(); savedLine = ""
                            history = BoardLine(game.start, game.moves)
                            ply = history.lastPly
                            note = game.stoppedAt?.let { t("board.stoppedAt", "Read %lld moves, then stopped at “%@”.", it.afterMoves, it.token) }
                                ?: if (game.moves.isEmpty()) t("board.positionOnly", "Position read.") else t("board.movesRead", "Read %lld moves.", game.moves.size)
                            importing = false
                        }
                    }
                }
            }
        }
    }
}
