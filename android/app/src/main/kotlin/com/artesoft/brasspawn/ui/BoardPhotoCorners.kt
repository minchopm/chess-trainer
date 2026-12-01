package com.artesoft.brasspawn.ui

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.roundToInt

/** Find an enclosing quadrilateral in a small grayscale photograph, in clockwise image order. */
internal fun boardPhotoCorners(gray: IntArray, width: Int, height: Int): List<Offset>? {
    if (width < 16 || height < 16) return null
    val edges = BooleanArray(gray.size)
    val mask = BooleanArray(gray.size)
    for (y in 1 until height - 1) for (x in 1 until width - 1) {
        val i = y * width + x
        edges[i] = abs(gray[i + 1] - gray[i - 1]) + abs(gray[i + width] - gray[i - width]) >= 36
    }
    // A one-pixel join keeps the alternating square boundaries together across small gaps.
    for (y in 1 until height - 1) for (x in 1 until width - 1) {
        val i = y * width + x
        mask[i] = edges[i] || edges[i - 1] || edges[i + 1] || edges[i - width] || edges[i + width]
    }
    val queue = IntArray(gray.size)
    var best: List<Offset>? = null
    var bestScore = 0f
    for (start in mask.indices) {
        if (!mask[start]) continue
        var head = 0
        var tail = 1
        queue[0] = start
        mask[start] = false
        val bounds = IntArray(4) { start }
        while (head < tail) {
            val i = queue[head++]
            val x = i % width
            val y = i / width
            if (x + y < bounds[0] % width + bounds[0] / width) bounds[0] = i
            if (x - y > bounds[1] % width - bounds[1] / width) bounds[1] = i
            if (x + y > bounds[2] % width + bounds[2] / width) bounds[2] = i
            if (x - y < bounds[3] % width - bounds[3] / width) bounds[3] = i
            for (dy in -1..1) for (dx in -1..1) {
                val neighbor = i + dy * width + dx
                if (mask[neighbor]) {
                    mask[neighbor] = false
                    queue[tail++] = neighbor
                }
            }
        }
        if (tail < width + height) continue
        val quad = bounds.map { Offset((it % width).toFloat(), (it / width).toFloat()) }
        val area = quad.indices.sumOf { i ->
            val a = quad[i]
            val b = quad[(i + 1) % 4]
            (a.x * b.y - a.y * b.x).toDouble()
        }.toFloat() / 2
        if (area < width * height * .25f || area > width * height * .95f) continue
        val margin = minOf(width, height) * .02f
        if (quad.all { p -> (p.x <= margin || p.x >= width - 1 - margin) &&
                (p.y <= margin || p.y >= height - 1 - margin) }) continue
        val lengths = quad.indices.map { i -> (quad[i] - quad[(i + 1) % 4]).getDistance() }
        if ((0..1).any { maxOf(lengths[it], lengths[it + 2]) > 3 * minOf(lengths[it], lengths[it + 2]) }) continue
        // Prefer visible squares; a strong continuous outline still works when pieces hide the pattern.
        val score = when {
            hasAlternatingSquares(quad, gray, width, height) -> area + width * height
            hasFourEdges(quad, edges, width, height) -> area
            else -> continue
        }
        if (score <= bestScore) continue
        bestScore = score
        best = quad.map { Offset(it.x / (width - 1), it.y / (height - 1)) }
    }
    return best
}

private fun hasFourEdges(quad: List<Offset>, edges: BooleanArray, width: Int, height: Int): Boolean =
    quad.indices.all { i ->
        val start = quad[i]
        val side = quad[(i + 1) % 4] - start
        (1..15).count { step ->
            val p = start + side * (step / 16f)
            val x = p.x.roundToInt()
            val y = p.y.roundToInt()
            (maxOf(0, y - 2)..minOf(height - 1, y + 2)).any { row ->
                (maxOf(0, x - 2)..minOf(width - 1, x + 2)).any { col -> edges[row * width + col] }
            }
        } >= 13
    }

private fun hasAlternatingSquares(quad: List<Offset>, gray: IntArray, width: Int, height: Int): Boolean {
    fun sample(file: Float, rank: Float): Int {
        val u = file / 8
        val v = rank / 8
        val top = quad[0] * (1 - u) + quad[1] * u
        val bottom = quad[3] * (1 - u) + quad[2] * u
        val p = top * (1 - v) + bottom * v
        return gray[p.y.roundToInt().coerceIn(0, height - 1) * width + p.x.roundToInt().coerceIn(0, width - 1)]
    }
    var consistent = 0
    var reversed = 0
    for (rank in 1..7) for (file in 1..7) {
        val a = sample(file - .28f, rank - .28f)
        val b = sample(file + .28f, rank - .28f)
        val c = sample(file + .28f, rank + .28f)
        val d = sample(file - .28f, rank + .28f)
        val sign = when {
            minOf(a, c) > maxOf(b, d) + 10 -> 1
            minOf(b, d) > maxOf(a, c) + 10 -> -1
            else -> continue
        }
        if (sign == if ((file + rank) % 2 == 0) 1 else -1) consistent++ else reversed++
    }
    return maxOf(consistent, reversed) >= 9 && abs(consistent - reversed) >= 5
}
