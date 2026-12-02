package com.artesoft.brasspawn.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.Role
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
import com.artesoft.brasspawn.BuildConfig
import com.artesoft.brasspawn.chess.PieceColor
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

internal enum class ScanFailure(val key: String, val fallback: String) {
    FREE("photo.freeLimitReached", "Today's free AI board scan has been used. Upgrade to Brass Pawn Pro for up to 100 scans a day."),
    DAILY("photo.dailyLimitReached", "Daily limit of 100 AI board scans reached. Resets at 00:00 UTC."),
    PURCHASE("photo.purchaseRequired", "Brass Pawn Pro is required for AI board recognition."),
    VERIFY("photo.purchaseVerificationFailed", "Could not verify your Brass Pawn Pro access right now. Please try again in a moment."),
    BUSY("photo.serviceBusy", "Board recognition is busy right now. Please try again in a moment."),
    UNAVAILABLE("photo.serviceUnavailable", "Board recognition is temporarily unavailable. Please try again in a moment."),
    TOO_LARGE("photo.imageTooLarge", "That image is too large to scan. Try a smaller photo or screenshot."),
    IMAGE("photo.invalidImage", "Could not prepare that image for recognition."),
    NETWORK("photo.networkError", "Could not reach the board scanner. Check your connection and try again."),
    RECOGNITION("photo.recognitionFailed", "Could not read a chessboard from that image. Try a clearer angle or adjust the corners manually.");

    val showsUpgradeAction: Boolean get() = this == FREE || this == PURCHASE

    companion object {
        fun fromResponse(status: Int, code: String?, isPro: Boolean?): ScanFailure = when {
            status == 403 || code == "purchase_required" -> PURCHASE
            status == 429 && (code == "free_limit_reached" || isPro == false) -> FREE
            status == 429 && (code == "daily_limit_reached" || isPro == true) -> DAILY
            status == 429 -> BUSY
            status == 503 && code == "purchase_verification_unavailable" -> VERIFY
            status == 503 -> UNAVAILABLE
            status == 413 || code == "payload_too_large" -> TOO_LARGE
            status == 400 || code == "invalid_image" || code == "unsupported_mime_type" -> IMAGE
            else -> RECOGNITION
        }
    }
}

private class ScanException(val failure: ScanFailure) : Exception()

private val debugVisionEnabled: Boolean get() = BuildConfig.DEBUG && BuildConfig.DEBUG_VISION_KEY.isNotEmpty()

internal fun Navigator.requestBoardScan(context: Context) {
    if (Billing.shared(context).hasAccess || debugVisionEnabled) openScanner()
    else openPurchases(t("board.scanPhoto", "Scan board") + " · " + t("store.title", "Brass Pawn Pro"))
}

@Composable
fun ScanScreen(navigator: Navigator) {
    val context = LocalContext.current
    val billing = Billing.shared(context)
    if (!billing.hasAccess && !debugVisionEnabled) {
        LaunchedEffect(Unit) {
            navigator.closeScanner()
            navigator.requestBoardScan(context)
        }
        return
    }
    var uri by rememberSaveable { mutableStateOf<String?>(null) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<ScanFailure?>(null) }
    var fen by rememberSaveable { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var reference by remember { mutableStateOf<Bitmap?>(null) }
    var edit by remember { mutableStateOf(false) }
    var blackBottom by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf("") }
    var quota by rememberSaveable { mutableStateOf("") }
    val cameraUri = remember {
        val file = File(context.cacheDir, "board-camera/capture.jpg")
        file.parentFile?.mkdirs()
        FileProvider.getUriForFile(context, context.packageName + ".photos", file)
    }
    var revision by remember { mutableIntStateOf(0) }
    fun selectImage(picked: Uri?) {
        image = null
        failure = null
        error = ""
        reference = null
        manual = false
        quota = ""
        notes = ""
        fen = ""
        blackBottom = false
        uri = picked?.toString()
        revision++
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null) selectImage(picked)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) selectImage(cameraUri)
    }
    LaunchedEffect(uri, revision) {
        val path = uri ?: return@LaunchedEffect
        image = null
        error = ""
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
                if (debugVisionEnabled) body.put("debugVisionKey", BuildConfig.DEBUG_VISION_KEY)
                val connection = URL("$boardServiceUrl/").openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.connectTimeout = 10000
                    connection.readTimeout = 45000
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray()) }
                    val status = connection.responseCode
                    val response = if (status == 200) connection.inputStream else connection.errorStream
                    val raw = response?.bufferedReader()?.use { it.readText() }
                    val result = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                    if (status != 200 || result == null || result.optString("fen").isBlank()) {
                        val pro = result?.takeIf { !it.isNull("isPro") }?.getBoolean("isPro")
                        throw ScanException(ScanFailure.fromResponse(status, result?.optString("error"), pro))
                    }
                    result
                } finally { connection.disconnect() }
            }
            fen = result.getString("fen")
            notes = result.optString("notes").takeUnless { result.isNull("notes") }.orEmpty().trim()
            blackBottom = result.optString("orientation").equals("black", ignoreCase = true)
            result.optJSONObject("quota")?.let {
                quota = if (it.optBoolean("isPro")) t("photo.scansRemainingToday", "%1\$lld/%2\$lld scans left today", it.optInt("remaining"), it.optInt("limit"))
                    else t("photo.scansRemainingFree", "%1\$lld/%2\$lld free scans left today", it.optInt("remaining"), it.optInt("limit"))
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (e: ScanException) { failure = e.failure }
        catch (_: java.io.IOException) { failure = ScanFailure.NETWORK }
        catch (_: org.json.JSONException) { failure = ScanFailure.RECOGNITION }
        finally { reading = false }
    }
    if (edit) {
        BrassDialog(onDismissRequest = { edit = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            PositionEditor(fen, reference, initiallyFlipped = blackBottom, cancel = { edit = false }) { edited ->
                navigator.openBoard(BoardLine(edited), flipped = blackBottom)
            }
        }
        return
    }
    ScanDialog(onClose = navigator::closeScanner) {
        if (image == null && (uri == null || error.isNotBlank())) {
            ScanPhotoChoices(
                canUseCamera = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY),
                takePhoto = { camera.launch(cameraUri) },
                choosePhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            )
        }
        if (error.isNotBlank()) Body(error, color = Theatre.bad)
        if (fen.isEmpty()) image?.let { bitmap ->
            if (manual) {
                PhotoCrop(bitmap, onCrop = { reference = it; blackBottom = false; edit = true }, onCancel = { manual = false })
            } else {
                Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 300.dp))
                failure?.let { problem ->
                    Panel(Modifier.fillMaxWidth()) {
                        Body(t(problem.key, problem.fallback))
                        if (problem.showsUpgradeAction) {
                            ChipButton(t("photo.upgradePro", "Upgrade to Brass Pawn Pro"), Modifier.fillMaxWidth(), primary = true) {
                                navigator.openPurchases(t(problem.key, problem.fallback))
                            }
                        }
                    }
                }
                ChipButton(if (reading) t("photo.recognizing", "Recognizing board…") else t("photo.recognizeAI", "Recognize Position (AI)"),
                    Modifier.fillMaxWidth(), primary = true, enabled = !reading, icon = if (reading) null else "sparkles", bodySize = true, busy = reading) { failure = null; reading = true }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton(t("photo.again", "Start again"), Modifier.weight(1f), enabled = !reading) { selectImage(null) }
                    ChipButton(t("photo.manualCrop", "Manual corner crop"), Modifier.weight(1f), enabled = !reading) { manual = true }
                }
            }
        }
        if (fen.isNotEmpty()) {
            val position = remember(fen) { Position.fromFen(fen) }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 330.dp).fillMaxWidth()) {
                    if (position != null) ChessBoard(position, Modifier.fillMaxWidth(), orientation = if (blackBottom) PieceColor.BLACK else PieceColor.WHITE)
                    else PlacementBoard(remember(fen) { editablePieces(fen) }, blackBottom)
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                val side = fen.trim().split(Regex("\\s+")).getOrNull(1)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (side == "w" || side == "b") {
                        listOf("w", "b").forEach { turn ->
                            val selected = turn == side
                            val shape = RoundedCornerShape(7.dp)
                            Box(Modifier.weight(1f).heightIn(min = 44.dp)
                                .selectable(selected, role = Role.RadioButton) { fen = scanFenWithTurn(fen, turn) },
                                contentAlignment = Alignment.Center) {
                                Body(if (turn == "w") t("photo.whiteToMove", "White to move") else t("photo.blackToMove", "Black to move"),
                                    Modifier.background(Theatre.brass.copy(alpha = if (selected) .22f else .06f), shape)
                                        .border(.6.dp, if (selected) Theatre.brassDeep else Theatre.rule, shape)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    size = 12, color = if (selected) Theatre.brassHot else Theatre.ivoryDim)
                            }
                        }
                    }
                    BrassArtworkButton("arrow.clockwise", t("board.flip", "Flip")) { blackBottom = !blackBottom }
                }
                if (quota.isNotEmpty()) Body(quota, size = 12, color = Theatre.brass)
                if (notes.isNotEmpty()) Body(notes, size = 13, color = Theatre.ivoryDim)
                if (position == null) editorProblem(editablePieces(fen), fen, null)?.let { Body(it, color = Theatre.warn) }
            }
            ChipButton(t("photo.playOnBoard", "Play on Board"), Modifier.fillMaxWidth(), primary = true, enabled = position != null) {
                position?.let { navigator.openBoard(BoardLine(it), flipped = blackBottom) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipButton(t("photo.editPosition", "Edit Position"), Modifier.weight(1f)) { reference = image; edit = true }
                ChipButton(t("photo.again", "Start again"), Modifier.weight(1f)) { selectImage(null) }
            }
        }
    }
}

@Composable
internal fun ScanDialog(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BrassDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.safeDrawingPadding().padding(16.dp).widthIn(max = 470.dp).fillMaxWidth()
                .clip(shape).background(Theatre.ink).border(.8.dp, Theatre.rule, shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                HeaderButton("xmark.circle.fill", 18.dp, t("store.close", "Close"), onClose)
                Body(t("photo.title", "Read a board from a photo"),
                    style = LocalFaces.current.body(22, Theatre.ivory, FontWeight.SemiBold))
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        }
    }
}

@Composable
internal fun ScanPhotoChoices(canUseCamera: Boolean, takePhoto: () -> Unit, choosePhoto: () -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Body(t("photo.hintAI", "AI recognition reads the pieces, side to move, and board orientation in one tap."),
            size = 13, color = Theatre.ivoryDim)
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (canUseCamera) {
            ChipButton(t("photo.camera", "Take a photo"), Modifier.fillMaxWidth(), primary = true,
                bodySize = true, icon = "camera.fill", onClick = takePhoto)
        }
        ChipButton(t("photo.choose", "Choose a photo"), Modifier.fillMaxWidth(), primary = true,
            bodySize = true, icon = "photo.on.rectangle", onClick = choosePhoto)
    }
}

internal fun scanFenWithTurn(fen: String, turn: String): String {
    val fields = fen.trim().split(Regex("\\s+")).toMutableList()
    if (fields.size < 4 || turn !in listOf("w", "b") || fields[1] == turn) return fen
    fields[1] = turn
    fields[3] = "-" // En passant is available only to the original side to move.
    return fields.joinToString(" ")
}
