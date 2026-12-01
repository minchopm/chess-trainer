package com.artesoft.brasspawn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.*
import androidx.compose.ui.platform.LocalContext
import com.artesoft.brasspawn.data.Settings
import com.artesoft.brasspawn.data.TrainingStore
import com.artesoft.brasspawn.data.t

private fun placement(position: Position) = (0 until 64).map { position.pieceAt(Square(it))?.character ?: '.' }.joinToString("")

internal fun editablePieces(fen: String): String {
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

internal fun editorProblem(cells: String, fen: String, position: Position?): String? {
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
    if (position == null) {
        val fields = fen.trim().split(Regex("\\s+")).toMutableList()
        if (fields.size >= 4 && fields[1] in listOf("w", "b")) {
            fields[1] = if (fields[1] == "w") "b" else "w"
            val other = Position.fromFen(fields.joinToString(" "))
            if (other != null && other.isInCheck(other.sideToMove)) {
                return t("editor.wrongSideInCheck", "%1\$@ is in check, so it cannot be %2\$@ to move.",
                    com.artesoft.brasspawn.match.L.color(other.sideToMove), com.artesoft.brasspawn.match.L.color(other.sideToMove.opponent))
            }
        }
        return t("editor.unusable", "This is not a position that can be played.")
    }
    return null
}

@Composable
internal fun PlacementBoard(cells: String, flipped: Boolean, onSquare: ((Square) -> Unit)? = null) {
    val context = LocalContext.current
    val appearance = TrainingStore.shared(context).progress.appearance
    val set = Settings.shared(context).darkSet
    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Column(Modifier.clip(RoundedCornerShape(4.dp))) {
            for (row in 0..7) Row(Modifier.fillMaxWidth()) {
                for (col in 0..7) {
                    val square = Square.of(if (flipped) 7 - col else col, if (flipped) row else 7 - row)
                    val tap = if (onSquare == null) Modifier else Modifier.clickable(role = Role.Button) { onSquare(square) }
                        .semantics { contentDescription = square.name }
                    ThemedSquare(appearance.board, (row + col) % 2 == 0, appearance.lightTone, set,
                        Piece.fromCharacter(cells[square.index]), Modifier.weight(1f).aspectRatio(1f).then(tap), pieceFraction = .88f)
                }
            }
        }
    }
}

@Composable
internal fun PositionEditor(fen: String, reference: android.graphics.Bitmap? = null, initiallyFlipped: Boolean = false, cancel: () -> Unit, use: (Position) -> Unit) {
    var cells by rememberSaveable { mutableStateOf(editablePieces(fen)) }
    var white by rememberSaveable { mutableStateOf(fen.split(' ').getOrNull(1) != "b") }
    var rights by rememberSaveable { mutableStateOf(fen.split(' ').getOrNull(2).orEmpty().filter { it in "KQkq" }) }
    var brush by rememberSaveable { mutableStateOf("P") }
    var flipped by rememberSaveable { mutableStateOf(initiallyFlipped) }
    val context = LocalContext.current
    val appearance = TrainingStore.shared(context).progress.appearance
    val set = Settings.shared(context).darkSet
    val tint = lightPieceTint(appearance.lightTone)
    val homes = mapOf('K' to (4 to 7), 'Q' to (4 to 0), 'k' to (60 to 63), 'q' to (60 to 56))
    fun available(right: Char): Boolean {
        val (king, rook) = homes.getValue(right)
        return cells[king] == (if (right.isUpperCase()) 'K' else 'k') && cells[rook] == (if (right.isUpperCase()) 'R' else 'r')
    }
    val editedFen = remember(cells, white, rights) {
        val ranks = (7 downTo 0).joinToString("/") { rank ->
            cells.substring(rank * 8, rank * 8 + 8).replace(Regex("\\.+")) { it.value.length.toString() }
        }
        val castles = "KQkq".filter { it in rights && available(it) }.ifEmpty { "-" }
        ranks + (if (white) " w " else " b ") + castles + " - 0 1"
    }
    val position = remember(editedFen) { Position.fromFen(editedFen) }
    val problem = remember(editedFen) { editorProblem(cells, editedFen, position) }
    BackHandler(onBack = cancel)
    Screen(t("editor.title", "Set the position up"), cancel, maxWidth = readingWidth) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 340.dp).fillMaxWidth()) {
                PlacementBoard(cells, flipped) { square ->
                    val next = if (cells[square.index] == brush.single()) "." else brush
                    cells = cells.replaceRange(square.index, square.index + 1, next)
                    rights = rights.filter(::available)
                }
            }
            reference?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(190.dp)) }
            Label(t("editor.piece", "Piece"))
            for (row in listOf("KQRBNP", "kqrbnp")) Row {
                for (ch in row) {
                    val piece = Piece.fromCharacter(ch)!!
                    Box(Modifier.weight(1f).aspectRatio(1f).border(1.dp, if (brush == ch.toString()) Theatre.brass else Theatre.rule)
                        .clickable(role = Role.Button) { brush = ch.toString() }.semantics { contentDescription = com.artesoft.brasspawn.match.L.color(piece.color) + " " + t("piece.${piece.kind.name.lowercase()}", piece.kind.name.lowercase()) }) {
                        ThemedPiece(piece, set, tint, Modifier.fillMaxSize())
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ChipButton(t("common.cancel", "Cancel"), onClick = cancel)
                ChipButton(t("editor.use", "Use this position"), primary = true, enabled = problem == null) { position?.let(use) }
            }
        }
    }
}
