package com.artesoft.brasspawn.online

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.games.PlayGames
import com.google.android.gms.games.PlayGamesSdk
import kotlinx.coroutines.tasks.await
import java.lang.ref.WeakReference

object PlayGamesAccount {
    private const val CLIENT = "947519786476-llr3eissuhn78ajgb0n0oqop9ciaj2f1.apps.googleusercontent.com"
    private var owner = WeakReference<Activity>(null)
    private var generation = 0
    var player by mutableStateOf<String?>(null)
        private set
    var name by mutableStateOf("")
        private set
    var checking by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("play_games", Context.MODE_PRIVATE)
    private var connection by mutableStateOf<Boolean?>(null)
    fun connected(context: Context): Boolean = connection ?: prefs(context).getBoolean("connected", false)

    fun authenticate(activity: Activity, interactive: Boolean) {
        if (!interactive && !connected(activity)) return
        if (checking && owner.get() === activity) return
        owner = WeakReference(activity)
        val request = ++generation
        checking = true
        failed = false
        PlayGamesSdk.initialize(activity.application)
        val client = PlayGames.getGamesSignInClient(activity)
        val task = if (interactive) client.signIn() else client.isAuthenticated
        fun finish(id: String?, displayName: String) {
            if (request != generation || activity.isDestroyed) return
            player = id
            name = displayName
            failed = id == null
            checking = false
            if (id != null) {
                connection = true
                prefs(activity).edit().putBoolean("connected", true).apply()
            }
        }
        task.addOnCompleteListener { result ->
            if (request != generation || activity.isDestroyed) return@addOnCompleteListener
            if (result.isSuccessful && result.result.isAuthenticated) {
                PlayGames.getPlayersClient(activity).getCurrentPlayer(true).addOnCompleteListener { loaded ->
                    val profile = if (loaded.isSuccessful) loaded.result.get() else null
                    finish(profile?.playerId, profile?.displayName.orEmpty())
                }
            } else finish(null, "")
        }
    }

    suspend fun code(expected: String): String {
        val activity = checkNotNull(owner.get())
        val players = PlayGames.getPlayersClient(activity)
        check(players.getCurrentPlayer(true).await().get()?.playerId == expected)
        val code = PlayGames.getGamesSignInClient(activity).requestServerSideAccess(CLIENT, false).await()
        check(player == expected && players.getCurrentPlayer(true).await().get()?.playerId == expected)
        return code
    }

    fun disconnect(activity: Activity) {
        generation++
        connection = false
        prefs(activity).edit().remove("connected").apply()
        checking = false
        failed = false
        player = null
        name = ""
    }

    fun chooseAccount(activity: Activity) {
        // Play Games publishes a per-game profile picker on supported devices.
        val picker = activity.getSystemService(ShortcutManager::class.java)?.dynamicShortcuts
            ?.firstOrNull { shortcut ->
                shortcut.isEnabled && shortcut.intent?.component?.className ==
                    "com.google.android.gms.games.internal.v2.appshortcuts.PlayGamesAppShortcutsActivity"
            }?.intent
        if (picker != null && runCatching { activity.startActivity(picker) }.isSuccess) return
        val settings = Intent("com.google.android.gms.games.ui.settings.LAUNCH_GAMES_SETTINGS_V2")
            .setPackage("com.google.android.gms")
        if (runCatching { activity.startActivity(settings) }.isFailure) {
            val help = Intent(Intent.ACTION_VIEW, Uri.parse("https://support.google.com/googleplay/answer/14754238"))
            if (runCatching { activity.startActivity(help) }.isFailure) failed = true
        }
    }
}
