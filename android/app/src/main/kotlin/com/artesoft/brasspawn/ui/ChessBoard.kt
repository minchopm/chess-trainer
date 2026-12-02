package com.artesoft.brasspawn.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ColorMatrix
import com.artesoft.brasspawn.training.BoardStyle
import com.artesoft.brasspawn.training.LightTone
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.chess.Move
import com.artesoft.brasspawn.chess.MoveValues
import com.artesoft.brasspawn.chess.Piece
import com.artesoft.brasspawn.chess.PieceColor
import com.artesoft.brasspawn.chess.PieceKind
import com.artesoft.brasspawn.chess.Position
import com.artesoft.brasspawn.chess.Square
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.engine.EngineException
import com.artesoft.brasspawn.engine.StockfishEngine
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** Colours for the board, chosen to read on the photographed wood. */
object BoardColors {
    val light = Color(0xFFE9D2A6)
    val dark = Color(0xFF8A6238)
    val lastMove = Color(1.0f, 0.839f, 0.361f, 0.5f)
    val selection = Color(0.851f, 0.643f, 0.255f, 0.52f)
    val check = Color(0.851f, 0.439f, 0.373f)
    /** Unified high-contrast brass indicator with dark rim (matches 3D and iOS 2D/3D). */
    val hint = Color(0.949f, 0.824f, 0.588f, 0.95f)
    val hintRim = Color(0.078f, 0.086f, 0.110f, 0.72f)
    val coachArrow = Color(0.424f, 0.749f, 0.451f)
    val suggestion = Color(0.357f, 0.608f, 0.835f)
    val premove = Color(0.357f, 0.608f, 0.835f, 0.55f)
}

/** An arrow the coach draws: the move it would have played. */
data class BoardArrow(val from: Square, val to: Square, val color: Color = BoardColors.coachArrow)

/** A ring around a square: the first hint names the piece without giving away where it goes. */
data class BoardRing(val square: Square, val color: Color = BoardColors.suggestion)

/** The image of a piece, from the photographed set: light side boxwood, dark side `darkSet`. */
private fun Color.css(): String = "rgba(${(red * 255).toInt()},${(green * 255).toInt()},${(blue * 255).toInt()},$alpha)"

fun pieceArt(piece: Piece, darkSet: String = "black"): String {
    val side = if (piece.color == PieceColor.WHITE) "white" else darkSet
    val kind = when (piece.kind) {
        PieceKind.KING -> "king"
        PieceKind.QUEEN -> "queen"
        PieceKind.BISHOP -> "bishop"
        PieceKind.KNIGHT -> "knight"
        PieceKind.ROOK -> "rook"
        PieceKind.PAWN -> "pawn"
    }
    return "pieces/$side-$kind.png"
}

internal fun classicPiece(piece: Piece): ImageBitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.SERIF
        textAlign = android.graphics.Paint.Align.CENTER
        textSize = 112f
    }
    val glyph = "♟♞♝♜♛♚"[piece.kind.ordinal].toString() + "\uFE0E"
    val bounds = android.graphics.Rect()
    paint.getTextBounds(glyph, 0, glyph.length, bounds)
    val baseline = 64f - (bounds.top + bounds.bottom) / 2f
    val white = piece.color == PieceColor.WHITE
    paint.style = android.graphics.Paint.Style.STROKE
    paint.strokeWidth = 2.5f
    paint.color = if (white) android.graphics.Color.BLACK else android.graphics.Color.LTGRAY
    canvas.drawText(glyph, 64f, baseline, paint)
    paint.style = android.graphics.Paint.Style.FILL
    paint.color = if (white) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    canvas.drawText(glyph, 64f, baseline, paint)
    return bitmap.asImageBitmap()
}

/**
 * The board, read from above.
 *
 * It shows a position and, when `legalMoves` is not empty, lets the player
 * make one of them: tap a piece then a square, or drag the piece there. A
 * pawn reaching the last rank asks what it becomes. The board never changes
 * the position itself — it reports the move and the owner decides.
 */
@Composable
fun ChessBoard(
    position: Position,
    modifier: Modifier = Modifier,
    orientation: PieceColor = PieceColor.WHITE,
    legalMoves: List<Move> = emptyList(),
    lastMove: Pair<Square, Square>? = null,
    rings: List<BoardRing> = emptyList(),
    arrows: List<BoardArrow> = emptyList(),
    showCoordinates: Boolean = com.artesoft.brasspawn.data.Settings.shared(LocalContext.current).coordinates,
    darkSet: String = com.artesoft.brasspawn.data.Settings.shared(LocalContext.current).darkSet,
    showValues: Boolean = false,
    premoveSquares: List<Square> = emptyList(),
    flatPreview: Boolean = false,
    onMove: (Move) -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    val pieces = remember(darkSet) {
        buildMap {
            for (color in PieceColor.entries) for (kind in PieceKind.entries) {
                val piece = Piece.of(color, kind)
                val art = if (darkSet == "glyph") classicPiece(piece) else Art.load(context, pieceArt(piece, darkSet))
                if (art != null) put(piece, art)
            }
        }
    }
    val lightWood = rememberArt("board/wood-light.png")
    val darkWood = rememberArt("board/wood-dark.png")
    val measurer = rememberTextMeasurer()

    var selected by remember { mutableStateOf<Square?>(null) }
    var dragging by remember { mutableStateOf<Square?>(null) }
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    var promotion by remember { mutableStateOf<List<Move>?>(null) }
    val moves by rememberUpdatedState(legalMoves)
    val report by rememberUpdatedState(onMove)
    val side by rememberUpdatedState(orientation)

    val evaluatesMoves = showValues && legalMoves.isNotEmpty()
    var values by remember(position, evaluatesMoves) { mutableStateOf<MoveValues?>(null) }
    LaunchedEffect(position, evaluatesMoves) {
        if (!evaluatesMoves) return@LaunchedEffect
        try {
            val analysis = StockfishEngine.shared(context).analyse(position.fen, 10, 900, position.legalMoves().size)
            val scores = analysis.lines.mapNotNull { line -> line.bestMove?.let { it to line.score.comparable } }.toMap()
            values = MoveValues(scores, scores.values.maxOrNull() ?: 0)
        } catch (_: EngineException) {}
    }
    val locale = Locale.getDefault()
    val formatter = remember(locale) { BoardValueFormatter(locale) }
    val labelStyle = LocalFaces.current.figures(color = Color.White).copy(fontWeight = FontWeight.Bold)
    val labels = remember(values, selected, dragging, legalMoves, formatter) {
        val scores = values
        val from = dragging ?: selected
        if (scores == null || from == null) emptyMap() else legalMoves.asSequence()
            .filter { it.from == from }.map { it.to }.distinct()
            .mapNotNull { to -> formatter.badge(scores, from, to)?.let { to to it } }.toMap()
    }

    // A new position ends whatever was half done on the old one.
    LaunchedEffect(position) {
        selected = null
        dragging = null
        promotion = null
    }

    // The piece that just moved slides in from where it came.
    val slide = remember { Animatable(1f) }
    LaunchedEffect(lastMove, position) {
        if (lastMove != null) {
            slide.snapTo(0f)
            slide.animateTo(1f, tween(140))
        }
    }

    fun attempt(from: Square, to: Square) {
        val candidates = moves.filter { it.from == from && it.to == to }
        when {
            candidates.isEmpty() -> Unit
            candidates.size == 1 -> report(candidates[0])
            else -> promotion = candidates
        }
    }

    // The chessboard itself is never mirrored in right-to-left locales: a1 is always at the bottom-left for White.
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
    ) {
    BoxWithConstraints(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(6.dp))
            .semantics {
                contentDescription = t("play.board", "Board")
                stateDescription = com.artesoft.brasspawn.match.L.color(position.sideToMove) +
                    (selected?.let { " · ${it.name}" } ?: "")
                if (promotion == null) {
                    val from = selected
                    customActions = if (from == null) legalMoves.map { it.from }.distinct().map { origin ->
                        val kind = position.pieceAt(origin)?.kind
                        val piece = kind?.let { t("piece.${it.name.lowercase()}", it.name.lowercase()) }.orEmpty()
                        CustomAccessibilityAction("${origin.name} $piece".trim()) { selected = origin; true }
                    } else {
                        legalMoves.filter { it.from == from }.map { it.to }.distinct().map { target ->
                            CustomAccessibilityAction("${from.name} – ${target.name}") {
                                selected = null
                                attempt(from, target)
                                true
                            }
                        } + CustomAccessibilityAction(t("common.back", "Back")) { selected = null; true }
                    }
                }
            }
    ) {
        val look = com.artesoft.brasspawn.data.TrainingStore.shared(context).progress.appearance
        val tint = lightPieceTint(look.lightTone)
        var rendererFailed by remember(look.dimension) { mutableStateOf(false) }
        val rim = if (showCoordinates) maxOf(12.dp, maxWidth * 0.052f).coerceAtMost(maxWidth / 2) else 0.dp
        if (!flatPreview && look.dimension.isDimensional && !rendererFailed) {
            val board = org.json.JSONObject().apply {
                put("fen", position.fen)
                put("flip", orientation == PieceColor.BLACK)
                put("coordinates", showCoordinates)
                put("movable", org.json.JSONArray(legalMoves.map { it.from.name }.distinct()))
                put("carving", look.carving.rawValue)
                lastMove?.let { put("last", org.json.JSONObject().put("from", it.first.name).put("to", it.second.name)) }
                put("labels", org.json.JSONObject().apply {
                    for ((square, badge) in labels) {
                        put(square.name, org.json.JSONObject().put("text", badge.text).put("color", badge.tint.css()))
                    }
                })
                val dests = legalMoves.filter { it.from == selected }.map { it.to }.distinct().filterNot(labels::containsKey)
                put("dots", org.json.JSONArray(dests.filter { position.pieceAt(it) == null }.map { it.name }))
                put("captures", org.json.JSONArray(dests.filter { position.pieceAt(it) != null }.map { it.name }))
                put("premoves", org.json.JSONArray(premoveSquares.distinct().map { it.name }))
                selected?.let { put("selected", it.name) }
                put("rings", org.json.JSONArray(rings.map { org.json.JSONObject().put("square", it.square.name).put("color", it.color.css()) }))
                put("arrows", org.json.JSONArray(arrows.map { org.json.JSONObject().put("from", it.from.name).put("to", it.to.name).put("color", it.color.css()) }))
            }
            RoundBoard(Modifier.fillMaxSize(), board, onSquare = { target ->
                val from = selected
                if (from != null && moves.any { it.from == from && it.to == target }) {
                    selected = null
                    attempt(from, target)
                } else selected = target.takeIf { it != from && moves.any { move -> move.from == target } }
            }, onMove = { from, to -> selected = null; attempt(from, to) },
                onFailure = { rendererFailed = true })
        } else Canvas(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    if (showCoordinates) drawCoordinates(rim.toPx(), orientation, measurer)
                }
                .padding(start = rim, bottom = rim)
                .clip(RoundedCornerShape(6.dp))
                .pointerInput(flatPreview) {
                    if (flatPreview) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val cell = size.width / 8f
                        val start = squareAt(down.position, cell, side) ?: return@awaitEachGesture
                        val ownPiece = moves.any { it.from == start }
                        var moved = false
                        if (ownPiece) {
                            dragging = start
                            dragAt = down.position
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                val end = squareAt(change.position, cell, side)
                                val from = dragging
                                dragging = null
                                when {
                                    // Dragged to another square: that is the move.
                                    from != null && moved && end != null && end != from -> {
                                        selected = null
                                        attempt(from, end)
                                    }
                                    // Tapped a square the selected piece can go to.
                                    selected != null && end != null && moves.any { it.from == selected && it.to == end } -> {
                                        val origin = selected!!
                                        selected = null
                                        attempt(origin, end)
                                    }
                                    // Tapped a piece that can move: select it (or let go of it).
                                    ownPiece -> selected = if (selected == start) null else start
                                    else -> selected = null
                                }
                                break
                            }
                            if (dragging != null) {
                                val delta = change.positionChange()
                                if (hypot(change.position.x - down.position.x, change.position.y - down.position.y) > cell * 0.18f) moved = true
                                if (delta != Offset.Zero) {
                                    dragAt = change.position
                                    change.consume()
                                }
                            }
                        }
                    }
                }
        ) {
            val cell = size.width / 8f
            drawSquares(cell, look.board, look.lightTone, lightWood, darkWood, tint)

            fun origin(square: Square): Offset {
                val file = if (orientation == PieceColor.WHITE) square.file else 7 - square.file
                val rank = if (orientation == PieceColor.WHITE) 7 - square.rank else square.rank
                return Offset(file * cell, rank * cell)
            }
            fun fill(square: Square, color: Color) = drawRect(color, origin(square), Size(cell, cell))

            lastMove?.let { (from, to) ->
                fill(from, BoardColors.lastMove)
                fill(to, BoardColors.lastMove)
            }
            premoveSquares.distinct().forEach { fill(it, BoardColors.premove) }
            (dragging ?: selected)?.let { fill(it, BoardColors.selection) }
            if (position.isCheck) position.king(position.sideToMove)?.let { king ->
                val centre = origin(king) + Offset(cell / 2, cell / 2)
                drawCircle(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(BoardColors.check, BoardColors.check.copy(alpha = 0.55f), Color.Transparent), centre, cell * 0.62f,
                    ),
                    cell * 0.62f, centre,
                )
            }

            // Pieces, the moving one last so it passes over the others.
            val sliding = lastMove?.takeIf { slide.value < 1f }
            for (index in 0 until 64) {
                val square = Square(index)
                val piece = position.pieceAt(square) ?: continue
                if (square == dragging || square == sliding?.second) continue
                drawPiece(pieces[piece], origin(square), cell, tint.takeIf { piece.color == PieceColor.WHITE })
            }
            sliding?.let { (from, to) ->
                position.pieceAt(to)?.let { piece ->
                    val a = origin(from)
                    val b = origin(to)
                    drawPiece(pieces[piece], a + (b - a) * slide.value, cell, tint.takeIf { piece.color == PieceColor.WHITE })
                }
            }

            // Where the chosen piece may go.
            (dragging ?: selected)?.let { from ->
                for (square in moves.filter { it.from == from }.map { it.to }.distinct()) {
                    if (square in labels) continue
                    val centre = origin(square) + Offset(cell / 2, cell / 2)
                    if (position.pieceAt(square) != null) {
                        drawCircle(BoardColors.hintRim, cell * 0.405f, centre, style = Stroke(cell * 0.115f))
                        drawCircle(BoardColors.hint, cell * 0.405f, centre, style = Stroke(cell * 0.068f))
                    } else {
                        drawCircle(BoardColors.hintRim, cell * 0.17f, centre)
                        drawCircle(BoardColors.hint, cell * 0.13f, centre)
                    }
                }
            }

            for (ring in rings) {
                val centre = origin(ring.square) + Offset(cell / 2, cell / 2)
                drawCircle(ring.color.copy(alpha = 0.92f), cell * 0.42f, centre, style = Stroke(cell * 0.08f))
            }
            for (arrow in arrows) drawArrow(origin(arrow.from) + Offset(cell / 2, cell / 2), origin(arrow.to) + Offset(cell / 2, cell / 2), cell, arrow.color)

            for ((square, badge) in labels) {
                val text = measurer.measure(badge.text, labelStyle.copy(fontSize = (cell * .24f).toSp()), maxLines = 1)
                val padX = cell * .07f
                val padY = cell * .03f
                val size = Size(text.size.width + 2 * padX, text.size.height + 2 * padY)
                val at = origin(square) + Offset((cell - size.width) / 2, cell * .96f - size.height)
                drawRoundRect(badge.tint.copy(alpha = .92f), at, size, CornerRadius(size.height / 2))
                drawText(text, topLeft = at + Offset(padX, padY))
            }
            dragging?.let { from ->
                position.pieceAt(from)?.let { piece ->
                    // Lifted: a little larger, and above the finger so it can be seen.
                    val lifted = cell * 1.35f
                    drawPiece(pieces[piece], Offset(dragAt.x - lifted / 2, dragAt.y - lifted * 0.85f), lifted, tint.takeIf { piece.color == PieceColor.WHITE })
                }
            }
        }

        promotion?.let { choices ->
            Box(
                Modifier.fillMaxSize().background(Theatre.ink.copy(alpha = 0.6f)).clickable { promotion = null },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp)).background(Theatre.ink3)
                        .border(1.dp, Theatre.brass.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .padding(10.dp)
                        .semantics { contentDescription = t("board.promoteTo", "Promote to") },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (kind in listOf(PieceKind.QUEEN, PieceKind.ROOK, PieceKind.BISHOP, PieceKind.KNIGHT)) {
                        val move = choices.firstOrNull { it.promotion == kind } ?: continue
                        val art = pieces[Piece.of(position.pieceAt(move.from)?.color ?: orientation, kind)] ?: continue
                        Image(
                            art, contentDescription = t("piece.${kind.name.lowercase()}", kind.name.lowercase()),
                            modifier = Modifier.size(58.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                promotion = null
                                report(move)
                            },
                        )
                    }
                }
            }
        }
    }
    }
}

private fun squareAt(point: Offset, cell: Float, orientation: PieceColor): Square? {
    val column = (point.x / cell).toInt()
    val row = (point.y / cell).toInt()
    if (column !in 0..7 || row !in 0..7 || point.x < 0 || point.y < 0) return null
    return if (orientation == PieceColor.WHITE) Square.of(column, 7 - row) else Square.of(7 - column, row)
}

@Composable
internal fun lightPieceTint(tone: LightTone): ColorFilter? = remember(tone) {
    if (tone == LightTone.BOXWOOD) null else {
        val shading = tone.shading
        val lift = (255 * shading.lift).toFloat()
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            shading.multiply.red.toFloat(), 0f, 0f, 0f, lift,
            0f, shading.multiply.green.toFloat(), 0f, 0f, lift,
            0f, 0f, shading.multiply.blue.toFloat(), 0f, lift,
            0f, 0f, 0f, 1f, 0f)))
    }
}

@Composable
internal fun ThemedSquare(style: BoardStyle, light: Boolean, tone: LightTone, set: String, piece: Piece?, modifier: Modifier, pieceFraction: Float = 1f) {
    val rgb = if (light) style.squares.light else style.squares.dark
    val shade = tone.shading
    val mix = shade.multiply
    val color = if (light) com.artesoft.brasspawn.training.Rgb(rgb.red * mix.red + shade.lift, rgb.green * mix.green + shade.lift,
        rgb.blue * mix.blue + shade.lift) else rgb
    val tint = lightPieceTint(tone)
    Box(modifier.background(Color(color.argb)), contentAlignment = Alignment.Center) {
        style.textures?.let { textures ->
            rememberArt("board/" + (if (light) textures.light else textures.dark) + ".png")?.let {
                Image(it, null, Modifier.fillMaxSize(), colorFilter = if (light) tint else null)
            }
        }
        if (piece != null) ThemedPiece(piece, set, tint, Modifier.fillMaxSize(pieceFraction))
    }
}

@Composable
internal fun ThemedPiece(piece: Piece, set: String, tint: ColorFilter?, modifier: Modifier) {
    val art = if (set == "glyph") remember(piece) { classicPiece(piece) } else rememberArt(pieceArt(piece, set))
    art?.let { Image(it, null, modifier, colorFilter = if (piece.color == PieceColor.WHITE) tint else null) }
}

private fun DrawScope.drawSquares(cell: Float, style: BoardStyle, tone: LightTone, light: ImageBitmap?, dark: ImageBitmap?, tint: ColorFilter?) {
    val lightColor = style.squares.light
    val factor = tone.shading
    val shaded = com.artesoft.brasspawn.training.Rgb(lightColor.red * factor.multiply.red + factor.lift,
        lightColor.green * factor.multiply.green + factor.lift, lightColor.blue * factor.multiply.blue + factor.lift)
    val lightFill = Color(shaded.argb)
    val darkFill = Color(style.squares.dark.argb)
    for (row in 0 until 8) for (column in 0 until 8) {
        val isLight = (row + column) % 2 == 0
        val topLeft = Offset(column * cell, row * cell)
        val wood = if (isLight) light else dark
        if (style == BoardStyle.WOOD && wood != null) {
            drawImage(
                wood, dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
                // One pixel over, so no seam shows between squares at fractional sizes.
                dstSize = IntSize(cell.toInt() + 1, cell.toInt() + 1), colorFilter = if (isLight) tint else null, filterQuality = FilterQuality.Medium,
            )
        } else {
            drawRect(if (isLight) lightFill else darkFill, topLeft, Size(cell, cell))
        }
    }
}

private fun DrawScope.drawPiece(image: ImageBitmap?, topLeft: Offset, cell: Float, tint: ColorFilter?) {
    if (image == null) return
    drawImage(
        image, dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
        dstSize = IntSize(cell.toInt(), cell.toInt()), colorFilter = tint, filterQuality = FilterQuality.High,
    )
}

private fun DrawScope.drawCoordinates(rim: Float, orientation: PieceColor, measurer: TextMeasurer) {
    val cell = (size.width - rim) / 8
    val style = androidx.compose.ui.text.TextStyle(
        fontSize = maxOf(7.dp.toPx(), rim * 0.46f).toSp(),
        fontWeight = FontWeight.Medium,
        color = Theatre.ivoryFaint,
    )
    fun label(value: String, x: Float, y: Float) {
        val text = measurer.measure(value, style)
        drawText(text, topLeft = Offset(x - text.size.width / 2f, y - text.size.height / 2f))
    }
    for (i in 0 until 8) {
        val file = if (orientation == PieceColor.WHITE) i else 7 - i
        val rank = if (orientation == PieceColor.WHITE) 8 - i else i + 1
        val centre = (i + 0.5f) * cell
        label(('A' + file).toString(), rim + centre, size.height - rim / 2)
        label(rank.toString(), rim / 2, centre)
    }
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, cell: Float, color: Color) {
    val length = hypot(to.x - from.x, to.y - from.y)
    if (length < 1f) return
    val head = min(cell * 0.42f, length * 0.5f)
    val angle = Math.toDegrees(atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())).toFloat()
    rotate(angle, pivot = from) {
        val start = Offset(from.x + cell * 0.28f, from.y)
        val neck = Offset(from.x + length - head, from.y)
        drawLine(color.copy(alpha = 0.85f), start, neck, strokeWidth = cell * 0.16f, cap = StrokeCap.Round)
        drawPath(
            Path().apply {
                moveTo(from.x + length, from.y)
                lineTo(neck.x, neck.y - head * 0.5f)
                lineTo(neck.x, neck.y + head * 0.5f)
                close()
            },
            color.copy(alpha = 0.92f),
        )
    }
}
