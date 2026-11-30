package com.artesoft.brasspawn.ui

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.online.OnlineModel
import com.artesoft.brasspawn.online.PlayGamesAccount

@Composable
internal fun PlayGamesSignIn(enabled: Boolean = true) {
    val activity = LocalContext.current as? Activity ?: return
    val profile = PlayGamesAccount
    if (profile.failed) Body(t("pgs.failed", "Could not connect to Play Games. Check your game profile and try again."), color = Theatre.bad)
    ChipButton(if (profile.checking) t("online.connecting", "Connecting…") else t("pgs.signIn", "Sign in with Google Play Games"),
        Modifier.fillMaxWidth(), primary = true, enabled = enabled && !profile.checking) { profile.authenticate(activity, true) }
}

@Composable
internal fun OnlineProfileScreen(navigator: Navigator) {
    val activity = LocalContext.current as? Activity ?: return
    val model = OnlineModel.shared(activity)
    val profile = PlayGamesAccount
    var deleting by rememberSaveable { mutableStateOf(false) }
    val canChange = model.game == null && model.state !is OnlineModel.State.Searching &&
        model.state !is OnlineModel.State.Inviting && model.state !is OnlineModel.State.Offering
    LaunchedEffect(model) {
        if (model.state == OnlineModel.State.Idle && (profile.player != null || model.alias.isNotEmpty() && !profile.connected(activity))) model.connect()
    }
    Screen(title = t("settings.title", "Profile"), onBack = navigator::back, maxWidth = readingWidth) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Toggle(t("settings.showOnline", "Show when I'm online"), model.showsOnline, onChange = model::showOnline)
                Body(t("settings.showOnlineNote", "While Brass Pawn is on your screen, players can see that you are online, looking for a game or in one, so an invitation reaches you when you are there to play. It is forgotten five minutes after you leave."),
                    size = 13, color = Theatre.ivoryDim)
                if (model.isSignedIn) {
                    Spacer(Modifier.height(10.dp))
                    ChipButton(t("online.deleteAccount", "Delete online account"), Modifier.fillMaxWidth(),
                        enabled = canChange, destructive = true) { deleting = true }
                }
            }
            Panel(Modifier.fillMaxWidth()) {
                Label("Google Play Games")
                Spacer(Modifier.height(8.dp))
                if (profile.player != null) Body(profile.name)
                else PlayGamesSignIn(canChange)
                if (profile.player != null || profile.connected(activity)) {
                    Spacer(Modifier.height(8.dp))
                    ChipButton(t("pgs.switch", "Choose Play Games profile"), Modifier.fillMaxWidth(),
                        enabled = canChange && !profile.checking) { profile.chooseAccount(activity) }
                    Spacer(Modifier.height(8.dp))
                    ChipButton(t("pgs.disconnect", "Disconnect Play Games"), Modifier.fillMaxWidth(),
                        enabled = canChange) { profile.disconnect(activity) }
                }
            }
            if (model.isSignedIn && profile.player == null) {
                var name by rememberSaveable(model.alias) { mutableStateOf(model.alias) }
                Panel(Modifier.fillMaxWidth()) {
                    TextInput(name, { name = it.take(20) }, t("settings.android.nickname", "Nickname"), Modifier.fillMaxWidth())
                    ChipButton(t("settings.android.save", "Save"), enabled = name.trim().length >= 3 && name.trim() != model.alias) {
                        model.chooseNickname(name)
                    }
                }
            }
            if (model.state is OnlineModel.State.Offline || model.notice != null) {
                Body(t("online.offline", "The server cannot be reached. Check the connection and try again."), color = Theatre.ivoryDim)
                ChipButton(t("common.tryAgain", "Try again")) { model.notice = null; model.connect() }
            }
        }
    }
    if (deleting) ConfirmDialog(
        title = t("online.deleteAccount", "Delete online account"),
        message = t("online.deleteAccountNote", "Removes your nickname, ratings and friends from the game service. It cannot be undone."),
        confirm = t("online.delete", "Delete"), dismiss = t("common.cancel", "Cancel"),
        onConfirm = {
            deleting = false
            model.deleteAccount {
                profile.disconnect(activity)
                navigator.back()
            }
        }, onDismiss = { deleting = false }, destructive = true,
    )
}
