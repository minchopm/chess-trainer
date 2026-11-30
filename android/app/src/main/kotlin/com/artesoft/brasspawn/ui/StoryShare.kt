package com.artesoft.brasspawn.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.PixelCopy
import androidx.core.content.FileProvider
import com.artesoft.brasspawn.data.t
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Shares the board as the reader saw it, including the rendered 3D pieces. */
internal suspend fun shareStory(context: Context, board: Rect?, occasion: String, title: String, url: String, caption: String) {
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
    val captured = if (board != null && board.width() > 0 && kotlin.math.abs(board.height() - board.width()) <= 2 && activity != null) {
        suspendCancellableCoroutine<Bitmap?> { continuation ->
            val bitmap = Bitmap.createBitmap(972, 972, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(activity.window, board, bitmap, { result ->
                    if (result == PixelCopy.SUCCESS && continuation.isActive) continuation.resume(bitmap)
                    else {
                        bitmap.recycle()
                        if (continuation.isActive) continuation.resume(null)
                    }
                }, Handler(Looper.getMainLooper()))
            } catch (_: IllegalArgumentException) {
                bitmap.recycle()
                continuation.resume(null)
            }
        }
    } else null
    val image = if (captured == null) null else withContext(Dispatchers.IO) {
        val card = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(card)
            canvas.drawColor(0xff101114.toInt())
            fun text(value: String, y: Float, size: Float, color: Int, lines: Int, bold: Boolean = false) {
                val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    textSize = size
                    typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                }
                val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, 972)
                    .setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
                canvas.save()
                canvas.translate(54f, y)
                layout.draw(canvas)
                canvas.restore()
            }
            text(occasion.uppercase(), 44f, 26f, 0xffc79f60.toInt(), 1)
            text(title, 96f, 52f, 0xfff1e9dc.toInt(), 2, true)
            canvas.drawBitmap(captured, null, Rect(54, 239, 1026, 1211), Paint(Paint.FILTER_BITMAP_FLAG))
            text(listOf(caption, t("about.brassPawn", "Brass Pawn") + " · brasspawn.com").filter { it.isNotBlank() }.joinToString("     "),
                1261f, 26f, 0xffc9c3b8.toInt(), 1)
            val directory = File(context.cacheDir, "story-share").apply { mkdirs() }
            directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
            val file = File.createTempFile("brass-pawn-", ".png", directory)
            file.outputStream().use { stream -> check(card.compress(Bitmap.CompressFormat.PNG, 100, stream)) }
            FileProvider.getUriForFile(context, context.packageName + ".photos", file)
        } catch (_: java.io.IOException) { null }
        finally { captured.recycle(); card.recycle() }
    }
    val send = Intent(Intent.ACTION_SEND).setType(if (image == null) "text/plain" else "image/png")
        .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, "$title — $url")
    if (image != null) {
        send.putExtra(Intent.EXTRA_STREAM, image).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(title, image)
    }
    context.startActivity(Intent.createChooser(send, title))
}
