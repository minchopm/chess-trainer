package com.artesoft.brasspawn.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t

@Composable
internal fun PhotoCrop(bitmap: Bitmap, onCrop: (Bitmap) -> Unit, onCancel: () -> Unit) {
    val corners = remember(bitmap) { mutableStateListOf(Offset(.08f,.08f), Offset(.92f,.08f), Offset(.92f,.92f), Offset(.08f,.92f)) }
    Body(t("photo.dragCorners", "Drag the four handles onto the corners of the board."))
    Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)) {
        Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize().pointerInput(bitmap) {
            var index = 0
            detectDragGestures(onDragStart = { p ->
                index = corners.indices.minBy { (Offset(corners[it].x * size.width, corners[it].y * size.height) - p).getDistanceSquared() }
            }) { change, _ ->
                change.consume()
                corners[index] = Offset((change.position.x / size.width).coerceIn(0f,1f), (change.position.y / size.height).coerceIn(0f,1f))
            }
        }) {
            val screen = corners.map { Offset(size.width * it.x, size.height * it.y) }
            for (i in screen.indices) {
                drawLine(Theatre.brassHot, screen[i], screen[(i+1)%4], 2.dp.toPx())
                drawCircle(Theatre.brassHot, 6.dp.toPx(), screen[i])
            }
        }
    }
    val convex = corners.indices.all { i ->
        val a = corners[(i+1)%4] - corners[i]; val b = corners[(i+2)%4] - corners[(i+1)%4]
        a.x*b.y - a.y*b.x > .0001f
    }
    ChipButton(t("photo.read", "Read it"), primary = true, enabled = convex) {
        val source = corners.flatMap { listOf(it.x * bitmap.width, it.y * bitmap.height) }.toFloatArray()
        val target = floatArrayOf(0f,0f, 768f,0f, 768f,768f, 0f,768f)
        val matrix = Matrix()
        if (matrix.setPolyToPoly(source, 0, target, 0, 4)) {
            val output = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(output).drawBitmap(bitmap, matrix, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            onCrop(output)
        }
    }
    ChipButton(t("photo.backToAI", "AI scan"), onClick = onCancel)
}
