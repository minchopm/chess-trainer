package com.artesoft.brasspawn.online

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.artesoft.brasspawn.BuildConfig
import com.artesoft.brasspawn.match.MatchPacket
import com.artesoft.brasspawn.match.MatchSession
import com.artesoft.brasspawn.match.MatchTransport
import com.artesoft.brasspawn.match.TimeControl
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch

/**
 * Online play, as the screens see it: who this player is, the lobby, and the
 * game under way.
 *
 * The service pairs players, relays their packets and referees the game; the
 * game itself is `MatchSession`, the same state machine the iOS app runs, fed
 * from the event stream instead of a peer connection. The rating is the
 * service's: it is told here, never computed here.
 */
class OnlineModel internal constructor(context: Context, private val player: String? = null, private val review: ReviewSession.Access? = null) {
    sealed interface State {
        /** Nothing asked of the service yet. */
        data object Idle : State
        data object Connecting : State
        /** A device-key account needs a nickname before anybody can see it. */
        data class NeedsNickname(val rejected: Boolean = false) : State
        data object Lobby : State
        data class Searching(val clock: TimeControl) : State
        /** An invitation code is out, waiting for somebody to join. */
        data class Inviting(val invite: InviteCode) : State
        /** A friend has been offered a game and has not answered. */
        data class Offering(val friend: Player, val clock: TimeControl) : State
        data object Playing : State
        data class Offline(val reason: String) : State
    }

    /** The game under way: the session, and what the service has said about it. */
    class Game(val info: MatchInfo, val session: MatchSession) {
        var result by mutableStateOf<GameResult?>(null)
        var opponentConnected by mutableStateOf(true)
        var closed by mutableStateOf(false)
        /** Bumped whenever the session changes, so the screen redraws. */
        var revision by mutableIntStateOf(0)
    }

    private val app = context.applicationContext
    private val identity = DeviceIdentity(app, review != null)
    private val preferences = app.getSharedPreferences(if (review != null) "online_review" else player?.let { "online_pgs_$it" } ?: "online", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var api: OnlineApi? = null
    private var events: Job? = null
    private var ticker: Job? = null
    private var presence: Job? = null
    private var outbox: Channel<String>? = null
    private var cursor = 0L
    private var visible = false

    var state by mutableStateOf<State>(State.Idle)
        private set
    var account by mutableStateOf("")
        private set
    var alias by mutableStateOf(preferences.getString("alias", "").orEmpty())
        private set
    var totals by mutableStateOf(listOf(0, 0, 0))
        private set
    var records by mutableStateOf<Map<Int, Record>>(emptyMap())
        private set
    var game by mutableStateOf<Game?>(null)
        private set
    var friends by mutableStateOf(Friends(emptyList(), emptyList(), emptyList(), emptyList()))
        private set
    var onlineNow by mutableStateOf<Map<String, Pair<String, Int?>>>(emptyMap())
        private set
    /** Something the service refused, said once and cleared by the screen. */
    var notice by mutableStateOf<String?>(null)

    val isSignedIn: Boolean get() = account.isNotEmpty() && state !is State.NeedsNickname && state !is State.Offline && state != State.Connecting
    fun record(clock: TimeControl): Record = records[clock.minutes] ?: Record.new

    // MARK: - Coming and going

    /** The online screen is up: sign in if that has not happened, and listen. */
    fun appear() {
        visible = true
        when (state) {
            State.Idle, is State.Offline -> connect()
            else -> startPresence()
        }
    }

    /** The online screen is gone. A game under way keeps its connection; a search does not. */
    fun disappear() {
        visible = false
        when (state) {
            is State.Searching -> cancelSearch()
            else -> Unit
        }
        startPresence()
    }

    private suspend fun login(service: OnlineApi, nickname: String?): Login =
        if (review != null) service.login(nickname, identity.proof())
        else if (player != null) service.login(nickname ?: PlayGamesAccount.name, code = PlayGamesAccount.code(player))
        else {
            check(!PlayGamesAccount.connected(app))
            service.login(nickname, identity.proof())
        }

    fun connect(nickname: String? = null) {
        if (state == State.Connecting) return
        state = State.Connecting
        scope.launch {
            try {
                val service = api ?: (review?.let { ReviewSession.service(identity, it) } ?: OnlineApi(
                    Transports.forBaseUrl(app, BuildConfig.ONLINE_BASE_URL), BuildConfig.ONLINE_BASE_URL, identity.device,
                )).also { api = it }
                val login = login(service, nickname ?: alias.ifBlank { null })
                account = login.account
                totals = login.totals
                records = login.records
                if (login.aliasNeeded) {
                    state = State.NeedsNickname(rejected = false)
                    return@launch
                }
                remember(login.alias)
                state = State.Lobby
                listen()
                if (game == null) {
                    runCatching { service.matchState() }.getOrNull()
                        ?.takeIf { it.phase == "playing" }
                        ?.let(::restore)
                }
                startPresence()
                refreshFriends()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: OnlineException) {
                state = if (error.code == "alias-rejected") State.NeedsNickname(rejected = true) else State.Offline(error.code)
            } catch (error: Exception) {
                state = State.Offline(error.message ?: "network")
            }
        }
    }

    /** Take a nickname: at first sign-in, or changing it later. */
    fun chooseNickname(nickname: String) {
        val service = api
        if (service == null || account.isEmpty()) {
            connect(nickname)
            return
        }
        val wasAsking = state is State.NeedsNickname
        scope.launch {
            try {
                remember(service.setAlias(nickname.trim()))
                if (wasAsking) {
                    state = State.Lobby
                    listen()
                    startPresence()
                    refreshFriends()
                }
            } catch (error: OnlineException) {
                if (wasAsking) state = State.NeedsNickname(rejected = true)
                else notice = "alias-rejected"
            } catch (error: Exception) {
                if (wasAsking) state = State.Offline(error.message ?: "network")
            }
        }
    }

    fun deleteAccount(onDeleted: () -> Unit = {}) {
        val service = api ?: return
        scope.launch {
            runCatching { service.deleteAccount() }.onFailure { refuse(it); return@launch }
            events?.cancel()
            presence?.cancel()
            if (player == null) identity.reset()
            preferences.edit().remove("alias").apply()
            api = null
            account = ""
            alias = ""
            totals = listOf(0, 0, 0)
            records = emptyMap()
            friends = Friends(emptyList(), emptyList(), emptyList(), emptyList())
            state = State.Idle
            onDeleted()
        }
    }

    private fun remember(name: String) {
        alias = name
        preferences.edit().putString("alias", name).apply()
    }

    // MARK: - Finding a game

    fun search(clock: TimeControl) = ask(State.Searching(clock)) { it.seek(clock.minutes) }

    fun cancelSearch() {
        if (state is State.Searching) state = State.Lobby
        scope.launch { runCatching { api?.cancelSeek() } }
    }

    fun invite(clock: TimeControl) {
        val service = api ?: return
        scope.launch {
            try {
                roomOffer = null
                val invite = service.createInvite(clock.minutes)
                if (visible && game == null) state = State.Inviting(invite) else service.cancelInvite()
            } catch (error: Exception) {
                refuse(error)
            }
        }
    }

    var roomOffer by mutableStateOf<Player?>(null)
        private set
    private val roomActionLock = Mutex()
    private var roomOfferExpiry: Job? = null
    suspend fun updateRoom(room: InviteCode, action: String): Unit = roomActionLock.withLock {
        val service = api ?: return
        val current = (state as? State.Inviting)?.invite ?: return
        if (current.code != room.code || action in setOf("kick", "start") && current.guest != room.guest) return
        try {
            val updated = service.roomAction(room, action)
            if ((state as? State.Inviting)?.invite?.code != room.code) return
            if (updated != null) {
                state = State.Inviting(updated)
                if (updated.guest != null) roomOffer = null
            } else if (action == "leave") {
                roomOffer = null
                state = State.Lobby
            }
        } catch (e: OnlineException) {
            if (e.code == "no-invite" && (state as? State.Inviting)?.invite?.code == room.code) {
                roomOffer = null
                state = State.Lobby
            } else if (action != "status") refuse(e)
        } catch (e: Exception) {
            if (action != "status") refuse(e)
        }
    }

    fun changeRoom(room: InviteCode, action: String) { scope.launch { updateRoom(room, action) } }

    fun roomFriend(room: InviteCode, friend: Player?) {
        val service = api ?: return
        scope.launch {
            try {
                if (friend == null) roomOffer?.let { service.cancelOffer(it.id) }
                else {
                    val until = service.offerGame(friend.id, room.minutes, room.code)
                    roomOfferExpiry?.cancel()
                    roomOfferExpiry = scope.launch {
                        delay((until * 1000 - System.currentTimeMillis()).coerceAtLeast(0))
                        if ((state as? State.Inviting)?.invite?.code == room.code && roomOffer?.id == friend.id) roomOffer = null
                    }
                }
                if ((state as? State.Inviting)?.invite?.code == room.code) roomOffer = friend
            } catch (e: Exception) { refuse(e) }
        }
    }

    fun cancelInvite() {
        roomOffer = null
        if (state is State.Inviting) state = State.Lobby
        scope.launch { runCatching { api?.cancelInvite() } }
    }

    fun join(code: String) {
        val service = api ?: return
        scope.launch {
            try {
                service.joinInvite(code.trim().uppercase())?.let { if (game == null) state = State.Inviting(it) }
            } catch (error: Exception) {
                refuse(error)
            }
        }
    }

    fun offer(friend: Player, clock: TimeControl) = ask(State.Offering(friend, clock)) { it.offerGame(friend.id, clock.minutes) }

    fun withdrawOffer() {
        val offering = state as? State.Offering ?: return
        state = State.Lobby
        scope.launch { runCatching { api?.cancelOffer(offering.friend.id) } }
    }

    fun answer(invite: FriendInvite, accept: Boolean) {
        friends = friends.copy(invites = friends.invites.filterNot { it.id == invite.id })
        scope.launch {
            try {
                api?.answerOffer(invite.id, accept)?.let { if (game == null) state = State.Inviting(it) }
            } catch (error: Exception) {
                refuse(error)
            }
        }
    }

    private fun ask(next: State, call: suspend (OnlineApi) -> Unit) {
        val service = api ?: return
        if (game != null && game?.closed != true && game?.result == null) {
            notice = "busy"
            return
        }
        val before = state
        state = next
        scope.launch {
            try {
                call(service)
            } catch (error: Exception) {
                if (state == next) state = before
                refuse(error)
            }
        }
    }

    private fun refuse(error: Throwable) {
        if (error is CancellationException) throw error
        notice = (error as? OnlineException)?.code ?: "network"
    }

    // MARK: - Friends and lists

    private val friendReads = Mutex()
    private val pendingFriends = androidx.compose.runtime.mutableStateMapOf<String, Unit>()
    fun changingFriend(id: String) = id in pendingFriends

    fun refreshFriends() { scope.launch { reloadFriends() } }

    suspend fun reloadFriends(): Boolean {
        val service = api ?: return false
        return friendReads.withLock {
            val loaded = try {
                val list = service.friends()
                if (api !== service) return@withLock false
                friends = list
                true
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                false // Keep the last known list when offline.
            }
            try {
                val presence = service.online()
                if (api !== service) return@withLock false
                onlineNow = presence
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            }
            loaded
        }
    }

    suspend fun requestByCode(code: String): Boolean = changeFriend(code) { it.requestFriend(code) }

    suspend fun history(offset: Int): HistoryPage? = api?.history(offset, account, alias)

    fun requestFriend(player: Player) { scope.launch { requestByCode(player.id) } }
    fun acceptFriend(player: Player) { scope.launch { changeFriend(player.id) { it.acceptFriend(player.id) } } }
    fun removeFriend(player: Player) { scope.launch { changeFriend(player.id) { it.removeFriend(player.id) } } }

    private suspend fun changeFriend(id: String, action: suspend (OnlineApi) -> Unit): Boolean {
        val service = api ?: return false
        if (pendingFriends.put(id, Unit) != null) return false
        try {
            action(service)
            reloadFriends()
            return true
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            notice = (error as? OnlineException)?.code ?: "network"
            return false
        } finally {
            pendingFriends.remove(id)
        }
    }

    suspend fun leaderboard(clock: TimeControl, scope: String): Leaderboard? = try {
        api?.leaderboard(clock.minutes, scope)
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }

    suspend fun resolveOnlinePlayers(ids: List<String>): List<Player> {
        val service = api ?: return emptyList()
        return ids.chunked(100).flatMap { batch ->
            try {
                service.records(5, batch).values.filter { it.alias.isNotBlank() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    suspend fun search(nickname: String, clock: TimeControl): List<Player> {
        val service = api ?: return emptyList()
        return try {
            service.search(nickname, clock.minutes)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    // MARK: - The game

    /** Leave the game: said to the opponent, and to the service. Loses a game still being played. */
    fun leaveGame() {
        val current = game ?: return
        val service = api
        ticker?.cancel()
        outbox?.close()
        outbox = null
        game = null
        state = State.Lobby
        scope.launch {
            runCatching { service?.send(current.info.id, MatchPacket.Goodbye.toJson()) }
            runCatching { service?.leave(current.info.id) }
        }
        startPresence()
    }

    private fun begin(info: MatchInfo) {
        if (game?.info?.id == info.id) return
        val service = api ?: return
        // Packets go out one at a time, in the order the session produced them.
        val queue = Channel<String>(Channel.UNLIMITED)
        outbox?.close()
        outbox = queue
        scope.launch {
            for (packet in queue) {
                // A packet that cannot be sent is tried again: the referee drops a duplicate move.
                var attempt = 0
                while (isActive) {
                    val sent = try {
                        service.send(info.id, packet)
                        true
                    } catch (error: OnlineException) {
                        // Refused — an illegal or stale packet, or the match is over. Not worth repeating.
                        true
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        false
                    }
                    if (sent || ++attempt >= 5) break
                    delay(600L * attempt)
                }
            }
        }
        val clock = TimeControl.fromMinutes(info.minutes) ?: TimeControl.FIVE
        val session = MatchSession(
            transport = MatchTransport { data -> queue.trySend(data) },
            me = MatchPacket.Hello(
                playerID = account, name = alias, rating = info.me.rating, games = info.me.games, deviation = info.me.deviation,
            ),
            isHost = info.host,
            timeControl = clock,
            openPool = info.open,
        )
        val started = Game(info, session)
        session.onChange = { started.revision++ }
        game = started
        state = State.Playing
        // The service's random match ID keeps the opening deal stable across reconnects.
        val hostPlaysWhite = info.id.lastOrNull()?.digitToIntOrNull(16)?.let { it % 2 == 0 }
        session.begin(whiteIsHost = hostPlaysWhite)
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(200)
                session.tick()
                started.revision++
            }
        }
        startPresence()
    }

    private fun restore(matchState: MatchState) {
        val info = matchState.info
        if (game?.info?.id == info.id) return
        val service = api ?: return
        val queue = Channel<String>(Channel.UNLIMITED)
        outbox?.close()
        outbox = queue
        scope.launch {
            for (packet in queue) {
                var attempt = 0
                while (isActive) {
                    val sent = try {
                        service.send(info.id, packet)
                        true
                    } catch (error: OnlineException) {
                        true
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        false
                    }
                    if (sent || ++attempt >= 5) break
                    delay(600L * attempt)
                }
            }
        }
        val clock = TimeControl.fromMinutes(info.minutes) ?: TimeControl.FIVE
        val session = MatchSession(
            transport = MatchTransport { data -> queue.trySend(data) },
            me = MatchPacket.Hello(
                playerID = account, name = alias, rating = info.me.rating, games = info.me.games, deviation = info.me.deviation,
            ),
            isHost = info.host,
            timeControl = clock,
            openPool = info.open,
        )
        val started = Game(info, session)
        session.onChange = { started.revision++ }
        val myColor = if (matchState.white == account) com.artesoft.brasspawn.chess.PieceColor.WHITE else com.artesoft.brasspawn.chess.PieceColor.BLACK
        session.restore(
            myColor = myColor,
            opponent = MatchPacket.Hello(
                playerID = info.opponent.id,
                name = info.opponent.alias,
                rating = info.opponent.record.rating,
                games = info.opponent.record.games,
                deviation = info.opponent.record.deviation,
            ),
            gameNumber = matchState.game,
            uciMoves = matchState.moves,
            whiteSeconds = matchState.whiteClock,
            blackSeconds = matchState.blackClock,
        )
        game = started
        state = State.Playing
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                delay(200)
                session.tick()
                started.revision++
            }
        }
        startPresence()
    }

    private fun handle(event: OnlineEvent) {
        when (event) {
            is OnlineEvent.Matched -> begin(event.match)
            is OnlineEvent.Packet -> game?.takeIf { it.info.id == event.match }?.session?.receive(event.packet)
            is OnlineEvent.Result -> {
                event.result.totals?.let { totals = it }
                records = records + (event.result.minutes to event.result.record)
                game?.takeIf { it.info.id == event.result.match }?.let { current ->
                    current.result = event.result
                    current.session.applyServerResult(event.result.delta, event.result.record.deviation)
                }
            }
            is OnlineEvent.Peer -> game?.takeIf { it.info.id == event.match }?.opponentConnected = event.connected
            is OnlineEvent.MatchEnded -> game?.takeIf { it.info.id == event.match }?.let { current ->
                current.closed = true
                current.session.opponentDisconnected()
            }
            is OnlineEvent.SeekEnded -> if (state is State.Searching) state = State.Lobby
            OnlineEvent.FriendsChanged -> refreshFriends()
            is OnlineEvent.Declined -> {
                if (roomOffer?.id == event.from) roomOffer = null
                if ((state as? State.Offering)?.friend?.id == event.from) state = State.Lobby
            }
            is OnlineEvent.Invited -> {
                if (friends.invites.none { it.id == event.invite.id }) friends = friends.copy(invites = friends.invites + event.invite)
            }
        }
    }

    private fun listen() {
        val service = api ?: return
        events?.cancel()
        events = scope.launch {
            var failures = 0
            while (isActive) {
                try {
                    val batch = service.events(cursor)
                    cursor = batch.next
                    failures = 0
                    batch.events.forEach(::handle)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: OnlineException) {
                    if (error.status == 401) {
                        // The session ran out (a day): sign in again, quietly.
                        runCatching { login(service, alias.ifBlank { null }) }
                            .onFailure { delay(5_000) }
                    } else delay(2_000)
                } catch (error: Exception) {
                    failures++
                    delay(minOf(1_000L * failures, 8_000L))
                }
            }
        }
    }

    /** Say what this player is doing, while the screen is up: each word lasts five minutes. */
    private val training get() = com.artesoft.brasspawn.data.TrainingStore.shared(app)
    val showsOnline get() = training.progress.appearance.showsOnline

    fun showOnline(value: Boolean) {
        training.update { it.copy(appearance = it.appearance.copy(showsOnline = value)) }
        startPresence()
    }

    private fun startPresence() {
        presence?.cancel()
        val service = api ?: return
        if (!isSignedIn) return
        presence = scope.launch {
            if (!inForeground || !showsOnline) {
                runCatching { service.gone() }
                while (isActive && inForeground) {
                    runCatching { service.friends() }.onSuccess { friends = it }
                    delay(60_000)
                }
                return@launch
            }
            while (isActive) {
                val (status, minutes) = when (val now = state) {
                    is State.Searching -> "looking" to now.clock.minutes
                    State.Playing -> "playing" to (game?.info?.minutes ?: 5)
                    else -> "online" to null
                }
                runCatching { service.here(status, minutes) }.onSuccess { invites ->
                    if (invites != friends.invites) friends = friends.copy(invites = invites)
                }
                runCatching { service.online() }.onSuccess { onlineNow = it }
                delay(60_000)
            }
        }
    }

    companion object {
        private var inForeground = false
        fun foreground(value: Boolean) {
            inForeground = value
            instance?.let { model ->
                model.startPresence()
                if (value && model.isSignedIn) {
                    model.listen()
                    model.refreshFriends()
                } else if (!value && model.game == null) {
                    model.events?.cancel()
                    if (model.state is State.Searching) model.cancelSearch()
                }
            }
        }

        @Volatile private var instance: OnlineModel? = null

        fun shared(context: Context): OnlineModel {
            val review = ReviewSession.access
            val selected = if (review == null) PlayGamesAccount.player else null
            val current = instance
            if (current != null && current.player == selected && current.review === review) return current
            val oldService = current?.api
            current?.scope?.cancel()
            if (oldService?.session != null) CoroutineScope(Dispatchers.Main).launch { runCatching { oldService.gone() } }
            return OnlineModel(context, selected, review).also { instance = it }
        }
    }
}
