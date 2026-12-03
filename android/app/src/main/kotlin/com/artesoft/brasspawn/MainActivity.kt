package com.artesoft.brasspawn

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.artesoft.brasspawn.data.Settings
import com.artesoft.brasspawn.data.Strings
import com.artesoft.brasspawn.data.TrainingStore
import com.artesoft.brasspawn.ui.*
import com.artesoft.brasspawn.online.PlayGamesAccount
import com.artesoft.brasspawn.data.Billing
import com.artesoft.brasspawn.ui.AboutScreen
import com.artesoft.brasspawn.ui.BrassPawnTheme
import com.artesoft.brasspawn.ui.Destination
import com.artesoft.brasspawn.ui.MenuScreen
import com.artesoft.brasspawn.ui.Navigator
import com.artesoft.brasspawn.ui.OnlineScreen
import com.artesoft.brasspawn.ui.PendingInvitation
import com.artesoft.brasspawn.ui.PlayScreen
import com.artesoft.brasspawn.ui.SettingsScreen
import com.artesoft.brasspawn.ui.StorefrontScene
import com.artesoft.brasspawn.ui.StorefrontSceneScreen
import com.artesoft.brasspawn.ui.Theatre
import com.artesoft.brasspawn.ui.training.EndgameScreen
import com.artesoft.brasspawn.ui.training.PositionalScreen
import com.artesoft.brasspawn.ui.training.ProgressScreen
import com.artesoft.brasspawn.ui.training.TacticsScreen

class MainActivity : ComponentActivity() {
    private val navigator = Navigator()
    private var reviewPrompt by mutableStateOf(false)
    private var storefrontScene by mutableStateOf<StorefrontScene?>(null)
    private var storefrontLocale by mutableStateOf<String?>(null)
    private var storefrontRevision by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The activity is made again when the language changes (per-app language included), and its
        // configuration is the one to read: the application's can lag behind it.
        Strings.load(this, resources.configuration.locales)
        // Start decoding the training libraries in the background right away.
        TrainingStore.shared(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        window.hideGameNavigationBar()
        handle(intent)
        setContent {
            key(storefrontRevision, storefrontScene, storefrontLocale) {
                val direction = if (Strings.isRightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    BrassPawnTheme {
                        val activeScene = if (BuildConfig.INTERNAL_TOOLS) storefrontScene else null
                        val menu = activeScene == StorefrontScene.MENU || (activeScene == null && navigator.isMenu)
                        val insets = if (menu) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        Box(Modifier.fillMaxSize().background(Theatre.ink).then(insets)) {
                            if (activeScene != null) {
                                StorefrontSceneScreen(activeScene, navigator)
                            } else {
                                key(com.artesoft.brasspawn.online.ReviewSession.access) { Root(navigator) }
                                if (reviewPrompt) ReviewAccessDialog({ reviewPrompt = false }) {
                                    reviewPrompt = false
                                    navigator.reset(Destination.ONLINE)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.hideGameNavigationBar()
    }

    override fun onResume() {
        super.onResume()
        PlayGamesAccount.authenticate(this, false)
        Billing.shared(this).refreshOnResume()
    }

    override fun onStart() {
        super.onStart()
        com.artesoft.brasspawn.online.OnlineModel.foreground(true)
    }

    override fun onStop() {
        com.artesoft.brasspawn.online.OnlineModel.foreground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /**
     * An invitation link — https://brasspawn.com/play?i=CODE — goes to the
     * lobby with its code. Debug builds can also be started on a screen
     * (`--es screen play`) or a localized storefront scene
     * (`--es storefront_scene 02-playMistake --es storefront_locale ar-SA`).
     */
    private fun handle(intent: Intent?) {
        intent?.data?.takeIf { it.isHierarchical }?.let { link ->
            if (intent.action == Intent.ACTION_VIEW && link.toString() == "brasspawn://review-access") {
                reviewPrompt = true
                return
            }
            val parts = link.pathSegments
            val story = when {
                link.scheme == "brasspawn" && link.host == "today" -> parts.singleOrNull()
                link.scheme == "https" && link.host in setOf("brasspawn.com", "www.brasspawn.com") &&
                    parts.size == 2 && parts.first() == "today" ->
                    if (parts.last() == "story") link.getQueryParameter("id") else parts.last()
                else -> null
            }
            if (story != null && story.matches(Regex("[a-z0-9-]{1,120}"))) {
                val ply = link.getQueryParameter("ply")?.takeIf { it.matches(Regex("[0-9]{1,4}")) }
                    ?.toIntOrNull()?.takeIf { it <= 1200 }
                navigator.openStory(story, ply)
                return
            }
        }
        intent?.data?.takeIf { it.host == "brasspawn.com" }?.getQueryParameter("i")?.let { code ->
            if (code.length == 6 && code.all(Char::isLetterOrDigit)) {
                PendingInvitation.code = code.uppercase()
                navigator.reset(Destination.PRIVATE)
            }
            return
        }
        if (!BuildConfig.INTERNAL_TOOLS) return

        val explicitLocale = intent?.getStringExtra("storefront_locale")?.takeIf { it.isNotBlank() }
        val explicitScene = StorefrontScene.parse(intent?.getStringExtra("storefront_scene"))
        if (explicitLocale != null || explicitScene != null) {
            if (explicitLocale != null) {
                Strings.loadExplicit(this, explicitLocale)
                storefrontLocale = explicitLocale
            }
            if (explicitScene != null) {
                Settings.shared(this).apply {
                    chooseDarkSet("black")
                    chooseCoordinates(true)
                }
                storefrontScene = explicitScene
            }
            storefrontRevision += 1
            return
        }

        val screen = intent?.getStringExtra("screen") ?: return
        storefrontScene = null
        if (screen.equals("scan", ignoreCase = true)) {
            navigator.reset(Destination.MENU)
            navigator.requestBoardScan(this)
            return
        }
        val destination = when {
            screen.equals("endgame", ignoreCase = true) -> Destination.ENDGAMES
            else -> Destination.entries.firstOrNull { it.name.equals(screen, ignoreCase = true) }
        }
        destination?.let(navigator::reset)
    }
}

@Composable
private fun Root(navigator: Navigator) {
    BackHandler(enabled = navigator.canGoBack) { navigator.back() }
    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    androidx.compose.runtime.DisposableEffect(navigator, holder) {
        navigator.onPop = holder::removeState
        onDispose { navigator.onPop = {} }
    }
    holder.SaveableStateProvider(if (navigator.isMenu) "cinematic-menu" else navigator.entryID) {
        when (navigator.current) {
            Destination.MENU, Destination.PLAY_MENU, Destination.LOCAL_MENU -> MenuScreen(navigator)
            Destination.FRIENDS, Destination.RANKS -> SocialDestination(navigator)
            Destination.PRIVATE -> key(PlayGamesAccount.player) { OnlineScreen(navigator, privateGame = true) }
            Destination.ONLINE -> key(PlayGamesAccount.player) { OnlineScreen(navigator) }
            Destination.PLAY -> PlayScreen(navigator)
            Destination.TACTICS -> TacticsScreen(navigator)
            Destination.POSITIONAL -> PositionalScreen(navigator)
            Destination.ENDGAMES -> EndgameScreen(navigator)
            Destination.PROGRESS -> ProgressScreen(navigator)
            Destination.PROFILE -> key(PlayGamesAccount.player) { OnlineProfileScreen(navigator) }
            Destination.SETTINGS -> SettingsScreen(navigator)
            Destination.WATCH -> WatchLibrary(navigator)
            Destination.GUESS -> GuessGame(navigator)
            Destination.BOARD -> {
                AnalysisBoard(navigator)
                if (navigator.showsScanner) ScanScreen(navigator)
            }
            Destination.TODAY -> TodayScreen(navigator)
            Destination.RUSH -> RushScreen(navigator)
            Destination.PURCHASES -> Purchases(navigator)
            Destination.ABOUT -> AboutScreen(navigator)
        }
    }
    OnlineInvitationPresenter(navigator)

}
