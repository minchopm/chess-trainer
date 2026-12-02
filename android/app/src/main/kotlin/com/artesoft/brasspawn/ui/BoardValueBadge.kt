package com.artesoft.brasspawn.ui

import androidx.compose.ui.graphics.Color
import com.artesoft.brasspawn.chess.MoveValues
import com.artesoft.brasspawn.chess.Square
import java.text.DecimalFormat
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

internal data class BoardValueBadge(val text: String, val tint: Color)

/** Both boards use the mover's score for the label and the loss against the best move for its tint. */
internal class BoardValueFormatter(locale: Locale) {
    private val distance = NumberFormat.getIntegerInstance(locale)
    private val pawns = (NumberFormat.getNumberInstance(locale) as DecimalFormat).apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 1
        // Keep the locale's bidi marks on signed numbers.
        positivePrefix = negativePrefix.replace(decimalFormatSymbols.minusSign, '+')
        positiveSuffix = negativeSuffix.replace(decimalFormatSymbols.minusSign, '+')
    }

    fun badge(values: MoveValues, from: Square, to: Square): BoardValueBadge? {
        val uci = from.name + to.name
        // All promotion choices land on one square. Show the queen's score first.
        val score = values.score(uci) ?: "qrbn".firstNotNullOfOrNull { values.score(uci + it) } ?: return null
        val text = if (abs(score) >= 9000) {
            val moves = 10_000 - abs(score)
            val mate = if (moves > 0) "#" + distance.format(moves) else "#"
            if (score < 0) pawns.negativePrefix + mate + pawns.negativeSuffix else mate
        } else {
            pawns.format(java.math.BigDecimal.valueOf(score.toLong(), 2))
        }
        val loss = values.best - score
        val tint = when {
            loss < 15 -> Color(0.16f, 0.55f, 0.24f)
            loss < 60 -> Color(0.35f, 0.52f, 0.22f)
            loss < 150 -> Color(0.72f, 0.55f, 0.13f)
            loss < 350 -> Color(0.75f, 0.38f, 0.14f)
            else -> Color(0.68f, 0.22f, 0.18f)
        }
        return BoardValueBadge(text, tint)
    }
}
