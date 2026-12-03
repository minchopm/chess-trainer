package com.artesoft.brasspawn.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.artesoft.brasspawn.chess.PieceColor
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.match.ChessClock
import com.artesoft.brasspawn.match.L
import com.artesoft.brasspawn.match.MatchResult
import com.artesoft.brasspawn.match.MatchSession
import com.artesoft.brasspawn.match.PremoveQueue
import com.artesoft.brasspawn.match.TimeControl
import com.artesoft.brasspawn.online.FriendInvite
import com.artesoft.brasspawn.online.OnlineModel
import com.artesoft.brasspawn.online.OnlineModel.State

/**
 * Playing a person, on the clock.
 *
 * The one mode with no engine in it. Nothing here suggests a move, grades one,
 * or puts a number on a square: an opponent is on the other end, and help that
 * only one side gets is not a game.
 */
@Composable
fun OnlineScreen(navigator: Navigator, privateGame: Boolean = false) {
    val context = LocalContext.current
    val model = OnlineModel.shared(context)
    val clockPrefs = remember(context) { context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var clock by rememberSaveable {
        mutableStateOf(TimeControl.fromMinutes(clockPrefs.getInt("onlineClockMinutes", TimeControl.FIVE.minutes)) ?: TimeControl.FIVE)
    }
    LaunchedEffect(clock) {
        clockPrefs.edit().putInt("onlineClockMinutes", clock.minutes).apply()
    }
    var leaving by remember { mutableStateOf(false) }

    val profile = com.artesoft.brasspawn.online.PlayGamesAccount
    val awaitingAccount = com.artesoft.brasspawn.online.ReviewSession.access == null && profile.player == null && (profile.connected(context) || model.alias.isBlank())
    DisposableEffect(model, awaitingAccount) {
        if (!awaitingAccount) model.appear()
        onDispose { model.disappear() }
    }

    val game = model.game
    if (game != null) {
        val returnToMenu = {
            if (game.session.phase == MatchSession.Phase.Playing) navigator.reset(Destination.MENU)
            else {
                model.leaveGame()
                navigator.back()
            }
        }
        BackHandler(onBack = returnToMenu)
        GameView(model, game, onBack = returnToMenu)
        return
    }

    val room = (model.state as? State.Inviting)?.invite
    var choosingFriend by rememberSaveable(room?.code) { mutableStateOf(false) }
    var confirmLeave by rememberSaveable(room?.code) { mutableStateOf(false) }
    val back = { if (choosingFriend) choosingFriend = false else if (room != null) confirmLeave = true else navigator.back() }
    if (room != null) BackHandler(onBack = back)
    if (confirmLeave && room != null) ConfirmDialog(t("online.leaveRoom", "Leave room"), room.code.uppercase(),
        t("progress.leave", "Leave"), t("common.back", "Back"),
        onConfirm = { confirmLeave = false; model.changeRoom(room, "leave") }, onDismiss = { confirmLeave = false }, destructive = true)
    Screen(title = if (choosingFriend) t("online.inviteFriends", "Invite friends") else if (room != null) t("online.privateLobby", "Private lobby") else if (privateGame) t("play.privateGame", "Private game") else t("play.multiplayer", "Multiplayer"), onBack = back, maxWidth = readingWidth) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val openProfile = { navigator.open(Destination.PROFILE) }
            if (room == null) ClockCard(model, clock, privateGame, enabled = awaitingAccount || model.state == State.Lobby || model.state is State.NeedsNickname) { clock = it }
            if (awaitingAccount) {
                if (!privateGame) ProfileCard(model, clock, openProfile)
                PlayGamesSignIn()
            } else when (val state = model.state) {
                State.Idle, State.Connecting -> {
                    if (!privateGame) ProfileCard(model, clock, openProfile, enabled = false, connecting = true)
                    else Panel(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FriendActivity()
                            Body(t("online.android.connecting", "Connecting…"), size = 13, color = Theatre.ivoryDim)
                        }
                    }
                }
                is State.Offline -> {
                    if (!privateGame) ProfileCard(model, clock, openProfile, enabled = false, offline = true, onRetry = { model.connect() })
                    else Panel(Modifier.fillMaxWidth()) {
                        Body(t("online.android.offline", "The server cannot be reached. Check the connection and try again."), size = 13, color = Theatre.ivoryDim)
                        Spacer(Modifier.height(8.dp))
                        ChipButton(t("online.android.retry", "Try again"), bodySize = true) { model.connect() }
                    }
                }
                is State.NeedsNickname -> NicknameCard(model, state.rejected)
                else -> Lobby(model, clock, privateGame, openProfile, choosingFriend) { choosingFriend = it }
            }
        }
    }

    model.notice?.let { code ->
        val message = when (code) {
            "no-invite", "unknown", "invite-unknown" -> t("online.android.codeUnknown", "Nobody is waiting on that code. Ask for a new one.")
            "own-code" -> t("online.ownCode", "That is your own invitation code. Share it with somebody else.")
            "opponent-busy", "busy", "in-match" -> t("online.android.busy", "Finish the game under way first.")
            "alias-rejected" -> t("online.android.nicknameRejected", "That nickname cannot be used. Try another.")
            else -> t("online.android.offline", "The server cannot be reached. Check the connection and try again.")
        }
        ConfirmDialog(
            title = t("online.playOnline", "Play online"), message = message,
            confirm = t("common.ok", "OK"), dismiss = t("common.cancel", "Cancel"),
            onConfirm = { model.notice = null }, onDismiss = { model.notice = null },
        )
    }
}

@Composable
private fun NicknameCard(model: OnlineModel, rejected: Boolean) {
    var name by rememberSaveable { mutableStateOf(model.alias) }
    Panel(Modifier.fillMaxWidth()) {
        BasicText(t("online.android.nicknameTitle", "Choose a nickname"), style = LocalFaces.current.display(24))
        Spacer(Modifier.height(6.dp))
        Body(t("online.android.nicknameHint", "3 to 20 characters. It is what other players see on the lists and over the board."), size = 13, color = Theatre.ivoryDim)
        Spacer(Modifier.height(12.dp))
        TextInput(name, { name = it.take(20) }, t("online.android.nicknameField", "Nickname"), Modifier.fillMaxWidth()) {
            if (name.trim().length >= 3) model.chooseNickname(name)
        }
        if (rejected) {
            Spacer(Modifier.height(8.dp))
            Body(t("online.android.nicknameRejected", "That nickname cannot be used. Try another."), size = 13, color = Theatre.bad)
        }
        Spacer(Modifier.height(12.dp))
        ChipButton(t("online.android.continue", "Continue"), primary = true, enabled = name.trim().length >= 3) {
            model.chooseNickname(name)
        }
    }
}

@Composable
private fun ClockCard(model: OnlineModel, clock: TimeControl, privateGame: Boolean, enabled: Boolean, onClock: (TimeControl) -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Label(t("online.clock", "Clock"))
        Spacer(Modifier.height(8.dp))
        Segmented(TimeControl.entries.map { it.minutes.toString() }, TimeControl.entries.indexOf(clock), Modifier.fillMaxWidth()) {
            if (enabled) onClock(TimeControl.entries[it])
        }
        if (privateGame) return@Panel
        Spacer(Modifier.height(8.dp))
        Body(
            t("online.clockExplanation", "%@ each — %@. You are only paired with players who chose the same clock.", clock.label, clock.displayName.lowercase()),
            size = 13, color = Theatre.ivoryDim,
        )
        LookingNow(model, clock)
    }
}

@Composable
internal fun LookingNow(model: OnlineModel, clock: TimeControl) {
    val looking = model.onlineNow.count { (id, status) -> id != model.account && status.first == "looking" && status.second == clock.minutes }
    if (looking > 0) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).background(Theatre.good, CircleShape))
            Body(t("online.lookingNow", "Looking for a %1\$@ game right now: %2\$lld", clock.label, looking), size = 13, color = Theatre.ivoryDim)
        }
    }
}


@Composable
private fun ProfileCard(
    model: OnlineModel,
    clock: TimeControl,
    open: () -> Unit,
    enabled: Boolean = true,
    connecting: Boolean = false,
    offline: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = t("settings.title", "Profile"), onClick = open).padding(vertical = 4.dp)) {
                Body(model.alias.ifBlank { com.artesoft.brasspawn.online.PlayGamesAccount.name.ifBlank { t("settings.title", "Profile") } },
                    style = LocalFaces.current.body(15, weight = FontWeight.SemiBold), maxLines = 1)
                BasicText(model.record(clock).rating.toString(), style = LocalFaces.current.figures(22, Theatre.ivory))
            }
            Column(horizontalAlignment = Alignment.End) {
                Label(t("online.record", "Record"))
                Body(model.totals.joinToString("–"), size = 15, color = Theatre.ivoryDim)
            }
        }
        if (connecting) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FriendActivity()
                Body(t("online.android.connecting", "Connecting…"), size = 13, color = Theatre.ivoryDim)
            }
        } else if (offline) {
            Spacer(Modifier.height(8.dp))
            Body(t("online.android.offline", "The server cannot be reached. Check the connection and try again."), size = 13, color = Theatre.ivoryDim)
            if (onRetry != null) {
                Spacer(Modifier.height(8.dp))
                ChipButton(t("online.android.retry", "Try again"), bodySize = true, onClick = onRetry)
            }
        }
    }
}

@Composable
private fun ColumnScope.Lobby(model: OnlineModel, clock: TimeControl, privateGame: Boolean, onProfile: () -> Unit, choosingFriend: Boolean, chooseFriend: (Boolean) -> Unit) {
    val state = model.state
    val pending = PendingInvitation.code
    LaunchedEffect(pending, state == State.Lobby) {
        if (pending != null && state == State.Lobby) {
            PendingInvitation.code = null
            model.join(pending)
        }
    }
    when {
        state is State.Inviting -> RoomView(model, state.invite, choosingFriend, chooseFriend)
        privateGame -> {
            Panel(Modifier.fillMaxWidth()) {
                ChipButton(t("online.createRoom", "Create room"), Modifier.fillMaxWidth(), primary = false, enabled = state == State.Lobby) { model.invite(clock) }
            }
            Panel(Modifier.fillMaxWidth()) {
                var code by rememberSaveable { mutableStateOf("") }
                Label(t("online.joinWithCode", "Have a code?"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(code, { code = it.uppercase().filter { c -> c in 'A'..'Z' || c in '0'..'9' }.take(6) }, t("online.inviteCode", "Invitation code"), Modifier.weight(1f), capitalize = true) {
                        if (code.length == 6 && state == State.Lobby) model.join(code)
                    }
                    ChipButton(t("online.join", "Join"), primary = true, bodySize = true, enabled = state == State.Lobby && code.length == 6) { model.join(code) }
                }
            }
        }
        else -> {
            ProfileCard(model, clock, onProfile, enabled = state == State.Lobby)
            when (state) {
                is State.Searching -> ChipButton(t("online.searchingTapToCancel", "Searching — tap to cancel"), Modifier.fillMaxWidth(), destructive = true, busy = true) { model.cancelSearch() }
                is State.Offering -> ChipButton(t("online.waitingForTapToCancel", "Waiting for %@ — tap to cancel", state.friend.alias), Modifier.fillMaxWidth(), destructive = true, busy = true) { model.withdrawOffer() }
                else -> ChipButton(t("online.findOpponent", "Find opponent"), Modifier.fillMaxWidth(), primary = true, enabled = state == State.Lobby) { model.search(clock) }
            }
        }
    }
}

@Composable
private fun RoomView(model: OnlineModel, room: com.artesoft.brasspawn.online.InviteCode, choosingFriend: Boolean, chooseFriend: (Boolean) -> Unit) {
    val context = LocalContext.current
    val host = room.host == model.account
    var copied by rememberSaveable(room.code) { mutableStateOf(false) }
    LaunchedEffect(room) {
        while (true) {
            kotlinx.coroutines.delay(1500)
            model.updateRoom(room, "status")
        }
    }
    if (choosingFriend && room.guest == null) {
        var attempt by remember(model, room.code) { mutableIntStateOf(0) }
        val loaded by produceState<Boolean?>(null, model, room.code, attempt) {
            value = null
            value = model.reloadFriends()
        }
        Panel(Modifier.fillMaxWidth()) {
            Label(t("online.yourFriends", "Your friends"))
            when (loaded) {
                null -> FriendActivity()
                false -> ChipButton(t("common.tryAgain", "Try again")) { attempt++ }
                true -> if (model.friends.friends.isEmpty()) Body(t("online.noFriendsYet", "No friends yet."))
            }
            if (loaded != true) return@Panel
            model.friends.friends.sortedBy { it.alias.lowercase() }.forEachIndexed { index, friend ->
                if (index > 0) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(Theatre.rule))
                val status = model.onlineNow[friend.id]
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BoxAvatar(friend.alias)
                    Column(Modifier.weight(1f)) {
                        Body(friend.alias, style = LocalFaces.current.body(15, Theatre.ivory, FontWeight.SemiBold), maxLines = 1)
                        val presence = when (status?.first) {
                            "online" -> t("online.presence.online", "Online now")
                            "looking" -> t("online.presence.looking", "Looking for a %@ game", TimeControl.fromMinutes(status.second ?: 5)?.label.orEmpty())
                            "playing" -> t("online.presence.playing", "In a game")
                            else -> t("online.friendOffline", "Offline")
                        }
                        Body(presence, size = 12, color = if (status != null) Theatre.good else Theatre.ivoryFaint)
                    }
                    ChipButton(t("online.invite", "Invite"), primary = true, bodySize = true, enabled = status?.first == "online") {
                        model.roomFriend(room, friend)
                        chooseFriend(false)
                    }
                }
            }
        }
        return
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(t("online.inviteCode", "Invitation code"), modifier = Modifier.weight(1f))
            Body(TimeControl.fromMinutes(room.minutes)?.label.orEmpty(), size = 14, color = Theatre.ivoryDim)
        }
        val displayCode = room.code.uppercase()
        BasicText(
            displayCode,
            Modifier.padding(vertical = 4.dp),
            style = LocalFaces.current.figures(30, Theatre.brassHot).copy(letterSpacing = 5.sp),
        )
        Spacer(Modifier.height(4.dp))
        ChipButton(if (copied) t("online.copied", "Copied") else t("online.copy", "Copy"), Modifier.fillMaxWidth(),
            bodySize = true, icon = if (copied) "checkmark" else "doc.on.doc") {
            context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Brass Pawn", displayCode))
            copied = true
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(t("online.players", "Players"), modifier = Modifier.weight(1f))
            Body(if (room.guest == null) "1 / 2" else "2 / 2", style = LocalFaces.current.figures(15, Theatre.ivory))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrassIcon("crown.fill", 18.dp)
            Spacer(Modifier.width(8.dp))
            Body(room.hostAlias ?: model.alias, style = LocalFaces.current.body(17, Theatre.ivory, FontWeight.SemiBold))
        }
        room.guestAlias?.let { alias ->
            val row: @Composable RowScope.() -> Unit = {
                Body(alias, Modifier.weight(1f))
                Body(if (room.ready) t("online.roomReady", "Ready") else t("online.roomNotReady", "Not ready"), color = Theatre.ivoryDim)
            }
            if (host) PlayerActionMenuRow(alias, t("online.kickGuest", "Remove from room"),
                { model.changeRoom(room, "kick") }, row)
            else Row(content = row)
        }
        model.roomOffer?.let { friend ->
            PlayerActionMenuRow(friend.alias, t("online.withdrawInvitation", "Withdraw invitation"), { model.roomFriend(room, null) }) {
                Body(t("online.inviting", "Inviting %@…", friend.alias), Modifier.weight(1f))
            }
        }
    }
    if (host && room.guest == null) {
        ChipButton(t("online.inviteFriends", "Invite friends"), Modifier.fillMaxWidth(), primary = true, bodySize = true, enabled = model.roomOffer == null, icon = "person.badge.plus") { chooseFriend(true) }
    }
    ChipButton(if (host) t("play.startGame", "Start game") else if (room.ready) t("online.roomNotReady", "Not ready") else t("online.roomReady", "Ready"),
        Modifier.fillMaxWidth(), primary = true, bodySize = true, enabled = !host || room.ready && room.guest != null) { model.changeRoom(room, if (host) "start" else "ready") }

}

@Composable
internal fun OnlineInvitationPresenter(navigator: Navigator) {
    val context = LocalContext.current
    val model = OnlineModel.shared(context)
    val profile = com.artesoft.brasspawn.online.PlayGamesAccount
    LaunchedEffect(model, profile.player) {
        if (model.state == State.Idle && (profile.player != null || model.alias.isNotEmpty() && !profile.connected(context))) model.connect()
    }
    val onGameScreen = navigator.current == Destination.ONLINE || navigator.current == Destination.PRIVATE
    LaunchedEffect(model.state is State.Inviting) {
        if (!onGameScreen && model.state is State.Inviting) navigator.open(Destination.PRIVATE)
    }
    val activeGame = model.game
    if (!onGameScreen && activeGame != null) {
        @Suppress("UNUSED_VARIABLE") val rev = activeGame.revision
        if (activeGame.session.phase == MatchSession.Phase.Playing) {
            val opponent = activeGame.session.opponent?.name ?: activeGame.info.opponent.alias
            val clock = activeGame.session.timeControl
            BrassDialog(onDismissRequest = {}) {
                ModalPanel(Modifier.widthIn(max = 400.dp).fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrassIcon("play.fill", 29.dp)
                        Label(t("online.gameInProgress", "Game in progress"))
                        Body(opponent, size = 24)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            BrassIcon("clock", 14.dp)
                            Body(clock.label, size = 15, color = Theatre.ivoryDim)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChipButton(t("online.resign", "Resign"), Modifier.weight(1f), destructive = true, bodySize = true) {
                            activeGame.session.resign()
                            model.leaveGame()
                        }
                        ChipButton(t("online.resume", "Resume"), Modifier.weight(1f), primary = true, bodySize = true) {
                            navigator.open(if (activeGame.info.open) Destination.ONLINE else Destination.PRIVATE)
                        }
                    }
                }
            }
            return
        }
    }
    val invite = model.friends.invites.firstOrNull() ?: return
    if (model.game != null || navigator.current in setOf(Destination.PLAY, Destination.RUSH, Destination.TACTICS,
            Destination.ENDGAMES, Destination.POSITIONAL)) return
    val clock = TimeControl.fromMinutes(invite.minutes) ?: TimeControl.FIVE
    var decline by rememberSaveable(invite.id) { mutableStateOf(false) }
    if (decline) {
        ConfirmDialog(t("online.declineInvitation", "Decline invitation?"), invite.alias, t("online.decline", "Decline"),
            t("common.back", "Back"), onConfirm = { decline = false; model.answer(invite, false) }, onDismiss = { decline = false }, destructive = true)
    } else BrassDialog(onDismissRequest = {}) {
        ModalPanel(Modifier.widthIn(max = 400.dp).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BrassIcon("envelope", 29.dp)
                Label(t("online.gameInvitation", "Game invitation"))
                Body(invite.alias, size = 24)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    BrassIcon("clock", 14.dp)
                    Body(clock.label, size = 15, color = Theatre.ivoryDim)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipButton(t("online.decline", "Decline"), Modifier.weight(1f), destructive = true, bodySize = true) { decline = true }
                ChipButton(t("online.accept", "Accept"), Modifier.weight(1f), primary = true, bodySize = true) { model.answer(invite, true) }
            }
        }
    }
}

/** An invitation code that arrived in a link, kept until the lobby can use it. */
object PendingInvitation {
    var code by mutableStateOf<String?>(null)
}

// MARK: - The game

@Composable
private fun GameView(model: OnlineModel, game: OnlineModel.Game, onBack: () -> Unit) {
    // Read so that every change to the session redraws this.
    @Suppress("UNUSED_VARIABLE") val revision = game.revision
    val session = game.session
    val opponentName = session.opponent?.name ?: game.info.opponent.alias
    val phase = session.phase
    val playing = phase == MatchSession.Phase.Playing
    var resigning by remember { mutableStateOf(false) }
    var premoves by remember(session, session.gameNumber) { mutableStateOf(PremoveQueue()) }

    val sounds = com.artesoft.brasspawn.data.SoundBoard.shared(LocalContext.current)
    var previousMoves by remember(session, session.gameNumber) { mutableStateOf(session.moves.size) }
    LaunchedEffect(session.gameNumber, session.moves.size) {
        if (session.moves.size > previousMoves) sounds.sampleMove()
        previousMoves = session.moves.size
    }
    LaunchedEffect(playing, session.isMyTurn, session.moves.size, premoves) {
        if (!playing) {
            if (!premoves.isEmpty || premoves.wasDropped) premoves = PremoveQueue()
        } else if (session.isMyTurn && !premoves.isEmpty) {
            val next = premoves.next(session.position)
            premoves = next.queue
            next.move?.let { session.play(it.from, it.to, it.promotion) }
        }
    }
    if (phase is MatchSession.Phase.Finished) {
        Box(Modifier.fillMaxSize().background(Theatre.ink).padding(20.dp), contentAlignment = Alignment.Center) {
            Panel(Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
                BrassIcon(if (phase.result.outcome == MatchResult.Outcome.WIN) "trophy.fill" else "flag.checkered", 42.dp)
                Spacer(Modifier.height(10.dp))
                FinishedCard(model, game, phase.result, opponentName)
                Spacer(Modifier.height(16.dp))
                if (!session.opponentLeft && !game.closed && !session.rematchOffered && !session.rematchDeclined) {
                    ChipButton(t("online.playAgain", "Play again"), Modifier.fillMaxWidth(), primary = true,
                        enabled = !session.rematchOfferSent, icon = "arrow.clockwise") { session.offerRematch() }
                }
                ChipButton(t("online.backToTheLobby", "Back to the lobby"), Modifier.fillMaxWidth()) { model.leaveGame() }
            }
        }
        return
    }

    Screen(
        title = null,
        onBack = onBack,
        header = if (phase != MatchSession.Phase.Waiting) ({ ClockStrip(session, Modifier.weight(1f)) }) else null,
    ) {
        if (phase == MatchSession.Phase.Waiting) {
            val status = if (session.opponentLeft) t("online.opponentLeft", "%@ has left.", opponentName)
                         else t("online.joining", "Joining %@…", opponentName)
            Body(status, color = Theatre.ivoryDim)
            return@Screen
        }
        BoardScreenLayout(
            board = {
                Column {
                    PlayerBar(
                        name = opponentName, rating = session.opponent?.rating ?: game.info.opponent.record.rating,
                        color = session.myColor.opponent, position = session.position,
                    )
                    Spacer(Modifier.height(5.dp))
                    val boardMoves = when {
                        !playing -> emptyList()
                        session.isMyTurn -> session.position.legalMoves()
                        else -> premoves.planned(session.position, session.myColor).legalMoves()
                    }
                    ChessBoard(
                        position = session.position,
                        orientation = session.myColor,
                        legalMoves = boardMoves,
                        premoveSquares = if (playing) premoves.squares else emptyList(),
                        lastMove = session.lastMove?.let { it.from to it.to },
                        modifier = Modifier.fillMaxWidth(),
                        onMove = { move ->
                            if (playing && !session.isMyTurn) {
                                premoves.queue(move.from, move.to, move.promotion, session.position, session.myColor)?.let { premoves = it }
                            } else {
                                premoves = PremoveQueue()
                                session.play(move.from, move.to, move.promotion)
                            }
                        },
                    )
                    Spacer(Modifier.height(5.dp))
                    PlayerBar(
                        name = model.alias, rating = model.record(session.timeControl).rating,
                        color = session.myColor, position = session.position,
                    )
                }
            },
            notice = if (phase == MatchSession.Phase.Playing && session.drawOffered) ({
                    ModalPanel(Modifier.fillMaxWidth(), tint = Theatre.brass) {
                        Body(t("online.drawOffered", "Draw offered."), size = 17)
                        Body(t("online.offersADraw", "%@ offers a draw.", opponentName), size = 13, color = Theatre.ivoryDim)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChipButton(t("online.accept", "Accept"), primary = true) { session.respondToDraw(true) }
                            ChipButton(t("online.playOn", "Play on"), destructive = true) { session.respondToDraw(false) }
                        }
                    }
            }) else null,
            panel = {
                Panel(Modifier.fillMaxWidth()) {
                    when (phase) {
                        MatchSession.Phase.Waiting -> Unit
                        MatchSession.Phase.Playing -> {
                            BasicText(
                                if (session.isMyTurn) t("play.yourMove", "Your move.")
                                else t("board.toMove", "%@ to move.", L.color(session.position.sideToMove)),
                                style = LocalFaces.current.display(24),
                            )
                            Body(
                                t("online.gameSummary", "%@ · %@ · you are %@", session.timeControl.displayName, session.timeControl.label, L.color(session.myColor).lowercase()),
                                size = 13, color = Theatre.ivoryDim,
                            )
                            if (!game.opponentConnected) {
                                Spacer(Modifier.height(6.dp))
                                Body(t("online.android.opponentAway", "%@ has lost the connection — waiting for them to come back.", opponentName), size = 13, color = Theatre.warn)
                            }
                            if (session.drawOfferSent) {
                                Spacer(Modifier.height(6.dp))
                                Body(t("online.drawOfferedWaitingForAn", "Draw offered — waiting for an answer."), size = 13, color = Theatre.ivoryDim)
                            }
                            if (!premoves.isEmpty || premoves.wasDropped) {
                                Spacer(Modifier.height(6.dp))
                                val count = premoves.count
                                Body(
                                    when (count) {
                                        0 -> t("play.theQueueWasDroppedThe", "The queue was dropped — the engine's move made it impossible.")
                                        1 -> t("play.oneQueued", "1 move queued — it plays as soon as the engine has moved.")
                                        else -> t("play.movesQueued", "%lld moves queued — they play in order, and stop if one becomes impossible.", count)
                                    },
                                    size = 13,
                                    color = if (count > 0) Theatre.brass else Theatre.ivoryDim,
                                )
                            }
                        }
                        is MatchSession.Phase.Finished -> Unit
                    }
                }

                if (session.moves.isNotEmpty()) {
                    Panel(Modifier.fillMaxWidth()) {
                        Label(t("online.moves", "Moves"))
                        Spacer(Modifier.height(6.dp))
                        Body(moveText(session.moves), size = 14, style = LocalFaces.current.figures(13, Theatre.ivoryDim))
                    }
                }
            },
            controls = when (phase) {
                MatchSession.Phase.Playing -> ({
                    ActionBar {
                        ActionButton(t("online.resign", "Resign"), "flag.fill", destructive = true) { resigning = true }
                        ActionButton(t("online.offerDraw", "Offer draw"), "equal.circle", enabled = !session.drawOfferSent && !session.drawOffered) { session.offerDraw() }
                        if (!premoves.isEmpty) {
                            ActionButton(t("play.cancelPremoves", "Cancel %lld", premoves.count), "xmark.circle", destructive = true) { premoves = PremoveQueue() }
                        }
                    }
                })
                else -> null
            },
        )
    }

    if (resigning) {
        ConfirmDialog(
            title = t("online.resign", "Resign"),
            message = if (session.unratedByMatch == null) t("online.leavingAnOnlineGameLoses", "Leaving an online game loses it and costs you rating.")
            else t("online.leavingAFriendlyGame", "Leaving loses the game, but this one is not rated."),
            confirm = t("online.resign", "Resign"), dismiss = t("online.playOn", "Play on"),
            onConfirm = { resigning = false; session.resign() }, onDismiss = { resigning = false }, destructive = true,
        )
    }
}

@Composable
private fun FinishedCard(model: OnlineModel, game: OnlineModel.Game, result: MatchResult, opponentName: String) {
    val session = game.session
    BasicText(result.headline, style = LocalFaces.current.display(24))
    val scored = game.result?.takeIf { it.game == session.gameNumber }
    if (scored != null) {
        Spacer(Modifier.height(4.dp))
        if (scored.rated) {
            val before = scored.record.rating - scored.delta
            Body(
                t("online.ratingChange", "Rating %1\$@ → %2\$lld", before.toString(), scored.record.rating) +
                    "  (" + (if (scored.delta >= 0) "+" else "−") + kotlin.math.abs(scored.delta) + ")",
                color = if (scored.delta >= 0) Theatre.good else Theatre.bad,
            )
        } else {
            Body(
                when (scored.unrated) {
                    "invitation" -> t("online.unrated.invitation", "Not rated: games from an invitation are friendly.")
                    "rematch" -> t("online.unrated.rematch", "Not rated: a rematch is a friendly game.")
                    "sameOpponentToday" -> t("online.unrated.again", "Not rated: only one game a day against the same opponent counts.")
                    "aborted" -> t("online.unrated.aborted", "Not rated: the game ended before both sides had moved.")
                    else -> t("online.unrated.void", "Not rated: the two devices did not agree about the clock.")
                },
                size = 13, color = Theatre.ivoryDim,
            )
        }
    }
    val next = L.color(session.myColor.opponent).lowercase()
    when {
        session.opponentLeft || game.closed -> {
            Spacer(Modifier.height(8.dp))
            Body(t("online.opponentLeft", "%@ has left.", opponentName), size = 13, color = Theatre.ivoryDim)
        }
        session.rematchOffered -> {
            Spacer(Modifier.height(10.dp))
            Body(t("online.rematchOffered", "%1\$@ wants another game. You would play %2\$@.", opponentName, next))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChipButton(t("online.accept", "Accept"), Modifier.weight(1f), primary = true) { session.respondToRematch(true) }
                ChipButton(t("online.notNow", "Not now"), Modifier.weight(1f), destructive = true) { session.respondToRematch(false) }
            }
        }
        session.rematchOfferSent -> {
            Spacer(Modifier.height(8.dp))
            Body(t("online.rematchWaiting", "Asking %@ for another game…", opponentName), size = 13, color = Theatre.ivoryDim)
        }
        session.rematchDeclined -> {
            Spacer(Modifier.height(8.dp))
            Body(t("online.rematchDeclined", "%@ does not want another game.", opponentName), size = 13, color = Theatre.ivoryDim)
        }
        else -> {
            Spacer(Modifier.height(8.dp))
            Body(t("online.rematchDetail", "The same clock, colours swapped: you would play %@.", next), size = 13, color = Theatre.ivoryFaint)
        }
    }
}

/** Two-faced chess clock strip in the top bar, matching iOS `ClockStrip`. */
@Composable
private fun ClockStrip(session: MatchSession, modifier: Modifier = Modifier) {
    val running = session.phase == MatchSession.Phase.Playing && session.clock.isRunning
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ClockFace(
            remaining = session.clock.remaining(session.opponentClockKey),
            color = session.myColor.opponent,
            live = running && !session.isMyTurn,
        )
        Spacer(Modifier.weight(1f))
        ClockFace(
            remaining = session.clock.remaining(session.myClockKey),
            color = session.myColor,
            live = running && session.isMyTurn,
        )
    }
}

@Composable
private fun ClockFace(remaining: Double, color: PieceColor, live: Boolean) {
    val tint = when {
        remaining <= 10.0 -> Theatre.bad
        remaining <= 30.0 -> Theatre.warn
        else -> Theatre.ivory
    }
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (live) Theatre.brassGlow else Theatre.ink3)
            .border(.5.dp, if (live) Theatre.brass.copy(alpha = 0.55f) else Theatre.rule, CircleShape)
            .padding(horizontal = 11.dp, vertical = 4.dp)
            .alpha(if (live) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            Modifier.size(9.dp).clip(CircleShape)
                .background(if (color == PieceColor.WHITE) Theatre.ivory else Color(0xFF14161C))
                .border(.75.dp, if (color == PieceColor.WHITE) Theatre.rule else Theatre.ivory.copy(alpha = 0.45f), CircleShape)
        )
        BasicText(
            ChessClock.text(remaining),
            style = LocalFaces.current.figures(15, tint).copy(fontWeight = if (live) FontWeight.SemiBold else FontWeight.Normal),
        )
    }
}

/** A player's row over or under the board: colour, name, rating, and captured pieces. */
@Composable
fun PlayerBar(name: String, rating: Int?, color: PieceColor, clock: Double? = null, running: Boolean = false, position: com.artesoft.brasspawn.chess.Position? = null, mysteryRating: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(9.dp).clip(CircleShape)
                .background(if (color == PieceColor.WHITE) Color(0xFFF0F0F0) else Color(0xFF1F1F1F))
                .border(.5.dp, Theatre.light.copy(alpha = 0.35f), CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Body(name, Modifier.weight(1f, fill = false), size = 13, style = LocalFaces.current.body(13, Theatre.ivory, FontWeight.Medium), maxLines = 1)
            if (rating != null || mysteryRating) {
                Spacer(Modifier.width(6.dp))
                BasicText(rating?.toString() ?: "?", style = LocalFaces.current.figures(13, Theatre.ivoryDim).copy(fontWeight = FontWeight.SemiBold))
            }
        }
        Spacer(Modifier.width(6.dp))
        if (position != null) {
            val balance = remember(position) { com.artesoft.brasspawn.chess.MaterialBalance(position) }
            val captured = balance.capturedBy(color)
            val set = com.artesoft.brasspawn.data.Settings.shared(LocalContext.current).darkSet
            if (captured.size <= 8) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    captured.groupBy { it }.forEach { (kind, pieces) ->
                        val piece = com.artesoft.brasspawn.chess.Piece.of(color.opponent, kind)
                        val art = if (set == "glyph") remember(piece) { classicPiece(piece) } else rememberArt(pieceArt(piece, set))
                        if (art != null) Row(horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
                            repeat(pieces.size) { androidx.compose.foundation.Image(art, null, Modifier.size(17.dp)) }
                        }
                    }
                }
            }
            if (balance.lead(of = color) > 0) {
                Spacer(Modifier.width(6.dp))
                BasicText("+${balance.lead(color)}", style = LocalFaces.current.figures(11, Theatre.ivoryDim).copy(fontWeight = FontWeight.Bold))
            }
        }
        if (clock != null) {
            Spacer(Modifier.width(8.dp))
            ClockFace(remaining = clock, color = color, live = running)
        }
    }
}

/** "1. e4 e5 2. Nf3 …" from a list of SAN moves, wrapped in an LTR isolate so RTL locales do not reorder "1.". */
fun moveText(moves: List<String>): String = "\u2066" + buildString {
    moves.forEachIndexed { index, san ->
        if (index % 2 == 0) append(index / 2 + 1).append(". ")
        append(san).append(' ')
    }
}.trimEnd() + "\u2069"
