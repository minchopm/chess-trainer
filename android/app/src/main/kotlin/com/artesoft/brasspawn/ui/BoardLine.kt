package com.artesoft.brasspawn.ui

import com.artesoft.brasspawn.chess.Move
import com.artesoft.brasspawn.chess.PieceColor
import com.artesoft.brasspawn.chess.Position

/** Each position retains the moves leading to it, including earlier occurrences of the same board. */
internal class BoardLine private constructor(val positions: List<Position>, val moves: List<Move>) {
    constructor(start: Position = Position.start, moves: List<Move> = emptyList()) :
        this(moves.runningFold(start) { position, move -> position.make(move) }, moves)

    val lastPly get() = moves.size

    fun through(ply: Int): BoardLine {
        val end = ply.coerceIn(0, lastPly)
        return BoardLine(positions.take(end + 1), moves.take(end))
    }

    fun play(ply: Int, move: Move): BoardLine =
        BoardLine(positions.take(ply + 1) + positions[ply].make(move), moves.take(ply) + move)

    fun moveLabel(index: Int): String {
        val before = positions[index]
        val prefix = when {
            before.sideToMove == PieceColor.WHITE -> "${before.fullmoveNumber}. "
            index == 0 -> "${before.fullmoveNumber}… "
            else -> ""
        }
        return prefix + before.san(moves[index])
    }

    fun save() = ArrayList(listOf(positions.first().fen) + moves.map { it.uci })

    companion object {
        fun restore(saved: List<String>): BoardLine {
            val start = saved.firstOrNull()?.let(Position::fromFen) ?: return BoardLine()
            val positions = arrayListOf(start)
            val moves = arrayListOf<Move>()
            for (entry in saved.drop(1)) {
                val before = positions.last()
                // Older saved screens stored one FEN per ply.
                val move = if ('/' in entry) {
                    before.legalMoves().firstOrNull { before.make(it).fen == entry }
                } else Move.fromUci(entry)?.let(before::legalMove)
                if (move == null) break
                positions.add(before.make(move))
                moves.add(move)
            }
            return BoardLine(positions, moves)
        }
    }
}
