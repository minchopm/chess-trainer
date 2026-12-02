package com.artesoft.brasspawn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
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

    var scope by rememberSaveable { mutableStateOf(0) }
    var revision by remember(model) { mutableStateOf(0) }
    var friendsReady by remember(model, revision) { mutableStateOf(false) }
    var listReady by remember(model, revision) { mutableStateOf(false) }
    val refreshing = revision > 0 && (!friendsReady || !listReady)
    LaunchedEffect(model, model.isSignedIn, revision) {
        if (model.isSignedIn) model.reloadFriends()
        friendsReady = true
    }
    var board by remember(model.account, clock, scope) { mutableStateOf<Leaderboard?>(null) }
    var loaded by remember(model.account, clock, scope) { mutableStateOf(false) }
    var directory by remember(model.account, clock) { mutableStateOf(emptyList<Player>()) }
    val rankedFriends = if (kind == PeopleKind.RANKS && scope == 2) model.friends.friends else emptyList()
    LaunchedEffect(model, model.account, model.isSignedIn, kind, clock, scope, revision, rankedFriends, model.records, model.totals) {
        if (!model.isSignedIn) return@LaunchedEffect
        when (kind) {
            PeopleKind.RANKS -> {
                board = model.leaderboard(clock, listOf("top", "around", "friends")[scope])
                loaded = true
            }
            PeopleKind.PLAYERS -> directory = (listOf(clock) + TimeControl.entries).distinct()
                .flatMap { model.leaderboard(it, "top")?.entries.orEmpty() }.distinctBy { it.id }
            PeopleKind.FRIENDS -> Unit
        }
        listReady = true
    }
    var query by rememberSaveable { mutableStateOf("") }
    val nickname = query.trim()
    var found by remember(model.account, clock, nickname) { mutableStateOf(emptyList<Player>()) }
    LaunchedEffect(model.account, model.isSignedIn, clock, nickname, revision) {
        if (model.isSignedIn && nickname.isNotEmpty()) {
            delay(250)
            found = model.search(nickname, clock)
        }
    }
    var requests by rememberSaveable { mutableStateOf(false) }
    val back = { if (requests) requests = false else onBack() }
    BackHandler(enabled = requests) { requests = false }
    Screen(title = if (requests) t("online.friendRequests", "Requests") else titles[kind.ordinal], onBack = back, maxWidth = readingWidth) {
        Spacer(Modifier.height(10.dp))
        BrassPullToRefresh(refreshing, onRefresh = { revision++ }) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(if (kind == PeopleKind.FRIENDS) 16.dp else 12.dp),
            ) {
                if (kind != PeopleKind.FRIENDS) {
                    Segmented(titles.take(2), kind.ordinal, Modifier.fillMaxWidth()) { kind = PeopleKind.entries[it] }
                    Panel(Modifier.fillMaxWidth()) {
                        Label(t("online.clock", "Clock"))
                        Segmented(TimeControl.entries.map { it.minutes.toString() }, TimeControl.entries.indexOf(clock)) { clock = TimeControl.entries[it] }
                        LookingNow(model, clock)
                    }
                    TextInput(query, { query = it }, t("online.searchPlayers", "Search by nickname"), Modifier.fillMaxWidth(), search = true)
                }
                when (kind) {
                    PeopleKind.RANKS -> {
                        Segmented(listOf(t("online.scope.top", "Top"), t("online.scope.around", "Around you"), t("online.scope.friends", "Friends")), scope) { scope = it }
                        Ranks(model, board, loaded, nickname, found)
                    }
                    PeopleKind.FRIENDS -> FriendsList(model, requests) { requests = true }
                    PeopleKind.PLAYERS -> Players(model, directory, nickname, found, revision)
                }
                if (kind != PeopleKind.FRIENDS) Body(t("online.friendlyNote", "Invitations and rematches are friendly games, and only one game a day against the same opponent is rated: a place on the list is won against whoever the search finds."), size = 12, color = Theatre.ivoryFaint)
            }
        }
    }
}

@Composable
private fun Ranks(model: OnlineModel, list: Leaderboard?, loaded: Boolean, query: String, found: List<Player>) {
    val matches = (list?.entries.orEmpty().filter { it.alias.contains(query, true) } + found).distinctBy { it.id }
    if (query.isEmpty() && list != null) {
        Panel(Modifier.fillMaxWidth()) {
            val me = list.me
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label(t("online.yourPlace", "Your place"))
                    if (me?.rank != null) {
                        Body(t("online.placeOf", "%1\$lld of %2\$lld", me.rank, maxOf(me.rank, list.total)), style = LocalFaces.current.figures(22, Theatre.ivory))
                    } else Body(t("online.rankEmptyMe", "Play a rated game on this clock to get a place."), size = 13, color = Theatre.ivoryDim)
                }
                if (me != null && me.record.games > 0) Body(me.record.rating.toString(), style = LocalFaces.current.figures(22, Theatre.brassHot))
            }
        }
    }
    when {
        matches.isNotEmpty() -> Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            matches.forEachIndexed { index, player ->
                if (index > 0) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(Theatre.rule))
                PlayerRow(model, player, showRank = query.isEmpty(), showRating = player.record.games > 0, showPresence = false, allowRemove = false)
            }
        }
        !loaded -> Body(t("online.android.loadingPlayers", "Reading the lists…"), color = Theatre.ivoryDim)
        list == null -> Body(t("online.android.offline", "The server cannot be reached. Check the connection and try again."), color = Theatre.ivoryDim)
        query.isNotEmpty() -> Body(t("online.noMatch", "Nobody by that nickname among the players read so far."), color = Theatre.ivoryDim)
        else -> Body(t("online.nobodyRanked", "Nobody has a rating on this clock yet. The first game played on it starts the list."), size = 13, color = Theatre.ivoryDim)
    }
}

private fun Modifier.friendSurface(radius: Dp = 14.dp, selected: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(
            Brush.linearGradient(
                listOf(
                    if (selected) Theatre.brassDeep.copy(alpha = 0.57f) else Theatre.ink4,
                    Theatre.ink3,
                    Theatre.ink2,
                )
            )
        )
        .border(1.dp, Theatre.brass.copy(alpha = if (selected) 0.55f else 0.28f), shape)
}

@Composable
private fun FriendsList(model: OnlineModel, requests: Boolean, open: () -> Unit) {
    val friends = model.friends
    if (requests) {
        var folder by rememberSaveable { mutableStateOf(0) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FriendFolderButton(
                selected = folder == 0,
                title = t("online.received", "Received"),
                symbol = "tray.and.arrow.down.fill",
                modifier = Modifier.weight(1f),
            ) { folder = 0 }
            FriendFolderButton(
                selected = folder == 1,
                title = t("online.friendsSent", "Sent"),
                symbol = "paperplane.fill",
                modifier = Modifier.weight(1f),
            ) { folder = 1 }
        }
        val players = if (folder == 0) friends.incoming else friends.outgoing
        if (players.isEmpty()) {
            Body(t("online.noRequests", "No pending requests."), color = Theatre.ivoryDim)
        } else {
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                players.forEachIndexed { index, player ->
                    if (index > 0) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(Theatre.rule))
                    PlayerRow(model, player, showRank = false, showRating = false)
                }
            }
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
    val validCode = normalized.matches(Regex("[0-9a-f]{32}")) && normalized != model.account.lowercase()
    val canSend = model.isSignedIn && !sending && !model.changingFriend(normalized) && validCode

    fun submitFriendRequest() {
        if (!canSend) return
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

    // Your code card (matches iOS friendSurface(radius: 22, selected: true))
    Column(
        Modifier.fillMaxWidth().friendSurface(radius = 22.dp, selected = true).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Body(
                t("online.yourCode", "Your code"),
                Modifier.weight(1f),
                style = LocalFaces.current.body(20, Theatre.ivory, FontWeight.Bold),
            )
            if (model.account.isNotEmpty()) {
                val copyLabel = if (copied) t("online.copied", "Copied") else t("online.copy", "Copy")
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .clickable(role = Role.Button) {
                            clipboard.setText(AnnotatedString(model.account.uppercase()))
                            copied = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.25f))
                            .border(1.dp, Theatre.brass.copy(alpha = 0.35f), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BrassIcon(if (copied) "checkmark" else "doc.on.doc", 14.dp)
                        Body(copyLabel, style = LocalFaces.current.body(15, Theatre.brassHot, FontWeight.SemiBold))
                    }
                }
            }
        }
        if (model.account.isNotEmpty()) {
            val codeShape = RoundedCornerShape(13.dp)
            Box(
                Modifier.fillMaxWidth()
                    .clip(codeShape)
                    .background(Color.Black.copy(alpha = 0.26f))
                    .border(1.dp, Theatre.brass.copy(alpha = 0.20f), codeShape)
                    .padding(horizontal = 8.dp, vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = model.account.uppercase(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = LocalFaces.current.body(13, Theatre.ivory, FontWeight.SemiBold)
                        .copy(fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center),
                )
            }
        }
    }

    // Separate Friend code + Add as friend row (matches iOS)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.weight(1f).heightIn(min = 48.dp).friendSurface(radius = 14.dp, selected = false)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (code.isEmpty()) {
                Body(
                    t("online.friendCode", "Friend code"),
                    maxLines = 1,
                    style = LocalFaces.current.body(15, Theatre.ivoryFaint, FontWeight.SemiBold),
                )
            }
            BasicTextField(
                value = code,
                onValueChange = { raw ->
                    code = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(32)
                    feedback = ""
                },
                singleLine = true,
                textStyle = LocalFaces.current.body(15, Theatre.ivory, FontWeight.SemiBold),
                cursorBrush = SolidColor(Theatre.brassHot),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submitFriendRequest() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(
            Modifier.heightIn(min = 48.dp)
                .alpha(if (model.isSignedIn && validCode) 1f else 0.55f)
                .friendSurface(radius = 14.dp, selected = true)
                .clickable(enabled = canSend, role = Role.Button) { submitFriendRequest() }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Body(
                t("online.addAsFriend", "Add as friend"),
                maxLines = 1,
                style = LocalFaces.current.body(15, Theatre.ivory, FontWeight.SemiBold),
            )
        }
    }

    // Requests navigation row (matches iOS envelope + badge + chevron)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .friendSurface(radius = 14.dp, selected = false)
            .clickable(role = Role.Button, onClick = open)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrassIcon("envelope", 16.dp)
        Body(
            t("online.friendRequests", "Requests"),
            Modifier.weight(1f),
            style = LocalFaces.current.body(15, Theatre.ivory, FontWeight.SemiBold),
        )
        if (friends.incoming.isNotEmpty()) {
            Box(
                Modifier.background(Theatre.brass, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Body(
                    friends.incoming.size.toString(),
                    style = LocalFaces.current.figures(13, Theatre.ink).copy(fontWeight = FontWeight.Bold),
                )
            }
        }
        BrassIcon("chevron.forward", 12.dp)
    }

    if (feedback.isNotEmpty()) {
        Body(feedback, size = 13, color = Theatre.ivoryDim)
    }

    Body(
        t("online.yourFriends", "Your friends"),
        style = LocalFaces.current.body(17, Theatre.ivory, FontWeight.Bold),
    )
    if (friends.friends.isEmpty()) {
        Body(t("online.noFriendsYet", "No friends yet."), color = Theatre.ivoryDim)
    } else {
        Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            friends.friends.forEachIndexed { index, friend ->
                if (index > 0) Spacer(Modifier.fillMaxWidth().height(.5.dp).background(Theatre.rule))
                PlayerRow(model, friend, showRank = false)
            }
        }
    }
}

@Composable
private fun FriendFolderButton(selected: Boolean, title: String, symbol: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .friendSurface(radius = 14.dp, selected = selected)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        BrassIcon(symbol, 16.dp)
        Body(title, maxLines = 1, style = LocalFaces.current.body(15, Theatre.ivory, FontWeight.SemiBold))
    }
}

@Composable
private fun Players(model: OnlineModel, directory: List<Player>, query: String, found: List<Player>, revision: Int) {
    val knownPlayers = directory + model.friends.friends
    val knownIds = knownPlayers.mapTo(mutableSetOf(model.account)) { it.id }
    val missing = model.onlineNow.keys.filterNot(knownIds::contains)
    var resolved by remember(model.account) { mutableStateOf(emptyList<Player>()) }
    LaunchedEffect(model.account, missing, revision) {
        resolved = model.resolveOnlinePlayers(missing)
    }
    val known = (knownPlayers + resolved.filter { it.id in missing }).distinctBy { it.id }.filter { it.id != model.account }
    val list = if (query.isBlank()) null else ((known.filter { it.alias.contains(query, true) } + found).distinctBy { it.id })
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
                    Panel(Modifier.fillMaxWidth()) { people.forEach { PlayerRow(model, it, false, showRating = it.record.games > 0) } }
                }
            }
        }
        list.isEmpty() -> Body(t("online.noMatch", "Nobody by that nickname among the players read so far."), size = 13, color = Theatre.ivoryDim)
        else -> Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
            list.forEach { player -> PlayerRow(model, player, showRank = false, showRating = player.record.games > 0) }
        }
    }
}

@Composable
internal fun FriendActivity() {
    val loading = t("access.loading", "Loading")
    CircularProgressIndicator(modifier = Modifier.size(16.dp).semantics { contentDescription = loading },
        color = Theatre.brass, strokeWidth = 2.dp)
}

/** One player on a list: who they are, what they are doing now, and what can be asked of them. */
@Composable
private fun PlayerRow(model: OnlineModel, player: Player, showRank: Boolean, showRating: Boolean = true, showPresence: Boolean = true, allowRemove: Boolean = true) {
    val busy = model.changingFriend(player.id)
    val mine = player.id == model.account
    val isFriend = model.friends.friends.any { it.id == player.id }
    val asked = model.friends.outgoing.any { it.id == player.id }
    val presence = if (showPresence) model.onlineNow[player.id] else null
    val received = model.friends.incoming.any { it.id == player.id }
    var confirming by remember(player.id) { mutableStateOf<String?>(null) }
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        if (showRank) {
            val color = if ((player.rank ?: Int.MAX_VALUE) <= 3) Theatre.brassHot else Theatre.ivoryFaint
            Body(player.rank?.toString() ?: "–", Modifier.width(28.dp), style = LocalFaces.current.figures(13, color),
                align = TextAlign.End)
            Spacer(Modifier.width(11.dp))
        }
        BoxAvatar(player.alias)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Body(player.alias, Modifier.weight(1f, fill = false), maxLines = 1,
                    style = LocalFaces.current.body(15, if (mine) Theatre.brassHot else Theatre.ivory, FontWeight.SemiBold))
                if (isFriend) {
                    val friend = t("online.friend", "Friend")
                    BrassIcon("person.2.fill", 11.dp, Modifier.semantics { contentDescription = friend })
                }
            }
            if (presence != null && !mine) {
                val control = presence.second?.let(TimeControl::fromMinutes)
                val dotColor = if (presence.first == "playing") Theatre.brassHot else Theatre.good
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(6.dp).background(dotColor, CircleShape))
                    Body(
                        when {
                            presence.first == "looking" && control != null -> t("online.presence.looking", "Looking for a %@ game", control.label)
                            presence.first == "playing" -> t("online.presence.playing", "In a game")
                            else -> t("online.presence.online", "Online now")
                        },
                        size = 12, color = Theatre.ivoryDim, maxLines = 1,
                    )
                }
            } else if (showPresence && isFriend) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(6.dp).background(Theatre.ivoryFaint.copy(alpha = 0.45f), CircleShape))
                    Body(t("online.friendOffline", "Offline"), size = 12, color = Theatre.ivoryDim, maxLines = 1)
                }
            }
        }
        if (busy) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { FriendActivity() }
        } else if (!mine && !received && !asked && !isFriend) {
            BrassArtworkButton("person.badge.plus", t("online.addAsFriend", "Add as friend") + " " + player.alias) { model.requestFriend(player) }
            if (showRating) Spacer(Modifier.width(10.dp))
        }
        if (showRating) BasicText(player.record.rating.toString(), style = LocalFaces.current.figures(16, if (mine) Theatre.brassHot else Theatre.ivory))
    }
    val rowBg = if (mine) Modifier.clip(BrassPlateShape(7.dp)).background(Theatre.ink4.copy(alpha = 0.9f)) else Modifier
    Column(Modifier.fillMaxWidth().then(rowBg).padding(vertical = 8.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (allowRemove && isFriend && !mine && !busy) PlayerActionMenuRow(player.alias, t("online.removeFriend", "Remove friend"), { model.removeFriend(player) }, content)
        else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
        if (!mine && !busy && (asked || received)) {
            val action = if (received) t("online.decline", "Decline") else t("online.cancelRequest", "Take the request back")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (received) {
                    ChipButton(t("online.accept", "Accept"), Modifier.weight(1f), primary = true, bodySize = true) { model.acceptFriend(player) }
                }
                ChipButton(action, Modifier.weight(1f), destructive = true, bodySize = true) { confirming = action }
            }
            confirming?.let { title ->
                ConfirmDialog(title, player.alias, title, t("common.back", "Back"),
                    onConfirm = { confirming = null; model.removeFriend(player) }, onDismiss = { confirming = null }, destructive = true)
            }
        }
    }
}

@Composable
internal fun BoxAvatar(alias: String) {
    Box(Modifier.padding(end = 11.dp).size(34.dp).background(Theatre.ink4, CircleShape)
        .border(.7.dp, Theatre.brassDeep.copy(alpha = .6f), CircleShape), contentAlignment = Alignment.Center) {
        Body(alias.take(1).uppercase(), style = LocalFaces.current.body(15, Theatre.brassHot, FontWeight.SemiBold))
    }
}
