package com.artesoft.brasspawn.ui

import com.artesoft.brasspawn.chess.MoveValues
import com.artesoft.brasspawn.chess.Square
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class BoardValueBadgeTest {
    private val formatter = BoardValueFormatter(Locale.US)
    private fun knightBadge(score: Int, format: BoardValueFormatter = formatter) =
        requireNotNull(format.badge(MoveValues(mapOf("g1f3" to score), 53), Square.parse("g1")!!, Square.parse("f3")!!))

    @Test fun boardScoresUseSignedTenthsAndPositionWideLoss() {
        assertEquals("+0.5", knightBadge(53).text)
        assertEquals("+0.4", knightBadge(36).text)
        assertEquals("+0.0", knightBadge(3).text)
        assertEquals("-0,4", knightBadge(-36, BoardValueFormatter(Locale.GERMAN)).text)
        val bands = listOf(53, 38, -7, -97, -297)
        assertEquals(5, bands.map { knightBadge(it).tint }.distinct().size)
        for (next in bands.drop(1)) assertNotEquals(knightBadge(next + 1).tint, knightBadge(next).tint)
    }

    @Test fun promotionPrefersQueenAndDistinguishesLosingMate() {
        val from = Square.parse("e7")!!
        val to = Square.parse("e8")!!
        val scores = mapOf("e7e8n" to -9997, "e7e8q" to 9998)
        assertEquals("#2", formatter.badge(MoveValues(scores, 9998), from, to)?.text)
        assertEquals("-#3", formatter.badge(MoveValues(scores - "e7e8q", -9997), from, to)?.text)
        assertNull(formatter.badge(MoveValues(emptyMap(), 0), from, to))
    }
}
