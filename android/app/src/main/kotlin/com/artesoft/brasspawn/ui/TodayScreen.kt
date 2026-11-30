package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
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

private data class Story(val id: String, val date: String, val title: String, val body: String, val moves: String, val players: String, val event: String, val premium: JSONObject?) {
    val recent get() = runCatching { LocalDate.now(ZoneOffset.UTC) < LocalDate.parse(date).plusDays(2) }.getOrDefault(true)
}

private fun stories(raw: String): List<Story> {
    val list = JSONObject(raw).getJSONArray("stories")
    return List(list.length()) { i ->
        val s = list.getJSONObject(i)
        Story(s.getString("id"), s.optString("date"), s.getString("headline"), s.optString("body"), s.optString("moves"), listOf("white", "black").mapNotNull { s.optJSONObject(it)?.optString("short") }.joinToString(" — "), s.optJSONObject("event")?.optString("short").orEmpty(), s.optJSONObject("premium"))
    }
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
    var failed by remember { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = context.resources.configuration.locales[0]
    val scope = rememberCoroutineScope()
    var days by remember { mutableStateOf(emptyList<String>()) }
    var loadingArchive by remember { mutableStateOf(false) }
    val root = "https://brasspawn.com/media/feed/v1/"
    var activeFolder by remember { mutableStateOf("") }
    val folders = remember(locale) {
        listOf(locale.toLanguageTag(), locale.language, "").distinct().map { if (it.isBlank()) "" else "$it/" }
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
        val file = File(context.cacheDir, "today-" + locale.toLanguageTag() + ".json")
        val cache = withContext(Dispatchers.IO) { runCatching { JSONObject(file.readText()) }.getOrNull() }
        if (cache != null) runCatching { show(cache.getString("raw"), cache.getString("folder")) }
        if (entries.isNotEmpty() && reload == 0 && System.currentTimeMillis() - file.lastModified() < 600_000) return@LaunchedEffect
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
    }
    val billing = Billing.shared(context)
    val story = entries.firstOrNull { it.id == selected }
    if (story != null) {
        BackHandler { selected = null }
        ReplayScreen(story.title, story.moves, navigator, { selected = null }, continueLocked = !story.recent && !billing.hasAccess) {
            Body(story.date)
            Body(story.body)
            story.premium?.let { article ->
                article.optString("subtitle").takeIf { it.isNotBlank() }?.let { Body(it, size = 18) }
                val sections = article.optJSONArray("sections")
                val count = sections?.length() ?: 0
                val visible = if (story.recent || billing.hasAccess) count else minOf(1, count)
                for (i in 0 until visible) {
                    val section = sections!!.getJSONObject(i)
                    Panel(Modifier.fillMaxWidth()) {
                        Body(section.optString("heading"), size = 18)
                        com.artesoft.brasspawn.chess.Position.fromFen(section.optString("fen"))?.let {
                            ChessBoard(it, Modifier.fillMaxWidth())
                        }
                        Body(section.optString("body"))
                        val tips = section.optJSONArray("takeaways")
                        for (j in 0 until (tips?.length() ?: 0)) Body("• " + tips!!.getString(j))
                        section.optString("engineLine").takeIf { it.isNotBlank() && it != "null" }?.let { Body(it) }
                    }
                }
                if (visible < count) ChipButton(t("store.premiumArchiveLocked", "Full Premium Article archive is part of Brass Pawn Pro.")) {
                    navigator.open(Destination.PURCHASES)
                }
            }
        }
    } else Screen(t("today.title", "Today"), navigator::back, maxWidth = readingWidth) {
        if (failed || entries.isEmpty()) {
            if (failed) ChipButton(t("store.tryAgain", "Try again")) { reload++ }
            else Body(t("today.loading", "Loading stories…"))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val shown = entries.mapTo(HashSet()) { it.date }
            val next = days.firstOrNull { it !in shown && it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) }
            items(entries, key = { it.id }) { s ->
                Panel(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { selected = s.id }) {
                    Label(s.event + " · " + s.date, color = Theatre.brass)
                    Body(s.title, size = 17)
                    Body(s.players, size = 12, color = Theatre.ivoryDim)
                    if (s.premium != null) Label(t("today.premiumBadge", "Premium"), color = Theatre.brassHot)
                }
            }
            if (next != null) item {
                ChipButton(t("today.earlier", "Earlier games") + " · " + next, enabled = !loadingArchive) {
                    loadingArchive = true
                    scope.launch {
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
                            failed = false
                        } catch (_: java.io.IOException) { failed = true }
                        catch (_: org.json.JSONException) { failed = true }
                        finally { loadingArchive = false }
                    }
                }
            }
        }
    }
}
