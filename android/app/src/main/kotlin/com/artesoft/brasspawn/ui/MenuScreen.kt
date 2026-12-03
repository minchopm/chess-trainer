package com.artesoft.brasspawn.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.artesoft.brasspawn.data.t

@Composable
fun MenuScreen(navigator: Navigator) {
    val context = LocalContext.current
    val headline = remember {
        context.getSharedPreferences("feed", android.content.Context.MODE_PRIVATE).getString(context.resources.configuration.locales[0].toLanguageTag(), null)
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Theatre.ink)) {
        val wide = maxWidth > maxHeight * 1.15f
        val face = LocalFaces.current
        val width = if (wide) minOf(400.dp, maxWidth * .34f) else minOf(460.dp, maxWidth - 44.dp)
        val carving = com.artesoft.brasspawn.data.TrainingStore.shared(context).progress.appearance.carving
        var caption by remember(carving) { mutableStateOf<MenuGameCaption?>(null) }
        val column = if (wide) width else 0.dp
        val apron = if (wide) 0.dp else 215.dp
        val sceneWidth = maxWidth + column
        val sceneHeight = maxHeight + apron
        Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
            MenuBoardScene(carving, Modifier.absoluteOffset(x = column / 2, y = -apron / 2).requiredSize(sceneWidth, sceneHeight)) { caption = it }
        }
        if (navigator.current != Destination.MENU) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Theatre.ink.copy(alpha = .22f), Theatre.ink.copy(alpha = .85f))))
                .windowInsetsPadding(WindowInsets.safeDrawing)) { PlayChoices(navigator) }
            return@BoxWithConstraints
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Column(Modifier.align(if (wide) Alignment.CenterStart else Alignment.Center)
                .padding(start = if (wide) 26.dp else 0.dp).width(width).fillMaxHeight()
                .padding(top = if (wide) 64.dp else 68.dp, bottom = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (wide) Spacer(Modifier.weight(1f))
                BasicText(t("menu.title", "Brass Pawn"), style = face.display(44, FontWeight.SemiBold).copy(fontFamily = face.serif))
                Spacer(Modifier.height(6.dp))
                BasicText(t("menu.slug", "Play · Train · Watch").uppercase(),
                    style = face.label(10, Theatre.brass).copy(fontFamily = face.mono, letterSpacing = 3.4.sp))
                if (wide) Spacer(Modifier.height(18.dp)) else Spacer(Modifier.weight(1f))
                caption?.let { game ->
                    BasicText(game.players, style = face.display(17).copy(fontFamily = face.serif, color = Theatre.ivoryDim,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center))
                    Spacer(Modifier.height(3.dp))
                    BasicText(game.occasion, style = face.figures(9, Theatre.ivoryFaint).copy(fontFamily = face.mono, letterSpacing = 1.6.sp))
                    Spacer(Modifier.height(14.dp))
                }
                val todayShape = BrassPlateShape(9.dp)
                Row(Modifier.fillMaxWidth().height(54.dp).clip(todayShape)
                    .background(Brush.verticalGradient(listOf(Theatre.ink4, Theatre.ink2)))
                    .border(1.dp, Theatre.brassDeep, todayShape).clickable(role = Role.Button) { navigator.open(Destination.TODAY) }
                    .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BrassIcon("doc.text", 21.dp)
                    Column(Modifier.weight(1f)) {
                        Label(t("today.title", "Today"), color = Theatre.brassHot, size = 9)
                        Body(headline ?: t("menu.todayLine", "Stories from the day's top games"), size = 13, maxLines = 1)
                    }
                    ForwardChevron()
                }
                Spacer(Modifier.height(8.dp))
                val plate = BrassPlateShape(12.dp)
                Box(Modifier.fillMaxWidth().height(76.dp).clickable(role = Role.Button) { navigator.open(Destination.PLAY_MENU) }) {
                    Box(Modifier.fillMaxSize().padding(vertical = 7.dp).clip(plate)
                        .background(Brush.linearGradient(listOf(Theatre.ink3, Theatre.ink2))).border(.8.dp, Theatre.brassDeep, plate))
                    Box(Modifier.align(Alignment.CenterStart).padding(start = 20.dp).size(70.dp)
                        .background(Brush.radialGradient(listOf(Theatre.brassDeep, Theatre.ink2)), CircleShape)
                        .border(1.5.dp, Theatre.brassHot, CircleShape).padding(5.dp).border(3.dp, Theatre.brassDeep, CircleShape),
                        contentAlignment = Alignment.Center) {
                        rememberArt("pieces/white-knight.png")?.let { Image(it, null, Modifier.offset(y = (-3.75).dp).size(48.dp)) }
                    }
                    BasicText(t("progress.play", "Play").uppercase(), Modifier.align(Alignment.Center),
                        style = face.label(29, Theatre.ivory).copy(letterSpacing = 4.sp))
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    MenuTile(!wide, t("progress.watch", "Watch"), "play.rectangle", Modifier.weight(1f)) { navigator.open(Destination.WATCH) }
                    MenuTile(!wide, t("progress.guessTheElo", "Guess the Elo"), "questionmark.circle", Modifier.weight(1f)) { navigator.open(Destination.GUESS) }
                    MenuTile(!wide, t("progress.tactics", "Tactics"), "target", Modifier.weight(1f)) { navigator.open(Destination.TACTICS) }
                }
                Row {
                    MenuTile(!wide, t("progress.positional", "Positional"), "square.grid.3x3.middle.filled", Modifier.weight(1f)) { navigator.open(Destination.POSITIONAL) }
                    MenuTile(!wide, t("progress.endgames", "Endgames"), "flag.checkered", Modifier.weight(1f)) { navigator.open(Destination.ENDGAMES) }
                    MenuTile(!wide, t("progress.progress", "Progress"), "chart.line.uptrend.xyaxis", Modifier.weight(1f)) { navigator.open(Destination.PROGRESS) }
                }
                if (wide) Spacer(Modifier.weight(1f))
            }
            val shape = BrassPlateShape(11.dp)
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 5.dp)
                    .clip(shape).background(Theatre.ink3).border(.8.dp, Theatre.brassDeep.copy(alpha = .75f), shape)
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MenuAction(t("online.rankList", "Rank list"), "trophy.fill") { navigator.open(Destination.RANKS) }
                MenuDivider()
                MenuAction(t("store.title", "Brass Pawn Pro"), "creditcard") { navigator.open(Destination.PURCHASES) }
            }
            Row(
                Modifier.align(Alignment.TopEnd).padding(end = 16.dp, top = 5.dp)
                    .clip(shape).background(Theatre.ink3).border(.8.dp, Theatre.brassDeep.copy(alpha = .75f), shape)
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MenuAction(t("board.scanPhoto", "Scan board"), "camera.viewfinder") {
                    navigator.requestBoardScan(context)
                }
                MenuDivider()
                MenuAction(t("online.friends", "Friends"), "person.2.fill") { navigator.open(Destination.FRIENDS) }
                MenuDivider()
                MenuAction(t("settings.settings", "Settings"), "gearshape") { navigator.open(Destination.SETTINGS) }
            }
        }
    }
}

@Composable
private fun MenuDivider() {
    Box(Modifier.width(1.dp).height(27.dp).background(Theatre.brassDeep.copy(alpha = .65f)))
}

@Composable
private fun MenuAction(label: String, symbol: String, action: () -> Unit) {
    Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = action)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        BrassIcon(symbol, 23.dp)
    }
}

@Composable
private fun MenuTile(compact: Boolean, title: String, icon: String, modifier: Modifier, action: () -> Unit) {
    val shape = BrassPlateShape(9.dp)
    Column(modifier.height(if (compact) 64.dp else 72.dp).clip(shape)
        .background(Brush.verticalGradient(listOf(Theatre.ink4, Theatre.ink2)))
        .border(.8.dp, Theatre.brassDeep.copy(alpha = .65f), shape)
        .clickable(role = Role.Button, onClick = action),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BrassIcon(icon, 25.dp)
        Spacer(Modifier.height(6.dp))
        Label(title, size = 7)
    }
}

@Composable
private fun ForwardChevron() {
    BrassIcon("chevron.right", 16.dp)
}

@Composable
internal fun PlayChoices(navigator: Navigator) {
    val local = navigator.current == Destination.LOCAL_MENU
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp && maxWidth > maxHeight
        Column(Modifier.fillMaxSize()) {
            Screen(title = if (local) t("play.local", "Local game") else t("progress.play", "Play"), onBack = navigator::back,
                trailing = if (local) null else ({ HeaderButton("person.2.fill", 23.dp, t("online.friends", "Friends")) { navigator.open(Destination.FRIENDS) } })) {}
            Column(Modifier.weight(1f).widthIn(max = if (wide) 490.dp else 500.dp).fillMaxWidth()
                .align(if (wide) Alignment.Start else Alignment.CenterHorizontally).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, if (wide) Alignment.CenterVertically else Alignment.Bottom)) {
                if (local) {
                    ModeRow(t("play.vsAI", "VS AI"), "cpu") { navigator.open(Destination.PLAY) }
                    ModeRow(t("play.board", "Board"), "square.grid.3x3") { navigator.openBoard() }
                } else {
                    ModeRow(t("play.local", "Local game"), "chess") { navigator.open(Destination.LOCAL_MENU) }
                    ModeRow(t("play.multiplayer", "Multiplayer"), "globe") { navigator.open(Destination.ONLINE) }
                    ModeRow(t("play.privateGame", "Private game"), "lock") { navigator.open(Destination.PRIVATE) }
                }
            }
        }
    }
}

@Composable
private fun ModeRow(title: String, icon: String, onClick: () -> Unit) {
    val shape = BrassPlateShape(14.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Brush.horizontalGradient(listOf(Theatre.ink4, Theatre.ink2)))
        .border(1.dp, Theatre.brassDeep, shape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).background(Theatre.brassGlow, CircleShape).border(1.dp, Theatre.brassDeep, CircleShape),
            contentAlignment = Alignment.Center) { BrassIcon(icon, 38.dp) }
        Body(title, Modifier.weight(1f), style = LocalFaces.current.body(23, weight = FontWeight.SemiBold))
        ForwardChevron()
    }
}

@Composable
internal fun SocialDestination(navigator: Navigator) {
    val context = LocalContext.current
    val model = com.artesoft.brasspawn.online.OnlineModel.shared(context)
    val kind = if (navigator.current == Destination.FRIENDS) PeopleKind.FRIENDS else PeopleKind.RANKS
    val profile = com.artesoft.brasspawn.online.PlayGamesAccount
    if (com.artesoft.brasspawn.online.ReviewSession.access == null && profile.player == null && (profile.connected(context) || model.alias.isBlank())) {
        Screen(title = if (kind == PeopleKind.FRIENDS) t("online.friends", "Friends") else t("online.rankList", "Rank list"), onBack = navigator::back) { PlayGamesSignIn() }
        return
    }
    DisposableEffect(model) { model.appear(); onDispose { model.disappear() } }
    LaunchedEffect(model.game, model.state) {
        if (model.game != null || model.state is com.artesoft.brasspawn.online.OnlineModel.State.Inviting) navigator.open(Destination.PRIVATE)
    }
    if (model.isSignedIn) PeopleScreen(model, kind, com.artesoft.brasspawn.match.TimeControl.FIVE, navigator::back)
    else Screen(title = t("online.players", "Players"), onBack = navigator::back) {
        if (model.state is com.artesoft.brasspawn.online.OnlineModel.State.Offline)
            ChipButton(t("common.tryAgain", "Try again")) { model.connect() }
        else Body(t("online.connecting", "Connecting…"))
    }
}
