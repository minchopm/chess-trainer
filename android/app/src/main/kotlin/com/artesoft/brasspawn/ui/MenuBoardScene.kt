package com.artesoft.brasspawn.ui

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.artesoft.brasspawn.training.Carving
import java.io.ByteArrayInputStream

internal data class MenuGameCaption(val players: String, val occasion: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MenuBoardScene(carving: Carving, modifier: Modifier, onCaption: (MenuGameCaption?) -> Unit) {
    val context = LocalContext.current
    val notify by rememberUpdatedState(onCaption)
    var reduced by remember { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    var resumed by remember { mutableStateOf(false) }
    var failed by remember(carving) { mutableStateOf(false) }
    var painted by remember(carving) { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        reduced = !ValueAnimator.areAnimatorsEnabled()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = !ValueAnimator.areAnimatorsEnabled() }
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        onPauseOrDispose { resumed = false; resolver.unregisterContentObserver(observer) }
    }
    val control = "window.updateMenu && window.updateMenu($resumed,$reduced)"
    val latestControl by rememberUpdatedState(control)
    Box(modifier) {
        if (!failed) key(carving) {
            AndroidView(modifier = Modifier.fillMaxSize(),
                factory = { host ->
                    WebView(host).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        setBackgroundColor(android.graphics.Color.rgb(5, 6, 10))
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                                val url = request.url
                                val file = when (url.path) { "/menu.html" -> "text/html"; "/menu.js" -> "application/javascript"; else -> null }
                                if (file != null && url.host == "menu.invalid" && url.scheme == "https")
                                    return WebResourceResponse(file, "utf-8", host.assets.open("board3d" + url.path))
                                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(byteArrayOf()))
                            }
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val uri = request.url
                                if (uri.scheme == "brassmenu") when (uri.host) {
                                    "caption" -> {
                                        fun value(key: String) = uri.getQueryParameter(key).orEmpty()
                                        notify(MenuGameCaption("${value("white")} — ${value("black")}",
                                            "${value("event")}, ${value("year")} · ${value("result")}"))
                                        painted = true
                                    }
                                    "fallback" -> { failed = true; notify(null) }
                                }
                                return true
                            }
                            override fun onPageFinished(view: WebView, url: String) {
                                view.evaluateJavascript(latestControl, null)
                            }
                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                failed = true
                                notify(null)
                                return true
                            }
                        }
                        loadUrl("https://menu.invalid/menu.html?carving=" + carving.rawValue)
                    }
                }, update = { view ->
                    if (resumed) view.onResume()
                    view.evaluateJavascript(control, null)
                    if (!resumed) view.onPause()
                }, onRelease = { view ->
                    view.webViewClient = WebViewClient()
                    view.stopLoading()
                    view.destroy()
                })
        }
        if (!painted || failed) rememberArt("art/pawn.png")?.let {
            Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
