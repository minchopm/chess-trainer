package com.artesoft.brasspawn.ui

import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import com.artesoft.brasspawn.chess.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private class Story(val data: JSONObject) {
    val id = data.getString("id")
    val date = data.getString("date")
    val moves = data.optString("moves")
    val premium = data.optJSONObject("premium")
    val inReadersLanguage: Boolean get() = java.util.Locale.forLanguageTag(Strings.language).language == "en" ||
        data.optionalText("lang")?.let { it != "en" } == true
    val result = data.optString("result")
    val resultText = when (result) {
        "1-0" -> "1–0"
        "0-1" -> "0–1"
        else -> "½–½"
    }
    val orientation = if (result == "0-1") PieceColor.BLACK else PieceColor.WHITE
    val white = data.getJSONObject("white").getString("short")
    val black = data.getJSONObject("black").getString("short")
    val title: String get() = when (result) {
        "1-0" -> t("today.beat", "%1\$@ beat %2\$@", white, black)
        "0-1" -> t("today.beat", "%1\$@ beat %2\$@", black, white)
        else -> t("today.drew", "%1\$@ and %2\$@ drew", white, black)
    }
    val key = data.optJSONObject("key")
    val localeDay: String get() = runCatching {
        val locale = java.util.Locale.forLanguageTag(Strings.language)
        LocalDate.parse(date).format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(locale))
    }.getOrDefault(date)
    fun keyLabel(move: String): String = ((focus + 1) / 2).toString() + (if (focus % 2 == 1) "." else "...") + move
    val focus = key?.optInt("ply") ?: moves.split(' ').count { it.isNotBlank() }
    val event: String get() = data.getJSONObject("event").let { event ->
        listOfNotNull(event.optString("short"), event.optionalText("section"),
            event.optInt("round").takeIf { it > 0 }?.let { t("today.round", "Round %lld", it) }).joinToString(" · ")
    }
    val recent get() = runCatching { LocalDate.now(ZoneOffset.UTC) < LocalDate.parse(date).plusDays(2) }.getOrDefault(true)
}

private fun JSONObject.optionalText(field: String) = if (isNull(field)) null else optString(field).takeIf { it.isNotBlank() }

private fun stories(raw: String): List<Story> {
    val list = JSONObject(raw).getJSONArray("stories")
    return List(list.length()) { Story(list.getJSONObject(it)) }
}

private fun lastMove(obj: JSONObject): Pair<Square, Square>? {
    val last = obj.optJSONObject("last") ?: return null
    val from = Square.parse(last.optString("from")) ?: return null
    val to = Square.parse(last.optString("to")) ?: return null
    return from to to
}

private fun fetchFeed(url: String): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally { connection.disconnect() }
}

@Composable
fun TodayScreen(navigator: Navigator) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(emptyList<Story>()) }
    var reload by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(navigator.storyID) }
    var initialPly by rememberSaveable { mutableStateOf(navigator.storyPly) }
    val locale = java.util.Locale.forLanguageTag(Strings.language.replace('_', '-'))
    var days by remember { mutableStateOf(emptyList<String>()) }
    var archiveRetry by remember { mutableIntStateOf(0) }
    val root = "https://brasspawn.com/media/feed/v1/"
    var activeFolder by remember { mutableStateOf("") }
    val folders = remember(locale) {
        val tag = locale.toLanguageTag()
        val candidates = when {
            locale.language == "en" -> emptyList()
            tag == "pt-PT" -> listOf(tag, "pt-BR")
            locale.language == "pt" -> listOf("pt-BR")
            tag in listOf("es-MX", "es-419", "es-US") -> listOf("es-MX", "es")
            locale.language == "zh" -> listOf(if (locale.script == "Hant" || locale.country in setOf("MO", "HK", "TW")) "zh-Hant" else "zh-Hans")
            locale.language in setOf("nb", "nn") -> listOf("no")
            else -> listOf(locale.language)
        }
        (candidates + "").distinct().map { if (it.isBlank()) "" else "$it/" }
    }
    fun show(raw: String, folder: String) {
        entries = stories(raw)
        entries.firstOrNull()?.let { context.getSharedPreferences("feed", android.content.Context.MODE_PRIVATE)
            .edit().putString(locale.toLanguageTag(), it.title).apply() }
        val index = JSONObject(raw).optJSONArray("days")
        days = (0 until (index?.length() ?: 0)).map { index!!.getJSONObject(it).getString("date") }
        activeFolder = folder
    }
    LaunchedEffect(locale, reload) {
        failed = false
        loading = true
        val file = File(context.cacheDir, "today-" + locale.toLanguageTag() + ".json")
        val cache = withContext(Dispatchers.IO) { runCatching { JSONObject(file.readText()) }.getOrNull() }
        if (cache != null) runCatching { show(cache.getString("raw"), cache.getString("folder")) }
        if (entries.isNotEmpty() && reload == 0 && System.currentTimeMillis() - file.lastModified() < 600_000) { loading = false; return@LaunchedEffect }
        val fresh = withContext(Dispatchers.IO) {
            folders.firstNotNullOfOrNull { folder ->
                runCatching {
                    val json = fetchFeed(root + folder + "latest.json")
                    stories(json)
                    runCatching { file.writeText(JSONObject().put("raw", json).put("folder", folder).toString()) }
                    json to folder
                }.getOrNull()
            }
        }
        if (fresh == null) failed = true else show(fresh.first, fresh.second)
        loading = false
    }
    val billing = Billing.shared(context)
    var linked by remember { mutableStateOf<Story?>(null) }
    var linkFailed by remember { mutableStateOf(false) }
    LaunchedEffect(selected, locale, reload) {
        val id = selected ?: return@LaunchedEffect
        if (entries.any { it.id == id } || linked?.id == id) return@LaunchedEffect
        linkFailed = false
        linked = withContext(Dispatchers.IO) {
            folders.firstNotNullOfOrNull { folder ->
                runCatching { Story(JSONObject(fetchFeed(root + folder + "stories/" + id + ".json"))) }.getOrNull()?.takeIf { it.id == id }
            }
        }
        linkFailed = linked == null
    }
    val story = entries.firstOrNull { it.id == selected } ?: linked?.takeIf { it.id == selected }
    if (story != null) {
        StoryDetail(story, navigator, !story.recent && !billing.hasAccess, initialPly) { selected = null; initialPly = null }
    } else Screen(t("today.title", "Today"), navigator::back, maxWidth = readingWidth, trailing = {
        BrassArtworkButton("arrow.clockwise", t("common.tryAgain", "Try again")) { reload++ }
    }) {
        BrassPullToRefresh(refreshing = reload > 0 && loading, onRefresh = { reload++ }) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (failed || linkFailed || entries.isEmpty()) {
                    item {
                        Panel(Modifier.fillMaxWidth()) {
                            Body(when {
                                failed && entries.isNotEmpty() -> t("today.offline", "Couldn’t reach brasspawn.com. These are the last stories that arrived.")
                                failed || linkFailed -> t("today.unreachable", "Couldn’t reach brasspawn.com. Check the connection and try again.")
                                loading -> t("today.loading", "Loading stories…")
                                else -> t("today.empty", "No stories yet. They go up after each round of a top event.")
                            }, color = Theatre.ivoryDim)
                            if (failed || linkFailed) ChipButton(t("store.tryAgain", "Try again")) { reload++ }
                        }
                    }
                }
                val shown = entries.mapTo(HashSet()) { it.date }
                val next = days.firstOrNull { it !in shown && it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) }
                entries.groupBy { it.date }.forEach { (date, day) ->
                    item(key = "date-$date") { Label(day.first().localeDay, color = Theatre.brass) }
                    items(day, key = { it.id }) { s ->
                        Row(Modifier.fillMaxWidth().shelfCard().clickable(role = androidx.compose.ui.semantics.Role.Button) {
                            selected = s.id; initialPly = null; linkFailed = false
                        }.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val position = remember(s) { Position.fromFen(s.data.optString("fen")) }
                            if (position != null) ChessBoard(position, Modifier.width(106.dp).clip(RoundedCornerShape(5.dp)), s.orientation,
                                lastMove = lastMove(s.data), showCoordinates = false, darkSet = "glyph", flatPreview = true)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    s.premium?.let { PremiumBadge(it.optInt("readingMinutes")) }
                                    Label(s.event, size = 8, color = Theatre.ivoryFaint)
                                }
                                Body(if (s.inReadersLanguage) s.data.optionalText("headline") ?: s.title else s.title,
                                    style = LocalFaces.current.body(16, weight = FontWeight.SemiBold), maxLines = 3)
                                Body("${s.white} ${s.resultText} ${s.black}", size = 10, color = Theatre.brass, maxLines = 1)
                                s.key?.optionalText("played")?.let { Body(t("today.keyMove", "Key move: %@", s.keyLabel(it)), size = 10, color = Theatre.ivoryDim) }
                            }
                        }
                    }
                }
                if (next != null) item(key = "load-$next") {
                    var archiveFailed by remember(next) { mutableStateOf(false) }
                    if (archiveFailed) ChipButton(t("common.tryAgain", "Try again")) { archiveRetry++ }
                    else Body(t("today.loading", "Fetching today’s games…"), size = 13, color = Theatre.ivoryDim)
                    LaunchedEffect(next, archiveRetry) {
                        archiveFailed = false
                        try {
                            val old = withContext(Dispatchers.IO) {
                                val file = File(context.cacheDir, "today-" + locale.toLanguageTag() + "-" + next + ".json")
                                runCatching { stories(file.readText()) }.getOrElse {
                                    val raw = fetchFeed(root + activeFolder + "days/" + next + ".json")
                                    stories(raw).also { runCatching { file.writeText(raw) } }
                                }
                            }
                            entries = (entries + old).distinctBy { it.id }
                            days = days - next
                        } catch (_: java.io.IOException) { archiveFailed = true }
                        catch (_: org.json.JSONException) { archiveFailed = true }
                    }
                }
                if (entries.isNotEmpty()) item {
                    if (billing.hasAccess) Body(t("store.supportThanks", "Thank you for supporting Brass Pawn."), size = 13, color = Theatre.ivoryDim)
                    else {
                        Body(t("today.supportLine", "The stories in Today are free and have no ads. If you enjoy them, you can support Brass Pawn."), size = 13)
                        ChipButton(t("store.support", "Support Brass Pawn")) { navigator.open(Destination.PURCHASES) }
                    }
                    Body(t("today.privacy", "Opening Today downloads the latest games from brasspawn.com, and earlier days as you scroll back. Nothing about you is sent, and nothing is kept."), size = 12, color = Theatre.ivoryDim)
                }
            }
        }
    }
}

@Composable
private fun PremiumBadge(minutes: Int, detailed: Boolean = false) {
    val shape = BrassPlateShape(4.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Label(t("today.premiumBadge", "Premium"),
            Modifier.background(Theatre.brassGlow, shape).border(.65.dp, Theatre.brass.copy(alpha = .62f), shape)
                .padding(horizontal = 6.dp, vertical = 2.5.dp),
            size = if (detailed) 9 else 8, color = Theatre.brassHot)
        if (minutes > 0) Body(if (detailed) t("today.minRead", "%lld min read", minutes)
            else t("today.readingMinutes", "%lld min", minutes), size = if (detailed) 10 else 8, color = Theatre.ivoryDim, maxLines = 1)
    }
}

@Composable
private fun StoryDetail(story: Story, navigator: Navigator, locked: Boolean, initialPly: Int?, back: () -> Unit) {
    val context = LocalContext.current
    var replay by rememberSaveable(story.id) { mutableStateOf(initialPly) }
    val scope = rememberCoroutineScope()
    var boardBounds by remember { mutableStateOf<android.graphics.Rect?>(null) }
    var sharing by remember { mutableStateOf(false) }
    val close = { if (replay != null) replay = null else back() }
    BackHandler(onBack = close)
    replay?.let { start ->
        ReplayScreen(story.title, story.moves, navigator, close, initialPly = start,
            continueLocked = locked, orientation = story.orientation) { Body(story.event) }
        return
    }
    val line by produceState<BoardLine?>(null, story.id) {
        value = withContext(Dispatchers.Default) {
            GameImport.read(story.moves)?.let { BoardLine(it.start, it.moves) }
        }
    }
    val focus = remember(story, line) {
        Position.fromFen(story.data.optString("fen")) ?: line?.positions?.getOrNull(story.focus) ?: Position.start
    }
    Screen(t("today.title", "Today"), close) {
        BoardScreenLayout(board = {
            ChessBoard(focus, Modifier.fillMaxWidth().onGloballyPositioned {
                val rect = it.boundsInWindow()
                boardBounds = android.graphics.Rect(rect.left.roundToInt(), rect.top.roundToInt(), rect.right.roundToInt(), rect.bottom.roundToInt())
            }, story.orientation, lastMove = lastMove(story.data))
        }, panel = {
            Label(story.event + " · " + story.localeDay)
            Body(story.title, size = 21)
            story.key?.let { key ->
                val after = t("today.after", "After %@", story.keyLabel(key.optString("played")))
                fun score(score: JSONObject): String {
                    if (!score.isNull("mate")) return "#" + score.getInt("mate")
                    val value = score.optInt("cp") / 100.0
                    return (if (value > 0) "+" else "") + String.format(java.util.Locale.forLanguageTag(Strings.language), "%.2f", value)
                }
                val before = key.optJSONObject("before")
                val following = key.optJSONObject("after")
                val annotation = if (before != null && following != null) t("today.stockfish", "Stockfish %1\$@ → %2\$@", score(before), score(following)) else null
                Body(listOfNotNull(after, annotation).joinToString(" · "), size = 12)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ChipButton(t("today.replay", "Replay"), primary = true) { replay = (story.focus - 1).coerceAtLeast(0) }
                ChipButton(t("today.tryIt", "Try it yourself"), enabled = line != null || locked) {
                    if (locked) navigator.openPurchases(t("store.playOnLocked", "Playing on from an older story is part of Pro."))
                    else line?.let { navigator.openBoard(it.through(story.focus)) }
                }
                story.data.optionalText("url")?.let { url ->
                    BrassArtworkButton("square.and.arrow.up", t("today.share", "Share"), enabled = !sharing) {
                        sharing = true
                        scope.launch {
                            try {
                                val caption = story.key?.let { t("today.after", "After %@", story.keyLabel(it.optString("played"))) }.orEmpty()
                                shareStory(context, boardBounds, story.event, story.title, url, caption)
                            } finally { sharing = false }
                        }
                    }
                }
            }
            if (locked) Body(t("today.playOnPro", "Replaying is free. Playing on from a story older than a day is part of Brass Pawn Pro."), size = 12)
            if (!story.inReadersLanguage) Label(t("today.inEnglish", "Commentary in English"), size = 8, color = Theatre.ivoryFaint)
            story.premium?.let { PremiumBadge(it.optInt("readingMinutes"), detailed = true) }
            Body(story.data.optString("headline"), style = LocalFaces.current.body(20, weight = FontWeight.SemiBold))
            story.premium?.optionalText("subtitle")?.let { Body(it, size = 15, color = Theatre.brass) }
            Body(story.data.optString("body"))
            story.premium?.let { article ->
                val sections = article.optJSONArray("sections")
                val count = sections?.length() ?: 0
                val visible = if (locked) minOf(1, count) else count
                for (i in 0 until visible) {
                    val section = sections!!.getJSONObject(i)
                    Panel(Modifier.fillMaxWidth()) {
                        Body("${i + 1}. " + section.optString("heading"), size = 18)
                        val ply = section.optInt("ply", -1)
                        val diagram = Position.fromFen(section.optString("fen")) ?: line?.positions?.getOrNull(ply)
                        if (diagram != null) {
                            Column(Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                replay = if (ply >= 0) ply else story.focus
                            }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ChessBoard(diagram, Modifier.widthIn(max = 196.dp).fillMaxWidth(), story.orientation,
                                    lastMove = lastMove(section), showCoordinates = false, flatPreview = true)
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    BrassIcon("play.fill", 10.dp)
                                    Body(t("today.tapToReplay", "Tap board to replay from here"), size = 10, color = Theatre.ivoryDim)
                                }
                            }
                        }
                        listOf("evalBefore", "evalAfter").mapNotNull(section::optionalText).takeIf { it.isNotEmpty() }?.let {
                            Body("Stockfish " + it.joinToString(" → "), size = 13)
                        }
                        section.optionalText("engineLine")?.let { Body(it, size = 13) }
                        Body(section.optString("body"))
                        val tips = section.optJSONArray("takeaways")
                        for (j in 0 until (tips?.length() ?: 0)) Body("• " + tips!!.getString(j))
                    }
                }
                if (visible < count) ChipButton(t("store.premiumArchiveLocked", "Full Premium Article archive is part of Brass Pawn Pro.")) {
                    navigator.openPurchases(t("store.premiumArchiveLocked", "Full Premium Article archive is part of Brass Pawn Pro."))
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                for ((color, label) in listOf("white" to t("guess.white", "White"), "black" to t("guess.black", "Black"))) {
                    val player = story.data.getJSONObject(color)
                    val name = listOfNotNull(player.optionalText("title"), player.optionalText("name")).joinToString(" ")
                    StoryFact(label, listOfNotNull(name, player.optionalText("elo"), player.optionalText("team")).joinToString(" · "))
                }
                StoryFact(t("today.result", "Result"), story.result + " · " + t("watch.moveCount", "%lld moves", (story.moves.split(' ').size + 1) / 2))
                story.data.optJSONObject("opening")?.let { opening ->
                    opening.optionalText("name")?.let { StoryFact(t("theme.opening", "Opening"), listOfNotNull(it, opening.optionalText("eco")).joinToString(" · ")) }
                }
                story.data.optJSONObject("event")?.let { event -> StoryFact(t("today.event", "Event"), listOfNotNull(event.optionalText("name"), event.optionalText("location")).joinToString(" · ")) }
                story.key?.let { key ->
                    StoryFact(t("today.keyMoveLabel", "Key move"), story.keyLabel(key.optString("played")))
                    key.optionalText("better")?.let { StoryFact(t("today.enginesChoice", "Engine’s choice"), story.keyLabel(it)) }
                }
            }
            Body(t("today.source", "Moves from the official broadcast, relayed by Lichess. Evaluations by Stockfish. Brass Pawn is not affiliated with the event or the players."), size = 12)
        })
    }
}

@Composable
private fun StoryFact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Label(label, Modifier.width(100.dp))
        Body(value, Modifier.weight(1f), size = 13)
    }
}
