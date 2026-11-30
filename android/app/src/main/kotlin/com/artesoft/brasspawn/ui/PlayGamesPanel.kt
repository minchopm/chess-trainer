package com.artesoft.brasspawn.ui

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.online.PlayGamesAccount

@Composable
internal fun PlayGamesPanel(enabled: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val profile = PlayGamesAccount
    Panel(Modifier.fillMaxWidth()) {
        Label("Google Play Games")
        Spacer(Modifier.height(8.dp))
        if (profile.name.isNotEmpty()) Body(profile.name)
        if (profile.failed) Body(t("pgs.failed", "Could not connect to Play Games. Check your game profile and try again."))
        if (profile.player == null) {
            ChipButton(if (profile.checking) t("online.android.connecting", "Connecting…") else t("pgs.signIn", "Sign in with Google Play Games"),
                enabled = enabled && !profile.checking) { profile.authenticate(activity, true) }
        }
        if (profile.player != null || profile.connected(activity)) {
            ChipButton(t("pgs.switch", "Choose Play Games profile"), enabled = enabled && !profile.checking) { profile.chooseAccount(activity) }
            ChipButton(t("pgs.disconnect", "Disconnect Play Games"), enabled = enabled) { profile.disconnect(activity) }
        }
    }
}
