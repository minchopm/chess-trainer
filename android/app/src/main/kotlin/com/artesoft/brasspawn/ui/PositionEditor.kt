package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.*
import com.artesoft.brasspawn.data.t

private fun placement(position: Position) = (0 until 64).map { position.pieceAt(Square(it))?.character ?: '.' }.joinToString("")

private fun editablePieces(fen: String): String {
    val ranks = fen.substringBefore(' ').split('/')
    if (ranks.size != 8) return ".".repeat(64)
    val board = StringBuilder(64)
    for (rank in ranks.asReversed()) {
        val row = buildString {
            for (ch in rank) when (ch) {
                in '1'..'8' -> append(".".repeat(ch.digitToInt()))
                in "kqrbnpKQRBNP" -> append(ch)
                else -> return ".".repeat(64)
            }
        }
        if (row.length != 8) return ".".repeat(64)
        board.append(row)
    }
    return board.toString()
}

private fun editorProblem(cells: String, position: Position?): String? {
    for (side in PieceColor.entries) {
        val king = if (side == PieceColor.WHITE) 'K' else 'k'
        val count = cells.count { it == king }
        val color = com.artesoft.brasspawn.match.L.color(side)
        if (count == 0) return t("editor.needsKing", "%@ has no king.", color)
        if (count > 1) return t("editor.oneKing", "%@ has more than one king.", color)
    }
    if ((cells.take(8) + cells.takeLast(8)).any { it.lowercaseChar() == 'p' })
        return t("editor.pawnOnEdge", "A pawn cannot stand on the first or the last rank.")
    for (side in PieceColor.entries) {
        val white = side == PieceColor.WHITE
        val color = com.artesoft.brasspawn.match.L.color(side)
        if (cells.count { it == (if (white) 'P' else 'p') } > 8)
            return t("editor.tooManyPawns", "%@ has more than eight pawns.", color)
        if (cells.count { it.isLetter() && it.isUpperCase() == white } > 16)
            return t("editor.tooManyPieces", "%@ has more than sixteen pieces.", color)
    }
    val white = Square(cells.indexOf('K'))
    val black = Square(cells.indexOf('k'))
    if (kotlin.math.abs(white.file - black.file) <= 1 && kotlin.math.abs(white.rank - black.rank) <= 1)
        return t("editor.kingsTouch", "The kings are standing next to each other.")
    if (position == null) return t("editor.unusable", "This is not a position that can be played.")
    if (position.isInCheck(position.sideToMove.opponent))
        return t("editor.wrongSideInCheck", "%1\$@ is in check, so it cannot be %2\$@ to move.",
            com.artesoft.brasspawn.match.L.color(position.sideToMove.opponent), com.artesoft.brasspawn.match.L.color(position.sideToMove))
    return null
}

@Composable
internal fun PositionEditor(fen: String, reference: android.graphics.Bitmap? = null, cancel: () -> Unit, use: (Position) -> Unit) {
    var cells by rememberSaveable { mutableStateOf(editablePieces(fen)) }
    var white by rememberSaveable { mutableStateOf(fen.split(' ').getOrNull(1) != "b") }
    var rights by rememberSaveable { mutableStateOf(fen.split(' ').getOrNull(2).orEmpty().filter { it in "KQkq" }) }
    var brush by rememberSaveable { mutableStateOf("P") }
    var flipped by rememberSaveable { mutableStateOf(false) }
    val homes = mapOf('K' to (4 to 7), 'Q' to (4 to 0), 'k' to (60 to 63), 'q' to (60 to 56))
    fun available(right: Char): Boolean {
        val (king, rook) = homes.getValue(right)
        return cells[king] == (if (right.isUpperCase()) 'K' else 'k') && cells[rook] == (if (right.isUpperCase()) 'R' else 'r')
    }
    val position = remember(cells, white, rights) {
        val ranks = (7 downTo 0).joinToString("/") { rank ->
            cells.substring(rank * 8, rank * 8 + 8).replace(Regex("\\.+")) { it.value.length.toString() }
        }
        val castles = "KQkq".filter { it in rights && available(it) }.ifEmpty { "-" }
        Position.fromFen(ranks + (if (white) " w " else " b ") + castles + " - 0 1")
    }
    val problem = remember(cells, white, position) { editorProblem(cells, position) }
    BackHandler(onBack = cancel)
    Screen(t("editor.title", "Set the position up"), cancel) {
        BoardScreenLayout(board = {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
                Column {
                    for (row in 0..7) Row(Modifier.fillMaxWidth()) {
                        for (col in 0..7) {
                            val file = if (flipped) 7 - col else col
                            val rank = if (flipped) row else 7 - row
                            val square = Square.of(file, rank)
                            Box(Modifier.weight(1f).aspectRatio(1f)
                                .background(if ((row + col) % 2 == 0) BoardColors.light else BoardColors.dark)
                                .clickable(role = Role.Button) { cells = cells.replaceRange(square.index, square.index + 1, brush); rights = rights.filter(::available) }
                                .semantics { contentDescription = square.name }, contentAlignment = Alignment.Center) {
                                Piece.fromCharacter(cells[square.index])?.let { piece ->
                                    rememberArt(pieceArt(piece, "black"))?.let { art -> Image(art, null, Modifier.fillMaxSize()) }
                                }
                            }
                        }
                    }
                }
            }
        }, panel = {
            reference?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(190.dp)) }
            Label(t("editor.piece", "Piece"))
            for (row in listOf("KQRBNP", "kqrbnp")) Row {
                for (ch in row) {
                    val piece = Piece.fromCharacter(ch)!!
                    Box(Modifier.weight(1f).aspectRatio(1f).border(1.dp, if (brush == ch.toString()) Theatre.brass else Theatre.rule)
                        .clickable(role = Role.Button) { brush = ch.toString() }.semantics { contentDescription = com.artesoft.brasspawn.match.L.color(piece.color) + " " + t("piece.${piece.kind.name.lowercase()}", piece.kind.name.lowercase()) }) {
                        rememberArt(pieceArt(piece, "black"))?.let { Image(it, null, Modifier.fillMaxSize()) }
                    }
                }
            }
            ChipButton(t("editor.erase", "Eraser"), primary = brush == ".", icon = "eraser") { brush = "." }
            Label(t("editor.toMove", "To move"))
            Segmented(listOf(t("color.white", "White"), t("color.black", "Black")), if (white) 0 else 1) { white = it == 0 }
            val castles = "KQkq".filter(::available)
            if (castles.isNotEmpty()) {
                Label(t("editor.castling", "Castling"))
                for (pair in castles.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (right in pair) {
                        val side = if (right.isUpperCase()) PieceColor.WHITE else PieceColor.BLACK
                        val name = (if (right.lowercaseChar() == 'k') "O-O " else "O-O-O ") + com.artesoft.brasspawn.match.L.color(side)
                        ChipButton(name, primary = right in rights) {
                            rights = if (right in rights) rights.replace(right.toString(), "") else rights + right
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ChipButton(t("editor.clear", "Empty board")) { cells = ".".repeat(64); rights = "" }
                ChipButton(t("editor.opening", "Opening")) { cells = placement(Position.start); rights = "KQkq"; white = true }
                ChipButton(t("board.flip", "Flip")) { flipped = !flipped }
            }
            if (problem != null) Body(problem, color = Theatre.warn)
            ChipButton(t("editor.use", "Use this position"), primary = true, enabled = problem == null) { position?.let(use) }
        })
    }
}
