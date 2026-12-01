package com.artesoft.brasspawn.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.BuildConfig
import com.artesoft.brasspawn.chess.*
import com.artesoft.brasspawn.data.*
import com.artesoft.brasspawn.online.PlayGamesAccount
import com.artesoft.brasspawn.training.*
import java.util.Locale

/** A switch in the house style: brass when on. */
@Composable
fun Toggle(title: String, on: Boolean, note: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 44.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Body(title, size = 15)
            if (note != null) Body(note, size = 12, color = Theatre.ivoryFaint)
        }
        Spacer(Modifier.width(12.dp))
        val shape = androidx.compose.foundation.shape.CircleShape
        val colors = if (on) listOf(Theatre.brassDeep, Theatre.brass) else listOf(Theatre.ink2, Theatre.ink4)
        val offset by androidx.compose.animation.core.animateDpAsState(if (on) 25.dp else 0.dp)
        Box(Modifier.size(54.dp, 29.dp)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(colors), shape)
            .border(.8.dp, if (on) Theatre.brassHot else Theatre.brassDeep, shape).padding(2.5.dp)) {
            Box(Modifier.offset(x = offset).size(24.dp)
                .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Theatre.brassDeep, Theatre.ink2)), shape)
                .border(1.dp, if (on) Theatre.brassHot else Theatre.brassDeep, shape), contentAlignment = Alignment.Center) {
                rememberArt("pieces/white-pawn.png")?.let {
                    Image(it, null, Modifier.offset(y = (-1.5).dp).size(18.dp), alpha = if (on) 1f else .42f)
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Label(title)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun ChoiceCard(selected: Boolean, select: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = BrassPlateShape(10.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(if (selected) Theatre.brassGlow else Theatre.ink3)
        .border(1.dp, if (selected) Theatre.brass else Theatre.rule, shape)
        .selectable(selected, role = Role.RadioButton, onClick = select)
        .padding(8.dp), verticalArrangement = Arrangement.spacedBy(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

@Composable
private fun <T> Gallery(values: List<T>, pieces: Boolean = false, content: @Composable (T) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (pieces) { if (maxWidth < 550.dp) 2 else 3 } else ((maxWidth.value + 10) / 106).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            values.chunked(columns).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    group.forEach { Box(Modifier.weight(1f)) { content(it) } }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun MiniBoard(style: BoardStyle, tone: LightTone, darkSet: String, side: PieceColor) {
    Column(Modifier.clip(RoundedCornerShape(7.dp))) {
        repeat(2) { row -> Row { repeat(2) { col ->
            ThemedSquare(style, (row + col) % 2 == 0, tone, darkSet,
                if (row == 1 && col == 0) Piece.of(side, PieceKind.KNIGHT) else null, Modifier.size(34.dp))
        } } }
    }
}

@Composable
fun SettingsScreen(navigator: Navigator) {
    val context = LocalContext.current
    val settings = remember { Settings.shared(context) }
    val training = TrainingStore.shared(context)
    val appearance = training.progress.appearance
    val sound = remember { SoundBoard.shared(context) }
    var beforeMute by rememberSaveable { mutableDoubleStateOf(appearance.volume.takeIf { it > 0 } ?: 0.7) }
    var engineName by remember(settings.reckless) { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.reckless) {
        try {
            engineName = com.artesoft.brasspawn.engine.StockfishEngine.shared(context).name
        } catch (_: com.artesoft.brasspawn.engine.EngineException) {
            engineName = null
        }
    }
    var showLanguages by rememberSaveable { mutableStateOf(false) }
    fun change(edit: (Appearance) -> Appearance) { training.update { it.copy(appearance = edit(it.appearance)) } }
    fun volume(value: Double) {
        settings.chooseSounds(value > 0)
        change { it.copy(volume = value, soundsOn = value > 0) }
        if (value > 0) beforeMute = value
    }
    Screen(title = t("settings.settings", "Settings"), onBack = navigator::back, maxWidth = readingWidth) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsSection(t("settings.engine", "Engine")) {
                EngineChoice.entries.forEach { engine ->
                    val selected = (engine == EngineChoice.RECKLESS) == settings.reckless
                    ChoiceCard(selected, { settings.chooseReckless(engine == EngineChoice.RECKLESS); change { it.copy(engine = engine) } }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Body(engine.displayName, Modifier.weight(1f), color = if (selected) Theatre.brass else Theatre.ivory)
                            if (selected) BrassIcon("checkmark", 14.dp)
                        }
                        Body(engine.summary, Modifier.fillMaxWidth(), size = 13, color = Theatre.ivoryFaint)
                    }
                }
                engineName?.let { Body(t("settings.engine.running", "Playing now: %@", it), size = 11, color = Theatre.ivoryFaint) }
            }
            SettingsSection(t("settings.sounds", "Move sounds")) {
                Toggle(t("settings.soundsOn", "Play sounds"), settings.sounds && appearance.volume > 0) {
                    volume(if (it) beforeMute else 0.0)
                    if (it) sound.sampleMove()
                }
                BrassSlider(if (settings.sounds) appearance.volume.toFloat() else 0f,
                    { volume(it.toDouble()) }, onValueChangeFinished = sound::sampleMove)
            }
            SettingsSection(t("settings.dimension", "Board")) {
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    BoardDimension.entries.forEach { dimension ->
                        Box(Modifier.weight(1f)) {
                            ChoiceCard(appearance.dimension == dimension, { change { it.copy(dimension = dimension) } }) {
                                val round = dimension.isDimensional
                                BrassIcon(if (round) "cube" else "square.grid.3x3", 20.dp)
                                Body(if (round) t("settings.dimensional", "In the round") else t("settings.flat", "Flat"), size = 14)
                                Body(if (round) t("settings.dimensionalNote", "A turned set in a lit room. Drag to turn the board, tap to move.")
                                    else t("settings.flatNote", "Read from above. Arrows, hints and dragging a piece across the squares."), size = 12, color = Theatre.ivoryDim)
                            }
                        }
                    }
                }
                if (appearance.dimension.isDimensional) {
                    Label(t("settings.carving", "Set"))
                    Carving.entries.forEach { carving ->
                        val title = when (carving) {
                            Carving.BANDED -> t("settings.banded", "Brass banded")
                            Carving.PLAIN -> t("settings.plainSet", "Boxwood & ebony")
                            Carving.PARLOUR -> t("settings.parlourSet", "Boxwood & walnut")
                            Carving.BRONZE -> t("settings.bronzeSet", "Brass & bronze")
                        }
                        ChipButton(title, Modifier.fillMaxWidth(), primary = carving == appearance.carving) { change { it.copy(carving = carving) } }
                        if (carving == Carving.PARLOUR) Body(t("settings.parlourNote", "The walnut set comes with its own board: a framed maple board on a table, under a lamp."), size = 12, color = Theatre.ivoryDim)
                    }
                    ChessBoard(Position.start, Modifier.fillMaxWidth().aspectRatio(1f))
                    Body(t("settings.previewNote", "Drag to turn it."), size = 12, color = Theatre.ivoryDim)
                    Body(t("settings.dimensionalCaveat", "Arrows and move values are drawn on the flat board only."), size = 12, color = Theatre.ivoryDim)
                }
            }
            if (!appearance.dimension.isDimensional) {
                SettingsSection(t("settings.pieces", "Pieces")) {
                    Gallery(PieceSet.entries, pieces = true) { set ->
                        val stain = if (set.usesGlyphs) "glyph" else set.darkArtPrefix
                        ChoiceCard(stain == settings.darkSet, { settings.chooseDarkSet(stain); change { it.copy(pieces = set) } }) {
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))) {
                                listOf(PieceKind.KING, PieceKind.KNIGHT, PieceKind.KNIGHT, PieceKind.KING).forEachIndexed { file, kind ->
                                    ThemedSquare(appearance.board, file % 2 == 0, appearance.lightTone, stain,
                                        Piece.of(if (file < 2) PieceColor.WHITE else PieceColor.BLACK, kind), Modifier.weight(1f).aspectRatio(1f))
                                }
                            }
                            Label(set.displayName, size = 9, align = TextAlign.Center)
                        }
                    }
                }
                SettingsSection(t("settings.squares", "Squares")) {
                    Gallery(BoardStyle.entries) { board ->
                        ChoiceCard(board == appearance.board, { change { it.copy(board = board) } }) {
                            MiniBoard(board, appearance.lightTone, settings.darkSet, PieceColor.BLACK)
                            Label(board.displayName, size = 9, align = TextAlign.Center)
                        }
                    }
                }
                SettingsSection(t("settings.lightSide", "Light side")) {
                    Gallery(LightTone.entries) { tone ->
                        ChoiceCard(tone == appearance.lightTone, { change { it.copy(lightTone = tone) } }) {
                            MiniBoard(appearance.board, tone, settings.darkSet, PieceColor.WHITE)
                            Label(tone.displayName, size = 9, align = TextAlign.Center)
                        }
                    }
                }
            }
            SettingsSection(t("settings.coordinates", "Coordinates")) {
                Toggle(t("settings.showFilesAndRanks", "Show files and ranks"), settings.coordinates) { enabled ->
                    settings.chooseCoordinates(enabled); change { it.copy(showsCoordinates = enabled) }
                }
            }
            SettingsSection(t("settings.training", "Training")) {
                Toggle(t("settings.showCompletionSummary", "Congratulate a solved puzzle"), appearance.showsCompletionSummary) { enabled ->
                    change { it.copy(showsCompletionSummary = enabled) }
                }
            }
            SettingsSection(t("settings.font", "Application font")) {
                TypefaceChoice(appearance.typeface) { choice -> change { it.copy(typeface = choice) } }
            }
            SettingsSection(t("settings.language", "Language")) {
                val chosen = Strings.selection(context)
                ChipButton(if (chosen.isEmpty()) t("settings.systemLanguage", "System default") else Locale.forLanguageTag(chosen).getDisplayName(Locale.forLanguageTag(chosen)),
                    Modifier.fillMaxWidth(), icon = "chevron.down") { showLanguages = true }
            }
            key(PlayGamesAccount.player) { OnlineProfileSettings() }
            SettingsSection(t("about.about", "About")) {
                ChipButton(t("about.licencesAndContact", "Licences, credits and how to get in touch"), Modifier.fillMaxWidth(), icon = "doc.text") { navigator.open(Destination.ABOUT) }
            }
        }
    }
    if (showLanguages) LanguagePicker { showLanguages = false }
}

@Composable
private fun TypefaceChoice(current: AppTypeface, select: (AppTypeface) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = BrassPlateShape(10.dp)
    val faces = LocalFaces.current
    val label = t("settings.font", "Application font")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(if (open) Theatre.ink4 else Theatre.ink3)
            .border(if (open) 1.2.dp else .8.dp, if (open) Theatre.brassHot else Theatre.brassDeep.copy(alpha = .62f), shape)
            .clickable(role = Role.Button) { open = !open }
            .semantics { contentDescription = label; stateDescription = current.displayName }
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Body(current.displayName, Modifier.weight(1f), style = faces.body(15, weight = FontWeight.SemiBold))
            BrassIcon("chevron.down", 16.dp, Modifier.rotate(if (open) 180f else 0f))
        }
        if (open) {
            val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
            val placement = remember(gap) {
                object : PopupPositionProvider {
                    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                        val above = anchorBounds.top - gap - popupContentSize.height
                        val below = anchorBounds.bottom + gap
                        val y = if (above >= 0 || below + popupContentSize.height > windowSize.height) above else below
                        return IntOffset(anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
                    }
                }
            }
            Popup(placement, onDismissRequest = { open = false }, properties = PopupProperties(focusable = true)) {
                Column(Modifier.width(width).clip(shape).background(Theatre.ink2)
                    .border(.8.dp, Theatre.brassDeep, shape).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                    AppTypeface.entries.forEachIndexed { index, option ->
                        val chosen = option == current
                        val family = when (option) {
                            AppTypeface.SYSTEM -> FontFamily.Default
                            AppTypeface.CORMORANT_GARAMOND -> faces.serif
                            AppTypeface.JET_BRAINS_MONO -> faces.mono
                        }
                        if (index > 0) Spacer(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(.5.dp).background(Theatre.brassDeep.copy(alpha = .35f)))
                        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).selectable(chosen, role = Role.RadioButton) {
                            select(option)
                            open = false
                        }.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                            Body(option.displayName, style = faces.body(15, if (chosen) Theatre.brassHot else Theatre.ivoryDim,
                                if (chosen) FontWeight.SemiBold else FontWeight.Normal).copy(fontFamily = family))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguagePicker(close: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val selected = Strings.selection(context)
    val locale = Locale.forLanguageTag(Strings.language)
    val languages = remember(locale) {
        Strings.availableTables(context).map { tag ->
            val language = Locale.forLanguageTag(tag)
            Triple(tag, language.getDisplayName(language), language.getDisplayName(locale))
        }.sortedBy { it.second.lowercase(locale) }
    }
    val system = t("settings.systemLanguage", "System default")
    val results = (listOf(Triple("", system, system)) + languages).filter { (tag, local, translated) ->
        listOf(tag, local, translated).any { it.contains(query.trim(), ignoreCase = true) }
    }
    BrassDialog(onDismissRequest = close) {
        Panel(Modifier.fillMaxWidth().fillMaxHeight(.84f)) {
            Label(t("settings.language", "Language"))
            Spacer(Modifier.height(10.dp))
            TextInput(query, { query = it }, t("settings.searchLanguages", "Search languages"), Modifier.fillMaxWidth())
            if (query.isNotEmpty()) ChipButton(t("common.clear", "Clear")) { query = "" }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(results, key = { it.first }) { (tag, native, translated) ->
                    Row(Modifier.fillMaxWidth().selectable(tag == selected, role = Role.RadioButton) {
                        Strings.choose(context, tag); close()
                    }.heightIn(min = 44.dp).padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Body(native)
                            if (translated != native) Body(translated, size = 12, color = Theatre.ivoryDim)
                        }
                        if (tag == selected) BrassIcon("checkmark", 14.dp)
                    }
                }
                if (results.isEmpty()) item { Body(t("settings.noMatchingLanguages", "No matching languages")) }
            }
            ChipButton(t("common.cancel", "Cancel"), Modifier.fillMaxWidth(), onClick = close)
        }
    }
}

@Composable
fun AboutScreen(navigator: Navigator) {
    val context = LocalContext.current
    var document by rememberSaveable { mutableStateOf<String?>(null) }
    val documents = listOf(
        Triple("LICENSE", t("about.gnuGplV3", "GNU GPL v3"), t("about.readGPL", "Read the full licence")),
        Triple("AGPL", t("about.gnuAgplV3", "GNU AGPL v3"), t("about.readAGPL", "Read the Affero licence")),
        Triple("NOTICE", t("about.attribution", "Attribution"), t("about.components", "Third-party components")),
    )
    val shown = documents.find { it.first == document }
    val back = { if (shown != null) document = null else navigator.back() }
    androidx.activity.compose.BackHandler(enabled = shown != null) { document = null }
    fun open(url: String) { runCatching {
        val uri = Uri.parse(url)
        context.startActivity(Intent(if (uri.scheme == "mailto") Intent.ACTION_SENDTO else Intent.ACTION_VIEW, uri))
    } }
    Screen(shown?.second ?: t("about.about", "About"), back, maxWidth = readingWidth) {
        if (shown != null) {
            val legal = remember(shown.first) { context.assets.open("legal/${shown.first}.txt").bufferedReader().use { it.readText() } }
            androidx.compose.foundation.text.selection.SelectionContainer {
                Body(legal, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), style = LocalFaces.current.figures(12, Theatre.ivoryDim))
            }
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                BasicText(t("about.brassPawn", "Brass Pawn"), style = LocalFaces.current.display(30))
                Body(t("about.version", "Version %@", BuildConfig.VERSION_NAME), size = 13, color = Theatre.ivoryFaint)
                Spacer(Modifier.height(8.dp))
                Body(t("about.android.intro", "Tactics, positional judgement, endgame technique and coached play, with the engine running on the device itself."), size = 14, color = Theatre.ivoryDim)
            }
            SettingsSection(t("about.licence", "Licence")) {
                Body(t("about.thisApplicationIsFreeSoftware", "This application is free software, licensed under the GNU Affero General Public License version 3 or later."), size = 14)
                Body(t("about.itIncludesStockfishWhichIs", "It includes Stockfish, which is GPLv3, and Reckless, which is AGPLv3. Because both are linked into the app, the whole application carries AGPLv3 — and its complete source is published."), size = 13, color = Theatre.ivoryDim)
                Body(t("about.itAlsoIncludesReckless", "The two licences combine, and the Affero clause about software used over a network changes nothing here: both engines run on this device, and nobody reaches them over a network."), size = 13, color = Theatre.ivoryDim)
                documents.forEach { (file, _, label) ->
                    ChipButton(label, Modifier.fillMaxWidth(), icon = "doc.text") { document = file }
                }
                ChipButton(t("about.source", "Source code"), Modifier.fillMaxWidth(), icon = "arrow.up.right") { open("https://github.com/minchopm/chess-trainer") }
            }
            SettingsSection(t("about.credits", "Credits")) {
                listOf(
                    Triple("Stockfish", t("about.stockfishCredit", "A chess engine. Copyright © 2004–2026 the Stockfish developers. GPLv3."), "https://stockfishchess.org"),
                    Triple("Reckless", t("about.recklessCredit", "The other chess engine. Copyright © the Reckless developers. AGPLv3."), "https://github.com/codedeliveryservice/Reckless"),
                    Triple(t("about.lichessDB", "Lichess puzzle database"), t("about.puzzleCredit", "Most of the bundled puzzles, with ratings from millions of human attempts. Released under CC0."), "https://database.lichess.org"),
                    Triple("Cormorant Garamond · JetBrains Mono", t("about.fontCredit", "The typefaces. Copyright 2015 the Cormorant Project Authors and 2020 the JetBrains Mono Project Authors. SIL Open Font License 1.1."), "https://github.com/CatharsisFonts/Cormorant"),
                ).forEach { (name, note, url) ->
                    Body(name)
                    Body(note, size = 13, color = Theatre.ivoryDim)
                    ChipButton(url.removePrefix("https://"), Modifier.fillMaxWidth(), icon = "arrow.up.right") { open(url) }
                }
            }
            SettingsSection(t("about.privacy", "Privacy")) {
                Body(t("photo.privacy", "When you request an AI scan, your selected board photo is sent for recognition."), size = 13, color = Theatre.ivoryDim)
                Body(t("online.servicePlayersNote", "Nicknames and ratings are kept by Brass Pawn's own game service, the same for iPhone, iPad, Mac and Android. Online now means the app is on their screen."), size = 13, color = Theatre.ivoryDim)
                ChipButton("privacy@brasspawn.com", Modifier.fillMaxWidth()) { open("mailto:privacy@brasspawn.com") }
                ChipButton("brasspawn.com/privacy", Modifier.fillMaxWidth()) { open("https://brasspawn.com/privacy") }
            }
            SettingsSection(t("about.contact", "Contact")) {
                Body(t("about.somethingWrongOrMissing", "Something wrong, or missing? There is somebody at the other end of this."), size = 13, color = Theatre.ivoryDim)
                ChipButton("support@brasspawn.com", Modifier.fillMaxWidth()) { open("mailto:support@brasspawn.com") }
            }
        }
    }
}
