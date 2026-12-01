package com.artesoft.brasspawn.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.online.OnlineModel
import com.artesoft.brasspawn.online.PlayGamesAccount

@Composable
internal fun PlayGamesSignIn(enabled: Boolean = true) {
    val activity = LocalContext.current as? Activity ?: return
    val profile = PlayGamesAccount
    if (profile.failed) Body(t("pgs.failed", "Could not connect to Play Games. Check your game profile and try again."), color = Theatre.bad)
    ChipButton(if (profile.checking) t("pgs.signingIn", "Signing in…") else t("pgs.signIn", "Sign in with Google Play Games"),
        Modifier.fillMaxWidth(), primary = true, enabled = enabled && !profile.checking) { profile.authenticate(activity, true) }
}

@Composable
internal fun OnlineProfileScreen(navigator: Navigator) {
    Screen(title = t("settings.title", "Profile"), onBack = navigator::back, maxWidth = readingWidth) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OnlineProfileSettings()
        }
    }
}

@Composable
internal fun OnlineProfileSettings() {
    val activity = LocalContext.current as? Activity ?: return
    val model = OnlineModel.shared(activity)
    val profile = PlayGamesAccount
    val canChange = model.game == null && model.state !is OnlineModel.State.Searching &&
        model.state !is OnlineModel.State.Inviting && model.state !is OnlineModel.State.Offering
    val usesPlayGames = profile.player != null || profile.connected(activity)
    LaunchedEffect(model) {
        if (model.state == OnlineModel.State.Idle && (profile.player != null || model.alias.isNotEmpty() && !usesPlayGames)) model.connect()
    }

    PlayGamesAccountCard(activity, canChange)
    Panel(Modifier.fillMaxWidth()) {
        Toggle(t("settings.showOnline", "Show when I'm online"), model.showsOnline, onChange = model::showOnline)
        Body(t("settings.showOnlineNote", "While Brass Pawn is on your screen, players can see that you are online, looking for a game or in one, so an invitation reaches you when you are there to play. It is forgotten five minutes after you leave."),
            size = 13, color = Theatre.ivoryDim)
        if (!usesPlayGames && model.isSignedIn) {
            var name by rememberSaveable(model.alias) { mutableStateOf(model.alias) }
            Spacer(Modifier.height(10.dp))
            TextInput(name, { name = it.take(20) }, t("settings.android.nickname", "Nickname"), Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            ChipButton(t("settings.android.save", "Save"), enabled = canChange && name.trim().length >= 3 && name.trim() != model.alias) {
                model.chooseNickname(name)
            }
        }
        if (model.state is OnlineModel.State.Offline || model.notice != null) {
            Spacer(Modifier.height(8.dp))
            Body(t("online.offline", "The server cannot be reached. Check the connection and try again."), color = Theatre.ivoryDim)
            ChipButton(t("common.tryAgain", "Try again")) { model.notice = null; model.connect() }
        }
    }
}

@Composable
private fun PlayGamesAccountCard(activity: Activity, canChange: Boolean) {
    val profile = PlayGamesAccount
    val signedIn = profile.player != null
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Theatre.ink4, Theatre.ink2)), shape)
        .border(1.dp, Theatre.rule, shape).padding(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val tile = RoundedCornerShape(15.dp)
            Box(Modifier.size(46.dp).background(Theatre.ink3, tile).border(1.dp, Theatre.rule, tile),
                contentAlignment = Alignment.Center) { BrassIcon("gamecontroller.fill", 22.dp) }
            Body("Google Play Games", style = LocalFaces.current.body(17, weight = FontWeight.Bold))
        }
        if (signedIn && profile.name.isNotBlank()) Body(profile.name, style = LocalFaces.current.body(16, weight = FontWeight.Bold))
        if (!signedIn) {
            AccountAction(if (profile.checking) t("pgs.signingIn", "Signing in…") else t("pgs.signIn", "Sign in with Google Play Games"),
                enabled = canChange && !profile.checking, primary = true, busy = profile.checking) {
                profile.authenticate(activity, true)
            }
        }
        if (signedIn || profile.connected(activity) && profile.failed) {
            AccountAction(t("pgs.switch", "Change account"), enabled = canChange && !profile.checking, icon = "person.crop.circle.fill") {
                profile.chooseAccount(activity)
            }
            AccountAction(t("pgs.disconnect", "Sign out"), enabled = canChange) { profile.disconnect(activity) }
        }
        if (profile.failed) Body(t("pgs.failed", "Could not connect to Play Games. Check your game profile and try again."), size = 14, color = Theatre.warn)
    }
}

@Composable
private fun AccountAction(title: String, enabled: Boolean, primary: Boolean = false,
                          icon: String? = null, busy: Boolean = false, action: () -> Unit) {
    val shape = RoundedCornerShape(if (primary) 18.dp else 14.dp)
    val color = if (primary) Theatre.brassHot else Theatre.ivory
    val frame = if (primary) Modifier.padding(4.dp).border(.7.dp, Theatre.brassDeep.copy(alpha = .55f), RoundedCornerShape(14.dp)) else Modifier
    Row(Modifier.fillMaxWidth().heightIn(min = if (primary) 48.dp else 44.dp)
        .brassButton(shape, primary, destructive = false, enabled = enabled, onClick = action).then(frame).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = color, strokeWidth = 2.dp)
        if (icon != null) BrassIcon(icon, 18.dp)
        Body(title, style = LocalFaces.current.body(if (primary) 17 else 15, color, FontWeight.Bold), align = TextAlign.Center)
    }
}
