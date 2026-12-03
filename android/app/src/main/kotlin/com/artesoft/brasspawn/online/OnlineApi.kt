package com.artesoft.brasspawn.online

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** The service said no. `code` is its short word for why: `alias-rejected`, `session`, … */
class OnlineException(val status: Int, val code: String) : Exception("$status $code")

/** A rating on one clock, as the service keeps it. */
data class Record(val rating: Int, val deviation: Double, val games: Int, val lastPlayed: Long) {
    companion object {
        val new = Record(1200, 350.0, 0, 0)
        fun from(json: JsonObject?): Record = if (json == null) new else Record(
            rating = json.int("rating") ?: 1200,
            deviation = json.double("deviation") ?: 350.0,
            games = json.int("games") ?: 0,
            lastPlayed = json.long("lastPlayed") ?: 0,
        )
    }
}

data class Player(val id: String, val alias: String, val record: Record = Record.new, val rank: Int? = null)

data class Login(
    val session: String, val expires: Long, val account: String, val alias: String,
    val aliasNeeded: Boolean, val records: Map<Int, Record>, val totals: List<Int>,
)

data class MatchInfo(
    val id: String, val host: Boolean, val minutes: Int, val open: Boolean,
    val opponent: Player, val me: Record,
)

data class MatchState(
    val info: MatchInfo, val game: Int, val phase: String, val moves: List<String>,
    val white: String?, val whiteClock: Double, val blackClock: Double,
)

data class GameResult(
    val match: String, val game: Int, val winner: String?, val reason: String,
    val rated: Boolean, val unrated: String?, val minutes: Int, val delta: Int, val record: Record, val totals: List<Int>?,
)

data class FriendInvite(val id: String, val alias: String, val minutes: Int)

data class Friends(
    val friends: List<Player>, val incoming: List<Player>, val outgoing: List<Player>, val invites: List<FriendInvite>,
)

data class Leaderboard(val entries: List<Player>, val me: Player?, val total: Int)

data class InviteCode(val code: String, val minutes: Int, val link: String, val expires: Long,
    val host: String?, val hostAlias: String?, val guest: String?, val guestAlias: String?, val ready: Boolean)

sealed interface OnlineEvent {
    data class Matched(val match: MatchInfo) : OnlineEvent
    data class Packet(val match: String, val packet: String) : OnlineEvent
    data class Result(val result: GameResult) : OnlineEvent
    data class Peer(val match: String, val connected: Boolean) : OnlineEvent
    data class MatchEnded(val match: String) : OnlineEvent
    data class SeekEnded(val reason: String) : OnlineEvent
    data object FriendsChanged : OnlineEvent
    data class Declined(val from: String) : OnlineEvent
    data class Invited(val invite: FriendInvite) : OnlineEvent
}

class EventBatch(val events: List<OnlineEvent>, val next: Long)

/**
 * The online service, call by call — see PROTOCOL.md in the Cloud Rush
 * repository (SharedExtensions/go/transport/chessplay), which this follows.
 */
class OnlineApi(private val transport: HttpTransport, baseUrl: String, private val device: String, private val reviewAuthorization: String? = null) {
    private val root = baseUrl.trimEnd('/') + if (reviewAuthorization == null) "/brasspawn/v1" else "/brasspawn/review-api"
    @Volatile var session: String? = null

    suspend fun login(alias: String?, proof: DeviceIdentity.Proof? = null, code: String? = null): Login {
        val reply = post("/login", buildJsonObject {
            put("device", device)
            if (!alias.isNullOrBlank()) put("alias", alias)
            require((proof == null) != (code == null))
            if (code != null) put("playGames", buildJsonObject { put("code", code) })
            if (proof != null) put("key", buildJsonObject {
                put("publicKey", proof.publicKey)
                put("timestampMs", proof.timestampMs)
                put("signature", proof.signature)
            })
        }, authorized = false)
        val records = reply.obj("records")?.mapNotNull { (minutes, value) ->
            minutes.toIntOrNull()?.let { it to Record.from(value as? JsonObject) }
        }?.toMap().orEmpty()
        return Login(
            session = reply.string("session") ?: throw OnlineException(200, "malformed"),
            expires = reply.long("expires") ?: 0,
            account = reply.string("account").orEmpty(),
            alias = reply.string("alias").orEmpty(),
            totals = reply.totals() ?: listOf(0, 0, 0),
            aliasNeeded = reply.bool("aliasNeeded") ?: false,
            records = records,
        ).also { session = it.session }
    }

    suspend fun setAlias(alias: String): String =
        post("/profile", buildJsonObject { put("alias", alias) }).string("alias") ?: alias

    suspend fun deleteAccount() { post("/account/delete") }

    suspend fun events(after: Long, waitSeconds: Int = 25): EventBatch {
        val reply = call("GET", "/events?after=$after&wait=$waitSeconds", null, timeoutMs = (waitSeconds + 10) * 1000)
        val events = reply["events"]?.let { it as? JsonArray }.orEmpty().mapNotNull { (it as? JsonObject)?.let(::event) }
        return EventBatch(events, reply.long("next") ?: after)
    }

    suspend fun seek(minutes: Int) { post("/seek", buildJsonObject { put("minutes", minutes) }) }
    suspend fun cancelSeek() { post("/seek/cancel") }

    private fun room(reply: JsonObject): InviteCode? {
        val code = reply.string("code") ?: return null
        return InviteCode(code, reply.int("minutes") ?: 5, reply.string("link").orEmpty(), reply.long("expires") ?: 0,
            reply.string("host"), reply.string("hostAlias"), reply.string("guest")?.ifEmpty { null }, reply.string("guestAlias"), reply.bool("ready") == true)
    }

    suspend fun createInvite(minutes: Int): InviteCode = requireNotNull(room(post("/invite/create", buildJsonObject {
        put("minutes", minutes)
        put("manual", true)
    })))

    suspend fun joinInvite(code: String): InviteCode? = room(post("/invite/join", buildJsonObject {
        put("code", code)
        put("manual", true)
    }))

    suspend fun roomAction(invite: InviteCode, action: String): InviteCode? = room(post("/invite/room", buildJsonObject {
        put("code", invite.code)
        put("action", action)
        if (action == "ready") put("ready", !invite.ready)
        if (action == "start" || action == "kick") put("guest", requireNotNull(invite.guest))
    }))

    suspend fun cancelInvite() { post("/invite/cancel") }

    suspend fun send(match: String, packet: String) {
        post("/match/send", buildJsonObject {
            put("match", match)
            put("packet", Json.parseToJsonElement(packet))
        })
    }

    suspend fun leave(match: String) { post("/match/leave", buildJsonObject { put("match", match) }) }

    suspend fun matchState(): MatchState? {
        val reply = post("/match/state")
        val id = reply.string("match")?.takeIf { it.isNotEmpty() } ?: return null
        val minutes = reply.int("minutes") ?: 5
        val info = MatchInfo(
            id = id,
            host = reply.bool("host") ?: false,
            minutes = minutes,
            open = reply.bool("open") ?: true,
            opponent = reply.obj("opponent")?.let(::player) ?: Player("", ""),
            me = Record.from(reply.obj("me")),
        )
        val clocks = reply.obj("clocks")
        val defaultSeconds = minutes * 60.0
        val moves = (reply["moves"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        return MatchState(
            info = info,
            game = reply.int("game") ?: 1,
            phase = reply.string("phase") ?: "waiting",
            moves = moves,
            white = reply.string("white"),
            whiteClock = clocks?.double("white") ?: defaultSeconds,
            blackClock = clocks?.double("black") ?: defaultSeconds,
        )
    }

    suspend fun leaderboard(minutes: Int, scope: String, limit: Int = 100): Leaderboard {
        val reply = post("/leaderboard", buildJsonObject {
            put("minutes", minutes)
            put("scope", scope)
            put("limit", limit)
        })
        return Leaderboard(
            entries = reply.list("entries").map(::player),
            me = reply.obj("me")?.let(::player),
            total = reply.int("total") ?: 0,
        )
    }

    suspend fun search(alias: String, minutes: Int): List<Player> {
        val query = alias.trim().take(40)
        if (query.isEmpty()) return emptyList()
        val players = post("/players/search", buildJsonObject { put("alias", query) }).list("players").map(::player)
        val ratings = try {
            records(minutes, players.map { it.id })
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
        return players.map { it.copy(record = ratings[it.id]?.record ?: it.record) }
    }

    suspend fun records(minutes: Int, ids: List<String>): Map<String, Player> {
        if (ids.isEmpty()) return emptyMap()
        val reply = post("/records", buildJsonObject {
            put("minutes", minutes)
            put("ids", buildJsonArray { ids.take(100).forEach { add(JsonPrimitive(it)) } })
        })
        return reply.obj("records").orEmpty().mapNotNull { (id, value) ->
            val entry = value as? JsonObject ?: return@mapNotNull null
            id to player(entry).copy(id = id)
        }.toMap()
    }

    suspend fun here(status: String, minutes: Int?): List<FriendInvite> =
        post("/here", buildJsonObject {
            put("status", status)
            if (minutes != null) put("minutes", minutes)
        }).list("invites").map(::invite)

    suspend fun gone() { post("/gone") }

    /** Everybody on screen now: account → (status, minutes). */
    suspend fun online(): Map<String, Pair<String, Int?>> =
        post("/online").list("players").associate { it.string("id").orEmpty() to (it.string("status").orEmpty() to it.int("minutes")) }

    suspend fun friends(): Friends {
        val reply = post("/friends")
        return Friends(
            friends = reply.list("friends").map(::player),
            incoming = reply.list("incoming").map(::player),
            outgoing = reply.list("outgoing").map(::player),
            invites = reply.list("invites").map(::invite),
        )
    }

    suspend fun history(offset: Int, account: String, alias: String): HistoryPage {
        val reply = post("/history", buildJsonObject { put("offset", offset) })
        return HistoryPage(reply.list("games").mapNotNull { it.savedGame(account, alias) }, reply.int("nextOffset") ?: offset)
    }

    suspend fun requestFriend(id: String) { post("/friends/request", buildJsonObject { put("to", id) }) }
    suspend fun acceptFriend(id: String) { post("/friends/accept", buildJsonObject { put("from", id) }) }
    suspend fun removeFriend(id: String) { post("/friends/remove", buildJsonObject { put("other", id) }) }
    suspend fun offerGame(id: String, minutes: Int, roomCode: String? = null): Long {
        val reply = post("/friends/invite", buildJsonObject { put("to", id); put("minutes", minutes); roomCode?.let { put("room", it) } })
        return reply.long("until") ?: System.currentTimeMillis() / 1000 + 120
    }
    suspend fun answerOffer(id: String, accept: Boolean): InviteCode? = room(post("/friends/answer", buildJsonObject {
        put("from", id); put("accept", accept); put("manual", true)
    }))
    suspend fun cancelOffer(id: String) { post("/friends/cancel", buildJsonObject { put("to", id) }) }

    // MARK: -

    private suspend fun post(path: String, body: JsonObject = JsonObject(emptyMap()), authorized: Boolean = true): JsonObject =
        call("POST", path, body, authorized = authorized)

    private suspend fun call(
        method: String, path: String, body: JsonObject?, authorized: Boolean = true, timeoutMs: Int = 15_000,
    ): JsonObject {
        val headers = buildMap {
            put("Accept", "application/json")
            put("X-Device-ID", device)
            if (!authorized && reviewAuthorization != null) put("Authorization", reviewAuthorization)
            if (authorized) put("Authorization", "Bearer ${session ?: throw OnlineException(401, "session")}")
        }
        val reply = withTimeout(timeoutMs + 2_000L) { transport.send(method, root + path, headers, body?.toString(), timeoutMs) }
        val json = runCatching { Json.parseToJsonElement(reply.body) as? JsonObject }.getOrNull()
        if (reply.status != 200) throw OnlineException(reply.status, json?.string("error") ?: "http")
        return json ?: throw OnlineException(200, "malformed")
    }

    private fun event(json: JsonObject): OnlineEvent? = when (json.string("type")) {
        "match" -> OnlineEvent.Matched(
            MatchInfo(
                id = json.string("match").orEmpty(),
                host = json.bool("host") ?: false,
                minutes = json.int("minutes") ?: 5,
                open = json.bool("open") ?: true,
                opponent = json.obj("opponent")?.let(::player) ?: Player("", ""),
                me = Record.from(json.obj("me")),
            )
        )
        "packet" -> json["packet"]?.let { OnlineEvent.Packet(json.string("match").orEmpty(), it.toString()) }
        "result" -> OnlineEvent.Result(
            GameResult(
                match = json.string("match").orEmpty(),
                game = json.int("game") ?: 1,
                winner = json.string("winner"),
                reason = json.string("reason").orEmpty(),
                rated = json.bool("rated") ?: false,
                unrated = json.string("unrated"),
                minutes = json.int("minutes") ?: 5,
                delta = json.int("delta") ?: 0,
                record = Record.from(json.obj("record")),
                totals = json.totals(),
            )
        )
        "peer" -> OnlineEvent.Peer(json.string("match").orEmpty(), json.bool("connected") ?: true)
        "matchEnded" -> OnlineEvent.MatchEnded(json.string("match").orEmpty())
        "seekEnded" -> OnlineEvent.SeekEnded(json.string("reason").orEmpty())
        "friends" -> OnlineEvent.FriendsChanged
        "inviteDeclined" -> OnlineEvent.Declined(json.string("from").orEmpty())
        "invite" -> OnlineEvent.Invited(FriendInvite(json.string("from").orEmpty(), json.string("alias").orEmpty(), json.int("minutes") ?: 5))
        else -> null
    }

    private fun player(json: JsonObject) = Player(
        id = json.string("id").orEmpty(),
        alias = json.string("alias").orEmpty(),
        record = Record.from(json),
        rank = json.int("rank"),
    )

    private fun invite(json: JsonObject) = FriendInvite(json.string("id").orEmpty(), json.string("alias").orEmpty(), json.int("minutes") ?: 5)
}

internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
internal fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.list(key: String): List<JsonObject> = (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

private fun JsonObject.totals(): List<Int>? = (this["totals"] as? JsonArray)
    ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.takeIf { it.size == 3 }
