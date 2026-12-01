package com.artesoft.brasspawn.ui.training

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.Billing
import com.artesoft.brasspawn.data.TrainingStore
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.match.nowSeconds
import com.artesoft.brasspawn.training.DailyUsage
import com.artesoft.brasspawn.training.TrainingActivity
import com.artesoft.brasspawn.ui.*
import kotlinx.coroutines.delay

@Composable
internal fun TrainingAllowance(activity: TrainingActivity, started: Boolean, navigator: Navigator, denied: Boolean = false) {
    val context = LocalContext.current
    val billing = Billing.shared(context)
    val store = TrainingStore.shared(context)
    if (started || billing.hasAccess || (!denied && billing.isLoading) || store.hasAllowance(activity)) return
    var now by remember { mutableDoubleStateOf(nowSeconds()) }
    LaunchedEffect(activity) {
        while (true) { now = nowSeconds(); delay(1000) }
    }
    if (store.progress.freeRemaining(activity, at = now) > 0) return
    val seconds = (DailyUsage.nextReset(now) - now).toInt().coerceAtLeast(0)
    val countdown = "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    val title = when (activity) {
        TrainingActivity.TACTICS -> t("store.doneTactics", "Today's free Tactics puzzles are done.")
        TrainingActivity.RUSH -> t("store.doneRush", "Today's free Rush runs are done.")
        else -> t("store.doneForToday", "That is today's free training")
    }
    val reason = when (activity) {
        TrainingActivity.TACTICS -> t("store.tacticsAllowanceCount", "Free each day: %lld Tactics puzzles. Rush has its own separate allowance. Both reset at 9:00 AM local time. Playing against AI or another person remains unlimited.", activity.dailyFreeLimit)
        TrainingActivity.RUSH -> t("store.rushAllowanceCount", "Free each day: %lld Rush runs, separate from the Tactics allowance. Both reset at 9:00 AM local time. Playing against AI or another person remains unlimited.", activity.dailyFreeLimit)
        else -> t("store.comeBackAtNine", "The allowance resets every day at 9:00 AM local time. Playing — against the engine or against a person — has no limit and needs nothing.")
    }
    val close = { navigator.reset(Destination.MENU) }
    BrassDialog(onDismissRequest = close) {
        ModalPanel(Modifier.widthIn(max = 400.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Body(title, style = LocalFaces.current.display(22))
            Spacer(Modifier.height(10.dp))
            Body(reason, size = 14, color = Theatre.ivoryDim)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BrassIcon("clock", 17.dp)
                Body(t("store.resetsIn", "Resets in %@", countdown), color = Theatre.brassHot)
            }
            Spacer(Modifier.height(12.dp))
            ChipButton(t("store.unlockNow", "Upgrade now"), Modifier.fillMaxWidth(), primary = true, bodySize = true, icon = "crown.fill") { navigator.openPurchases(when (activity) {
                TrainingActivity.POSITIONAL -> t("store.donePositional", "Today's free positional exercises are done.")
                TrainingActivity.ENDGAME -> t("store.doneEndgames", "Today's free endgame drills are done.")
                TrainingActivity.GUESS_THE_ELO -> t("store.doneGuess", "Today's free games to judge are done.")
                else -> title
            }) }
            Spacer(Modifier.height(8.dp))
            ChipButton(t("common.back", "Back"), Modifier.fillMaxWidth(), bodySize = true, onClick = close)
        }
    }
}
