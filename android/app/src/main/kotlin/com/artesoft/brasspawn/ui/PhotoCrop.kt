package com.artesoft.brasspawn.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private suspend fun detectCorners(bitmap: Bitmap): List<Offset>? = withContext(Dispatchers.Default) {
    val scale = minOf(1f, 256f / maxOf(bitmap.width, bitmap.height))
    val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(bitmap, width, height, true)
    val gray = IntArray(width * height)
    small.getPixels(gray, 0, width, 0, 0, width, height)
    if (small !== bitmap) small.recycle()
    for (i in gray.indices) {
        val rgb = gray[i]
        gray[i] = (77 * (rgb shr 16 and 255) + 150 * (rgb shr 8 and 255) + 29 * (rgb and 255)) shr 8
    }
    boardPhotoCorners(gray, width, height)
}

@Composable
internal fun PhotoCrop(bitmap: Bitmap, onCrop: (Bitmap) -> Unit, onCancel: () -> Unit) {
    var corners by remember(bitmap) {
        mutableStateOf(listOf(Offset(.12f, .12f), Offset(.88f, .12f), Offset(.88f, .88f), Offset(.12f, .88f)))
    }
    var touched by remember(bitmap) { mutableStateOf(false) }
    var detected by remember(bitmap) { mutableStateOf(false) }
    var dragging by remember(bitmap) { mutableStateOf<Int?>(null) }
    LaunchedEffect(bitmap) {
        val found = detectCorners(bitmap)
        if (!touched && found != null) {
            corners = found
            detected = true
        }
    }
    Body(if (detected) t("photo.foundBoard", "Board found. Drag a handle if any corner is not on it.")
        else t("photo.dragCorners", "Drag the four handles onto the corners of the board."))
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    BoxWithConstraints(Modifier.fillMaxWidth().height(330.dp), contentAlignment = Alignment.Center) {
        val aspect = bitmap.width.toFloat() / bitmap.height
        val photoWidth = minOf(maxWidth, maxHeight * aspect)
        Canvas(Modifier.size(photoWidth, photoWidth / aspect).pointerInput(bitmap) {
            detectDragGestures(
                onDragStart = { point ->
                    val nearest = corners.indices.minBy { i ->
                        (Offset(corners[i].x * size.width, corners[i].y * size.height) - point).getDistanceSquared()
                    }
                    touched = true
                    dragging = nearest
                },
                onDragEnd = { dragging = null },
                onDragCancel = { dragging = null },
            ) { change, _ ->
                val index = dragging ?: return@detectDragGestures
                change.consume()
                val point = Offset((change.position.x / size.width).coerceIn(0f, 1f),
                    (change.position.y / size.height).coerceIn(0f, 1f))
                corners = corners.toMutableList().also { it[index] = point }
            }
        }) {
            val pixels = IntSize(size.width.roundToInt(), size.height.roundToInt())
            drawImage(image, dstSize = pixels)
            val handles = corners.map { Offset(it.x * size.width, it.y * size.height) }
            for (i in handles.indices) {
                drawLine(Theatre.brass, handles[i], handles[(i + 1) % 4], 1.5.dp.toPx())
                drawCircle(Theatre.brass.copy(alpha = if (dragging == i) .45f else .2f), 15.dp.toPx(), handles[i])
                drawCircle(Theatre.brass, 15.dp.toPx(), handles[i], style = Stroke(2.dp.toPx()))
            }
            dragging?.let { index ->
                val point = handles[index]
                val radius = minOf(54.dp.toPx(), size.minDimension / 3)
                val inset = radius + 8.dp.toPx()
                val center = Offset(if (point.x > size.width / 2) inset else size.width - inset,
                    if (point.y > size.height / 2) inset else size.height - inset)
                val lens = Path().apply { addOval(Rect(center, radius)) }
                clipPath(lens) {
                    drawCircle(Theatre.ink, radius, center)
                    withTransform({
                        translate(center.x - 2.6f * point.x, center.y - 2.6f * point.y)
                        scale(2.6f, 2.6f, Offset.Zero)
                    }) { drawImage(image, dstSize = pixels) }
                    drawLine(Theatre.brass, center - Offset(radius, 0f), center + Offset(radius, 0f))
                    drawLine(Theatre.brass, center - Offset(0f, radius), center + Offset(0f, radius))
                }
                drawCircle(Theatre.brass, radius, center, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
    val convex = corners.indices.all { i ->
        val a = corners[(i + 1) % 4] - corners[i]
        val b = corners[(i + 2) % 4] - corners[(i + 1) % 4]
        a.x * b.y - a.y * b.x > .0001f
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChipButton(t("photo.backToAI", "AI scan"), Modifier.weight(1f), onClick = onCancel)
        ChipButton(t("photo.read", "Read it"), Modifier.weight(1f), primary = true, enabled = convex) {
            val source = corners.flatMap { listOf(it.x * bitmap.width, it.y * bitmap.height) }.toFloatArray()
            val target = floatArrayOf(0f, 0f, 768f, 0f, 768f, 768f, 0f, 768f)
            val matrix = Matrix()
            if (matrix.setPolyToPoly(source, 0, target, 0, 4)) {
                val output = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(output).drawBitmap(bitmap, matrix, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                onCrop(output)
            }
        }
    }
}
