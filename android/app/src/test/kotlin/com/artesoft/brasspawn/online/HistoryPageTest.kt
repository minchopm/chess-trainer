package com.artesoft.brasspawn.online

import com.artesoft.brasspawn.chess.GameImport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class HistoryPageTest {
    private val row = Json.parseToJsonElement("""
        {"match":"m","game":2,"white":"a","black":"b","whiteAlias":"Anna","blackAlias":"Boris",
         "updated":"2026-01-01T00:00:00Z","winner":"black","reason":"checkmate",
         "moves":["f2f3","e7e5","g2g4","d8h4"]}
    """).jsonObject

    @Test fun archiveReplaysAndScoresFromTheReadersSide() {
        val white = requireNotNull(row.savedGame("a", "Anna"))
        val black = requireNotNull(row.savedGame("b", "Boris"))
        assertEquals("loss", white.result)
        assertEquals("win", black.result)
        assertEquals("Anna — Boris", white.players)
        assertEquals("online-m-2", black.id)
        assertTrue(requireNotNull(GameImport.read(white.notation)).final.isCheckmate)
        assertNull(row.savedGame("c", "Cara"))
    }
}
