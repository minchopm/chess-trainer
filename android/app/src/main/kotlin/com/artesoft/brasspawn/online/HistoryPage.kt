package com.artesoft.brasspawn.online

import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.training.SavedGame
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class HistoryPage(val games: List<SavedGame>, val nextOffset: Int)

internal fun JsonObject.savedGame(account: String, alias: String): SavedGame? {
    val match = string("match") ?: return null
    val number = int("game") ?: return null
    val white = string("white") ?: return null
    val black = string("black") ?: return null
    if (account != white && account != black) return null
    val side = if (account == white) "white" else "black"
    val opponent = t("online.opponent", "Opponent")
    val result = when (string("winner")) {
        side -> "win"
        "white", "black" -> "loss"
        else -> if (string("reason") == null || string("unrated") in listOf("void", "aborted")) "*" else "draw"
    }
    return SavedGame(id = "online-$match-$number", white = string("whiteAlias") ?: if (white == account) alias else opponent,
        black = string("blackAlias") ?: if (black == account) alias else opponent, yourColor = side, source = "online",
        playedAt = runCatching { Instant.parse(string("updated")).toEpochMilli() / 1000.0 }.getOrNull() ?: return null,
        notation = (this["moves"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(" "),
        result = result)
}
