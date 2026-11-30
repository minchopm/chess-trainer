package com.artesoft.brasspawn.ui

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.artesoft.brasspawn.data.Billing
import com.artesoft.brasspawn.data.t

@Composable
fun MenuScreen(navigator: Navigator) {
    val context = LocalContext.current
    val headline = remember {
        context.getSharedPreferences("feed", android.content.Context.MODE_PRIVATE).getString(context.resources.configuration.locales[0].toLanguageTag(), null)
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Theatre.ink)) {
        val wide = maxWidth > maxHeight * 1.15f
        val face = LocalFaces.current
        val width = if (wide) minOf(400.dp, maxWidth * .40f) else minOf(460.dp, maxWidth - 40.dp)
        val art = if (wide) Modifier.fillMaxWidth(.65f).fillMaxHeight().align(Alignment.CenterEnd)
            else Modifier.fillMaxWidth().fillMaxHeight(.65f).align(Alignment.TopCenter)
        MenuBoardFilm(wide, art)
        Column(Modifier.align(if (wide) Alignment.CenterStart else Alignment.Center)
            .padding(start = if (wide) 16.dp else 0.dp).width(width).fillMaxHeight()
            .padding(top = if (wide) 16.dp else 48.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (wide) Spacer(Modifier.weight(1f))
            BasicText(t("menu.title", "Brass Pawn"), style = face.display(44, FontWeight.Medium))
            BasicText(t("menu.slug", "Play · Train · Watch").uppercase(),
                style = face.label(10, Theatre.brass).copy(letterSpacing = 4.sp))
            Spacer(Modifier.weight(1f))
            val todayShape = CutCornerShape(9.dp)
            Row(Modifier.fillMaxWidth().height(54.dp).clip(todayShape)
                .background(Brush.verticalGradient(listOf(Theatre.ink4, Theatre.ink2)))
                .border(1.dp, Theatre.brassDeep, todayShape).clickable(role = Role.Button) { navigator.open(Destination.TODAY) }
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BrassIcon("doc.text", 21.dp)
                Column(Modifier.weight(1f)) {
                    Label(t("today.title", "Today"), color = Theatre.brassHot, size = 9)
                    Body(headline ?: t("menu.todayLine", "Stories from the day's top games"), size = 13, maxLines = 1)
                }
                Body("›", color = Theatre.ivoryFaint)
            }
            Spacer(Modifier.height(8.dp))
            val plate = CutCornerShape(12.dp)
            Box(Modifier.fillMaxWidth().height(66.dp).clip(plate).background(Theatre.ink3)
                .border(1.dp, Theatre.brassDeep, plate).clickable(role = Role.Button) { navigator.open(Destination.PLAY) }) {
                Box(Modifier.align(Alignment.CenterStart).padding(start = 18.dp).size(58.dp).border(1.dp, Theatre.brassHot, CircleShape),
                    contentAlignment = Alignment.Center) {
                    rememberArt("pieces/white-knight.png")?.let { Image(it, null, Modifier.size(46.dp)) }
                }
                BasicText(t("progress.play", "Play").uppercase(), Modifier.align(Alignment.Center),
                    style = face.label(27, Theatre.ivory).copy(letterSpacing = 4.sp))
            }
            Spacer(Modifier.height(8.dp))
            Row {
                MenuTile(t("progress.watch", "Watch"), "play.rectangle", Modifier.weight(1f)) { navigator.open(Destination.WATCH) }
                MenuTile(t("progress.guessTheElo", "Guess the Elo"), "questionmark.circle", Modifier.weight(1f)) { navigator.open(Destination.GUESS) }
                MenuTile(t("progress.tactics", "Tactics"), "target", Modifier.weight(1f)) { navigator.open(Destination.TACTICS) }
            }
            Row {
                MenuTile(t("progress.positional", "Positional"), "square.grid.3x3.middle.filled", Modifier.weight(1f)) { navigator.open(Destination.POSITIONAL) }
                MenuTile(t("progress.endgames", "Endgames"), "flag.checkered", Modifier.weight(1f)) { navigator.open(Destination.ENDGAMES) }
                MenuTile(t("progress.progress", "Progress"), "chart.line.uptrend.xyaxis", Modifier.weight(1f)) { navigator.open(Destination.PROGRESS) }
            }
            if (wide) Spacer(Modifier.weight(1f))
        }
        val billing = Billing.shared(LocalContext.current)
        val shape = CutCornerShape(10.dp)
        Row(Modifier.align(Alignment.TopEnd).padding(end = 16.dp, top = 5.dp)
            .clip(shape).background(Theatre.ink3).border(1.dp, Theatre.brassDeep, shape)) {
            MenuAction(t("board.scanPhoto", "Scan board"), "camera.viewfinder") {
                navigator.open(if (billing.hasAccess) Destination.SCAN else Destination.PURCHASES)
            }
            MenuAction(t("store.title", "Brass Pawn Pro"), "creditcard") { navigator.open(Destination.PURCHASES) }
            MenuAction(t("settings.settings", "Settings"), "gearshape") { navigator.open(Destination.SETTINGS) }
        }
    }
}

@Composable
private fun MenuAction(label: String, symbol: String, action: () -> Unit) {
    Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = action)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (symbol == "camera.viewfinder") Image(
            painter = androidx.compose.ui.res.painterResource(com.artesoft.brasspawn.R.drawable.camera_viewfinder),
            contentDescription = null, modifier = Modifier.size(23.dp)
        ) else BrassIcon(symbol, 23.dp)
    }
}

@Composable
private fun MenuTile(title: String, icon: String, modifier: Modifier, action: () -> Unit) {
    val shape = CutCornerShape(9.dp)
    Column(modifier.height(64.dp).clip(shape)
        .background(Brush.verticalGradient(listOf(Theatre.ink4, Theatre.ink2)))
        .border(.8.dp, Theatre.brassDeep.copy(alpha = .65f), shape)
        .clickable(role = Role.Button, onClick = action),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BrassIcon(icon, 25.dp)
        Label(title, size = 9)
    }
}

@Composable
private fun MenuBoardFilm(wide: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        if (prepared) player?.start()
        onPauseOrDispose { resumed = false; if (prepared) player?.pause() }
    }
    key(wide) {
        Box(modifier, contentAlignment = Alignment.Center) {
            AndroidView(modifier = Modifier.fillMaxWidth().aspectRatio(if (wide) 1.7f else .92f), factory = {
                TextureView(it).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            val media = MediaPlayer()
                            player = media
                            prepared = false
                            val surface = Surface(texture)
                            try {
                                media.setSurface(surface)
                                val name = if (wide) "wide" else "tall"
                                context.assets.openFd("overture/overture-$name.mp4").use { fd ->
                                    media.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                                }
                                media.isLooping = true
                                media.setVolume(0f, 0f)
                                media.setOnPreparedListener { if (player === it) { prepared = true; if (resumed) it.start() } }
                                media.prepareAsync()
                            } catch (_: Exception) { media.release(); player = null }
                            finally { surface.release() }
                        }
                        override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
                        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
                        override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
                            prepared = false; player?.setOnPreparedListener(null); player?.release(); player = null
                            return true
                        }
                    }
                }
            })
        }
    }
}
