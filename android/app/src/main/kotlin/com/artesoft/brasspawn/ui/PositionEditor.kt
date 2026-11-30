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
        val sane = cells.count { it == 'K' } == 1 && cells.count { it == 'k' } == 1 &&
            cells.indices.none { cells[it].lowercaseChar() == 'p' && (it < 8 || it >= 56) } &&
            "Pp".all { pawn -> cells.count { it == pawn } <= 8 } &&
            cells.count { it.isUpperCase() } <= 16 && cells.count { it.isLowerCase() } <= 16
        if (sane) Position.fromFen(ranks + (if (white) " w " else " b ") + castles + " - 0 1") else null
    }
    BackHandler(onBack = cancel)
    Screen(t("editor.title", "Set the position up"), cancel) {
        BoardScreenLayout(board = {
            Column {
                for (row in 0..7) Row(Modifier.fillMaxWidth()) {
                    for (col in 0..7) {
                        val file = if (flipped) 7 - col else col
                        val rank = if (flipped) row else 7 - row
                        val square = Square.of(file, rank)
                        Box(Modifier.weight(1f).aspectRatio(1f)
                            .background(if ((row + col) % 2 == 0) BoardColors.light else BoardColors.dark)
                            .clickable { cells = cells.replaceRange(square.index, square.index + 1, brush); rights = rights.filter(::available) }
                            .semantics { contentDescription = square.name }, contentAlignment = Alignment.Center) {
                            Piece.fromCharacter(cells[square.index])?.let { piece ->
                                rememberArt(pieceArt(piece, "black"))?.let { art -> Image(art, null, Modifier.fillMaxSize()) }
                            }
                        }
                    }
                }
            }
        }, panel = {
            reference?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(190.dp)) }
            for (row in listOf("KQRBNP", "kqrbnp")) Row {
                for (ch in row) {
                    val piece = Piece.fromCharacter(ch)!!
                    Box(Modifier.weight(1f).aspectRatio(1f).border(1.dp, if (brush == ch.toString()) Theatre.brass else Theatre.rule)
                        .clickable { brush = ch.toString() }.semantics { contentDescription = piece.color.name + " " + piece.kind.name }) {
                        rememberArt(pieceArt(piece, "black"))?.let { Image(it, null, Modifier.fillMaxSize()) }
                    }
                }
            }
            ChipButton(t("editor.erase", "Eraser"), primary = brush == ".") { brush = "." }
            Label(t("editor.toMove", "To move"))
            Segmented(listOf(t("color.white", "White"), t("color.black", "Black")), if (white) 0 else 1) { white = it == 0 }
            Label(t("editor.castling", "Castling"))
            Row { for (right in "KQkq") ChipButton(right.toString(), Modifier.weight(1f), primary = right in rights, enabled = available(right)) {
                rights = if (right in rights) rights.replace(right.toString(), "") else rights + right
            } }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ChipButton(t("editor.clear", "Empty board")) { cells = ".".repeat(64); rights = "" }
                ChipButton(t("editor.opening", "Opening")) { cells = placement(Position.start); rights = "KQkq"; white = true }
                ChipButton(t("board.flip", "Flip")) { flipped = !flipped }
            }
            if (position == null) Body(t("editor.unusable", "This is not a position that can be played."))
            ChipButton(t("editor.use", "Use this position"), primary = true, enabled = position != null) { position?.let(use) }
        })
    }
}
