package com.artesoft.brasspawn.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.artesoft.brasspawn.chess.Position
import com.artesoft.brasspawn.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private fun decodePhoto(context: Context, uri: Uri): Bitmap {
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val ratio = minOf(1.0, 1280.0 / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()), maxOf(1, (info.size.height * ratio).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    options.inJustDecodeBounds = false
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 1600) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    return requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
}

@Composable
fun ScanScreen(navigator: Navigator) {
    val context = LocalContext.current
    val billing = Billing.shared(context)
    if (!billing.hasAccess) { Purchases(navigator); return }
    var uri by rememberSaveable { mutableStateOf<String?>(null) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var fen by rememberSaveable { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf<Bitmap?>(null) }
    var edit by remember { mutableStateOf(false) }
    var blackBottom by rememberSaveable { mutableStateOf(false) }
    var quota by rememberSaveable { mutableStateOf("") }
    val cameraUri = remember {
        val file = File(context.cacheDir, "board-camera/capture.jpg")
        file.parentFile?.mkdirs()
        FileProvider.getUriForFile(context, context.packageName + ".photos", file)
    }
    var revision by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
        if (picked != null) { uri = picked.toString(); revision++ }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) { uri = cameraUri.toString(); revision++ }
    }
    LaunchedEffect(uri, revision) {
        val path = uri ?: return@LaunchedEffect
        image = null
        reference = null; manual = false; quota = ""
        error = ""
        fen = ""
        image = withContext(Dispatchers.IO) { runCatching { decodePhoto(context, Uri.parse(path)) }.getOrNull() }
        if (image == null) error = t("photo.loadFailed", "Could not read the image.")
    }
    LaunchedEffect(reading) {
        val bitmap = image ?: return@LaunchedEffect
        if (!reading) return@LaunchedEffect
        try {
            val result = withContext(Dispatchers.IO) {
                val bytes = ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out); out.toByteArray() }
                val prefs = context.getSharedPreferences("vision", Context.MODE_PRIVATE)
                val id = prefs.getString("install", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("install", it).apply() }
                val body = JSONObject().put("imageBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    .put("mimeType", "image/jpeg").put("clientInstallID", id)
                    .put("playPurchaseToken", billing.purchaseToken).put("playProductId", billing.ownedProduct)
                val connection = URL("https://wpaqi7buvesqegduuamwnwxqmq0mgjut.lambda-url.eu-central-1.on.aws/").openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.connectTimeout = 10000
                    connection.readTimeout = 45000
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray()) }
                    val response = if (connection.responseCode == 200) connection.inputStream else connection.errorStream
                    val result = JSONObject(response.bufferedReader().use { it.readText() })
                    if (!result.has("fen")) error(result.optString("error", "Scan failed"))
                    result
                } finally { connection.disconnect() }
            }
            fen = result.getString("fen")
            blackBottom = result.optString("orientation") == "black"
            result.optJSONObject("quota")?.let { quota = t("photo.scansRemainingToday", "%1\$lld/%2\$lld scans left today",
                it.optInt("remaining"), it.optInt("limit")) }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: Exception) { error = e.localizedMessage.orEmpty() }
        finally { reading = false }
    }
    if (edit) {
        PositionEditor(fen, reference, cancel = { edit = false }) { edited ->
            fen = edited.fen; edit = false; manual = false
        }
        return
    }
    Screen(t("photo.title", "Read a board from a photo"), navigator::back, maxWidth = readingWidth) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ChipButton(t("photo.camera", "Take a photo"), enabled = !reading) { camera.launch(cameraUri) }
            ChipButton(t("photo.choose", "Choose a photo"), enabled = !reading) { picker.launch("image/*") }
            ChipButton(t("photo.pasteImage", "Paste image"), enabled = !reading) {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                val clip = clipboard?.primaryClip
                val picked = (0 until (clip?.itemCount ?: 0)).firstNotNullOfOrNull { i ->
                    clip?.getItemAt(i)?.uri?.takeIf { it.scheme == "content" }
                }
                if (picked != null) { uri = picked.toString(); revision++ }
                else error = t("photo.noClipboardImage", "No image was found on the clipboard.")
            }
            image?.let { bitmap ->
                if (manual) {
                    PhotoCrop(bitmap, onCrop = { reference = it; fen = ""; edit = true }, onCancel = { manual = false })
                } else {
                Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth().height(200.dp))
                ChipButton(t("photo.recognizeAI", "Recognize Position (AI)"), enabled = !reading) { error = ""; reading = true }
                ChipButton(t("photo.manualCrop", "Manual corner crop"), enabled = !reading) { manual = true }
                }
            }
            if (reading) Body(t("photo.recognizing", "Recognizing board…"))
            if (error.isNotBlank()) Body(error)
            if (quota.isNotEmpty()) Body(quota)
            if (fen.isNotEmpty()) {
                TextInput(fen, { fen = it }, "FEN")
                Position.fromFen(fen)?.let { p ->
                    ChessBoard(p, Modifier.fillMaxWidth(), orientation = if (blackBottom) com.artesoft.brasspawn.chess.PieceColor.BLACK else com.artesoft.brasspawn.chess.PieceColor.WHITE)
                    ChipButton(t("board.flip", "Flip")) { blackBottom = !blackBottom }
                }
                ChipButton(t("photo.editPosition", "Edit Position")) { reference = image; edit = true }
                ChipButton(t("photo.playOnBoard", "Play on Board"), enabled = Position.fromFen(fen) != null) { navigator.openBoard(listOf(fen)) }
            }
        }
    }
}
