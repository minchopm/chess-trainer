package com.artesoft.brasspawn.ui

import com.artesoft.brasspawn.chess.GameImport
import com.artesoft.brasspawn.chess.Move
import com.artesoft.brasspawn.chess.Position
import org.junit.Assert.*
import org.junit.Test

class BoardLineTest {
    private val game = requireNotNull(GameImport.read("Nf3 Nf6 Ng1 Ng8 Nf3 Nf6 Ng1 Ng8"))
    private val imported = BoardLine(game.start, game.moves)

    @Test fun repetitionSurvivesImportManualPlayAndRestore() {
        val played = game.moves.fold(BoardLine()) { line, move -> line.play(line.lastPly, move) }
        val legacy = imported.positions.map { it.fen }
        for (line in listOf(imported, played, BoardLine.restore(played.save()), BoardLine.restore(legacy))) {
            assertEquals(8, line.lastPly)
            assertFalse(line.positions[4].isThreefoldRepetition)
            assertTrue(line.positions[8].isThreefoldRepetition)
        }
    }

    @Test fun branchingRetainsOnlyTheSelectedHistory() {
        val earlier = imported.through(4)
        val newMove = requireNotNull(earlier.positions.last().legalMove(requireNotNull(Move.fromUci("e2e4"))))
        val branch = imported.play(4, newMove)
        assertEquals(5, branch.lastPly)
        assertFalse(branch.positions.last().isDraw)
        assertEquals(earlier.moves, branch.moves.take(4))
        assertTrue(imported.positions.last().isDraw)
    }

    @Test fun moveStripNumbersFollowTheStartingPosition() {
        val start = requireNotNull(Position.fromFen(Position.start.fen.replace(" w ", " b ").replace("0 1", "0 37")))
        val first = requireNotNull(start.legalMove(requireNotNull(Move.fromUci("g8f6"))))
        val second = requireNotNull(start.make(first).legalMove(requireNotNull(Move.fromUci("g1f3"))))
        val line = BoardLine(start, listOf(first, second))
        assertEquals("37… Nf6", line.moveLabel(0))
        assertEquals("38. Nf3", line.moveLabel(1))
    }
}
