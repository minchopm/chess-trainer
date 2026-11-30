package com.artesoft.brasspawn.ui

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.artesoft.brasspawn.chess.Square
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** Shows the offline copy of Brass Pawn's board renderer. Moves are validated by the native model. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun RoundBoard(modifier: Modifier, state: JSONObject, onSquare: (Square) -> Unit, onMove: (Square, Square) -> Unit, onFailure: () -> Unit) {
    val square by rememberUpdatedState(onSquare)
    val move by rememberUpdatedState(onMove)
    val failed by rememberUpdatedState(onFailure)
    val script = "window.updateBoard && window.updateBoard(" + state.toString() + ")"
    val latest by rememberUpdatedState(script)
    AndroidView(modifier = modifier, factory = { context ->
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            if (com.artesoft.brasspawn.BuildConfig.DEBUG) webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                    android.util.Log.d("BrassBoard", message.message().take(350))
                    return true
                }
            }
            setBackgroundColor(android.graphics.Color.rgb(15, 16, 18))
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val url = request.url
                    val type = when (url.path) {
                        "/index.html" -> "text/html"
                        "/board.js" -> "text/javascript"
                        else -> null
                    }
                    if (type != null && url.host == "board.invalid" && url.scheme == "https") {
                        return WebResourceResponse(type, "utf-8", context.assets.open("board3d" + url.path))
                    }
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(byteArrayOf()))
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    if (url.scheme == "brassboard") when (url.host) {
                        "square" -> url.lastPathSegment?.let(Square::parse)?.let(square)
                        "move" -> {
                            val origin = url.pathSegments.getOrNull(0)?.let(Square::parse)
                            val target = url.pathSegments.getOrNull(1)?.let(Square::parse)
                            if (origin != null && target != null) move(origin, target)
                        }
                        "fallback" -> failed()
                    }
                    return true
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (url == "https://board.invalid/index.html") view.evaluateJavascript("typeof window.updateBoard", { ready ->
                        if (ready == "\"function\"") view.evaluateJavascript(latest, null) else failed()
                    })
                }
            }
            loadUrl("https://board.invalid/index.html")
        }
    }, onRelease = { it.stopLoading(); it.destroy() }, update = { it.evaluateJavascript(script, null) })
}
