package com.artesoft.brasspawn.ui

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.match.TimeControl
import com.artesoft.brasspawn.online.Leaderboard
import com.artesoft.brasspawn.online.OnlineModel
import com.artesoft.brasspawn.online.Player
import kotlinx.coroutines.delay

enum class PeopleKind { RANKS, PLAYERS, FRIENDS }

/** The rank list on a clock, this player's friends, and everybody who can be found by nickname. */
@Composable
fun PeopleScreen(model: OnlineModel, initial: PeopleKind, initialClock: TimeControl, onBack: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(initial) }
    var clock by rememberSaveable { mutableStateOf(initialClock) }
    val titles = listOf(t("online.rankList", "Rank list"), t("online.players", "Players"), t("online.friends", "Friends"))

    var requests by rememberSaveable { mutableStateOf(false) }
    val back = { if (requests) requests = false else onBack() }
    BackHandler(enabled = requests) { requests = false }
    LaunchedEffect(model, model.isSignedIn) { if (model.isSignedIn) model.refreshFriends() }
    Screen(title = if (requests) t("online.friendRequests", "Requests") else titles[kind.ordinal], onBack = back, maxWidth = readingWidth) {
        if (!requests) Segmented(titles, kind.ordinal, Modifier.fillMaxWidth()) { kind = PeopleKind.entries[it] }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (kind) {
                PeopleKind.RANKS -> Ranks(model, clock) { clock = it }
                PeopleKind.FRIENDS -> FriendsList(model, requests) { requests = true }
                PeopleKind.PLAYERS -> Players(model, clock)
            }
        }
    }
}

@Composable
private fun Ranks(model: OnlineModel, clock: TimeControl, onClock: (TimeControl) -> Unit) {
    var board by remember { mutableStateOf<Leaderboard?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var scope by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(model, model.isSignedIn, clock, scope, model.friends.friends) {
        loaded = false
        board = model.leaderboard(clock, listOf("top", "around", "friends")[scope])
        loaded = true
    }
    Segmented(TimeControl.entries.map { it.label }, TimeControl.entries.indexOf(clock), Modifier.fillMaxWidth()) { onClock(TimeControl.entries[it]) }
    TextInput(query, { query = it }, t("online.searchPlayers", "Search by nickname"), Modifier.fillMaxWidth())
    Segmented(listOf(t("online.scope.top", "Top"), t("online.scope.around", "Around you"), t("online.scope.friends", "Friends")), scope) { scope = it }
    val list = board
    val matches = list?.entries.orEmpty().filter { it.alias.contains(query.trim(), true) }
    when {
        !loaded -> Body(t("online.android.loadingPlayers", "Reading the lists…"), color = Theatre.ivoryDim)
        list == null -> Body(t("online.android.offline", "The server cannot be reached. Check the connection and try again."), color = Theatre.ivoryDim)
        else -> {
            Panel(Modifier.fillMaxWidth()) {
                Label(t("online.yourPlace", "Your place"))
                Spacer(Modifier.height(4.dp))
                val me = list.me
                if (me?.rank != null) {
                    Body(t("online.placeOf", "%1\$lld of %2\$lld", me.rank, list.total), style = LocalFaces.current.figures(18, Theatre.brassHot))
                } else {
                    Body(t("online.android.rankEmptyMe", "Play a rated game on this clock to get a place."), size = 13, color = Theatre.ivoryDim)
                }
            }
            if (list.entries.isEmpty()) {
                Body(t("online.nobodyRanked", "Nobody has a rating on this clock yet. The first game played on it starts the list."), size = 13, color = Theatre.ivoryDim)
            } else if (matches.isEmpty()) {
                Body(t("online.noMatch", "Nobody by that nickname among the players read so far."), color = Theatre.ivoryDim)
            } else {
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                    matches.forEach { player -> PlayerRow(model, player, showRank = true) }
                }
            }
        }
    }
}

@Composable
private fun FriendsList(model: OnlineModel, requests: Boolean, open: () -> Unit) {
    val friends = model.friends
    if (requests) {
        var folder by rememberSaveable { mutableStateOf(0) }
        Segmented(listOf(t("online.received", "Received"), t("online.friendsSent", "Sent")), folder) { folder = it }
        val players = if (folder == 0) friends.incoming else friends.outgoing
        if (players.isEmpty()) Body(t("online.noRequests", "No pending requests."))
        else Panel(Modifier.fillMaxWidth()) {
            players.forEach { PlayerRow(model, it, false, false) }
        }
        return
    }
    val clipboard = LocalClipboardManager.current
    var copied by remember(model.account) { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val normalized = code.filter { !it.isWhitespace() && it != '-' }.lowercase()
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Body(t("online.yourCode", "Your code"), Modifier.weight(1f))
            if (model.account.isNotEmpty()) BrassArtworkButton(if (copied) "checkmark" else "doc.on.doc",
                if (copied) t("online.copied", "Copied") else t("online.copy", "Copy")) {
                clipboard.setText(AnnotatedString(model.account.uppercase()))
                copied = true
            }
        }
        Body(model.account.uppercase(), size = 14)
        TextInput(code, { code = it.take(80); feedback = "" }, t("online.friendCode", "Friend code"), Modifier.fillMaxWidth())
        ChipButton(t("online.addAsFriend", "Add as friend"), primary = true,
            enabled = model.isSignedIn && !sending && normalized.matches(Regex("[0-9a-f]{32}")) && normalized != model.account.lowercase()) {
            sending = true
            scope.launch {
                try {
                    feedback = if (model.requestByCode(normalized)) {
                        code = ""
                        t("online.requestSent", "Request sent")
                    } else t("online.requestFailed", "Couldn’t send the request. Check the code and try again.")
                } finally { sending = false }
            }
        }
        if (feedback.isNotEmpty()) Body(feedback, size = 13)
    }
    ChipButton(t("online.friendRequests", "Requests") + " · " + friends.incoming.size, onClick = open)
    Label(t("online.yourFriends", "Your friends"))
    if (friends.friends.isEmpty()) Body(t("online.noFriendsYet", "No friends yet."))
    else Panel(Modifier.fillMaxWidth()) { friends.friends.forEach { PlayerRow(model, it, false, false) } }
}

@Composable
private fun Players(model: OnlineModel, clock: TimeControl) {
    var query by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Player>?>(null) }
    var directory by remember(model) { mutableStateOf(emptyList<Player>()) }
    LaunchedEffect(model, model.isSignedIn, clock) {
        directory = (listOf(clock) + TimeControl.entries).distinct().flatMap { model.leaderboard(it, "top")?.entries.orEmpty() }.distinctBy { it.id }
    }
    LaunchedEffect(query, model.isSignedIn) {
        if (query.trim().length < 2) {
            found = null
            return@LaunchedEffect
        }
        delay(350)
        found = model.search(query.trim())
    }
    TextInput(query, { query = it.take(20) }, t("online.searchPlayers", "Search by nickname"), Modifier.fillMaxWidth())
    val known = (directory + model.friends.friends).distinctBy { it.id }.filter { it.id != model.account }
    val list = if (query.isBlank()) null else ((found.orEmpty() + known.filter { it.alias.contains(query.trim(), true) }).distinctBy { it.id })
    when {
        list == null -> {
            val groups = known.groupBy {
                when {
                    it.id in model.onlineNow -> 0
                    it.record.lastPlayed >= System.currentTimeMillis() / 1000 - 7 * 86400 -> 1
                    else -> 2
                }
            }
            if (known.isEmpty()) Body(t("online.nobodyYet", "Nobody else has played online yet. Invite somebody with a link from the lobby."))
            listOf(t("online.presence.online", "Online now"), t("online.activeThisWeek", "Active this week"),
                t("online.notSeenThisWeek", "Not seen this week")).forEachIndexed { index, title ->
                groups[index]?.let { people ->
                    Label("$title · ${people.size}")
                    Panel(Modifier.fillMaxWidth()) { people.forEach { PlayerRow(model, it, false, false) } }
                }
            }
        }
        list.isEmpty() -> Body(t("online.noMatch", "Nobody by that nickname among the players read so far."), size = 13, color = Theatre.ivoryDim)
        else -> Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            list.forEach { player -> PlayerRow(model, player, showRank = false, showRating = false) }
        }
    }
}

/** One player on a list: who they are, what they are doing now, and what can be asked of them. */
@Composable
private fun PlayerRow(model: OnlineModel, player: Player, showRank: Boolean, showRating: Boolean = true) {
    val mine = player.id == model.account
    val isFriend = model.friends.friends.any { it.id == player.id }
    val asked = model.friends.outgoing.any { it.id == player.id }
    val presence = model.onlineNow[player.id]
    val received = model.friends.incoming.any { it.id == player.id }
    var confirming by remember(player.id) { mutableStateOf<String?>(null) }
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        if (showRank && player.rank != null) {
            BasicText(player.rank.toString(), Modifier.width(34.dp), style = LocalFaces.current.figures(13, Theatre.brass))
        }
        BoxAvatar(player.alias)
        Column(Modifier.weight(1f)) {
            Body(
                player.alias, size = 15, maxLines = 1,
                style = LocalFaces.current.body(15, if (mine) Theatre.brassHot else Theatre.ivory, FontWeight.SemiBold),
            )
            if (presence != null && !mine) {
                val control = presence.second?.let(TimeControl::fromMinutes)
                Body(
                    when {
                        presence.first == "looking" && control != null -> t("online.presence.looking", "Looking for a %@ game", control.label)
                        presence.first == "playing" -> t("online.presence.playing", "In a game")
                        else -> t("online.presence.online", "Online now")
                    },
                    size = 12, color = Theatre.good,
                )
            } else if (isFriend) Body(t("online.friendOffline", "Offline"), size = 12, color = Theatre.ivoryFaint)
        }
        if (showRating) {
            BasicText(player.record.rating.toString(), style = LocalFaces.current.figures(15, Theatre.ivory))
            Spacer(Modifier.width(10.dp))
        }
        when {
            mine -> Unit
            received || asked -> Unit
            !isFriend && !asked -> BrassArtworkButton("person.badge.plus", t("online.addAsFriend", "Add as friend")) { model.requestFriend(player) }
        }
    }
    if (isFriend && !mine) PlayerActionMenuRow(player.alias, t("online.removeFriend", "Remove friend"), { model.removeFriend(player) }, content)
    else Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    if (!mine && (asked || received)) {
        val action = if (received) t("online.decline", "Decline") else t("online.cancelRequest", "Take the request back")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (received) ChipButton(t("online.accept", "Accept"), primary = true) { model.acceptFriend(player) }
            ChipButton(action, destructive = true) { confirming = action }
        }
        confirming?.let { title ->
            ConfirmDialog(title, player.alias, title, t("common.back", "Back"),
                onConfirm = { confirming = null; model.removeFriend(player) }, onDismiss = { confirming = null }, destructive = true)
        }
    }
}

@Composable
private fun BoxAvatar(alias: String) {
    androidx.compose.foundation.layout.Box(Modifier.padding(end = 8.dp).then(Modifier.width(34.dp).height(34.dp))
        .background(Theatre.ink3, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        Body(alias.take(1).uppercase(), color = Theatre.brassHot)
    }
}
