package com.artesoft.brasspawn.ui

import com.artesoft.brasspawn.chess.PieceColor
import com.artesoft.brasspawn.chess.Position
import org.junit.Assert.*
import org.junit.Test

class ScanPositionTest {
    @Test fun changingTurnClearsOnlyTheObsoleteEnPassantSquare() {
        val scanned = "rnbqkbnr/ppp1pppp/8/3p4/8/8/PPPPPPPP/RNBQKBNR w KQkq d6 0 2"
        assertEquals(scanned, scanFenWithTurn(scanned, "w"))
        val switched = scanFenWithTurn(scanned, "b")
        assertEquals(scanned.replace(" w KQkq d6 ", " b KQkq - "), switched)
        assertEquals(PieceColor.BLACK, Position.fromFen(switched)?.sideToMove)
    }

    @Test fun wrongSideInCheckCanStillBeCorrected() {
        val scanned = "4k3/8/8/8/8/8/8/K3R3 w - - 0 1"
        assertNull(Position.fromFen(scanned))
        assertEquals("Black is in check, so it cannot be White to move.", editorProblem(editablePieces(scanned), scanned, null))
        val corrected = scanFenWithTurn(scanned, "b")
        assertEquals(PieceColor.BLACK, Position.fromFen(corrected)?.sideToMove)
        assertEquals(editablePieces(scanned), editablePieces(corrected))
    }

    @Test fun correctingAnIncompleteDiagramKeepsItsPiecesForTheEditor() {
        val scanned = "8/8/8/8/8/8/8/K7 b - - 0 1"
        assertNull(Position.fromFen(scanFenWithTurn(scanned, "w")))
        assertEquals('K', editablePieces(scanFenWithTurn(scanned, "w")).first())
    }
}
