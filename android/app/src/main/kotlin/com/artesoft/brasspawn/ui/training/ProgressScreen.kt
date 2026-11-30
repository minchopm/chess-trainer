package com.artesoft.brasspawn.ui.training

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.artesoft.brasspawn.data.TrainingStore
import com.artesoft.brasspawn.data.t
import com.artesoft.brasspawn.match.TimeControl
import com.artesoft.brasspawn.training.RatedPool
import com.artesoft.brasspawn.training.Themes
import com.artesoft.brasspawn.training.TrainingMode
import com.artesoft.brasspawn.training.TrainingProgress
import com.artesoft.brasspawn.ui.Body
import com.artesoft.brasspawn.ui.BrassIcon
import com.artesoft.brasspawn.ui.ConfirmDialog
import com.artesoft.brasspawn.ui.Label
import com.artesoft.brasspawn.ui.LocalFaces
import com.artesoft.brasspawn.ui.Navigator
import com.artesoft.brasspawn.ui.Panel
import com.artesoft.brasspawn.ui.Screen
import com.artesoft.brasspawn.ui.readingWidth
import com.artesoft.brasspawn.ui.Theatre

private data class Milestone(val elo: Int, val nameKey: String, val defaultName: String) {
    val label: String get() = t(nameKey, defaultName)
}

private val ratingMilestones = listOf(
    Milestone(1400, "play.casual", "Casual"),
    Milestone(1800, "play.club", "Club"),
    Milestone(2100, "play.strongClub", "Strong club"),
    Milestone(2400, "play.expert", "Expert"),
    Milestone(2700, "play.master", "Master"),
)

@Composable
fun ProgressScreen(navigator: Navigator) {
    val context = LocalContext.current
    val store = remember { TrainingStore.shared(context) }
    val progress = store.progress
    val library = store.library
    var confirmsReset by remember { mutableStateOf(false) }

    Screen(title = t("progress.progress", "Progress"), onBack = navigator::back, maxWidth = readingWidth) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                WhereYouAreSection(progress)
                TodayAndStreakSection(progress)
                WeakSpotsSection(progress)
                EngineAndOnlineSection(progress)
                GuessSection(progress)
                LibrarySection(
                    puzzles = library.puzzles.size,
                    exercises = library.exercises.size,
                    drills = library.drills.size,
                    games = library.games.size,
                )

                ResetProgressButton { confirmsReset = true }
            }
        }
    }

    if (confirmsReset) {
        ConfirmDialog(
            title = t("progress.resetAllProgress", "Reset all progress"),
            message = t("progress.resetMessage", "Your ratings, records and history will be cleared."),
            confirm = t("progress.resetAllProgress", "Reset all progress"),
            dismiss = t("progress.stay", "Stay"),
            onConfirm = {
                confirmsReset = false
                store.resetProgress()
            },
            onDismiss = { confirmsReset = false },
            destructive = true,
        )
    }
}

@Composable
private fun WhereYouAreSection(progress: TrainingProgress) {
    ProgressSection(t("progress.whereYouAre", "Where you are")) {
        ProgressRow(t("progress.overall", "Overall"), progress.overallRating.toString())
        ProgressRow(t("progress.tactics", "Tactics"), progress.rating(TrainingMode.TACTICS).toString())
        ProgressRow(t("progress.positional", "Positional"), progress.rating(TrainingMode.POSITIONAL).toString())
        ProgressRow(t("progress.endgames", "Endgames"), progress.rating(TrainingMode.ENDGAME).toString())
        Body(t("progress.puzzleRatingsRunAFew", "Puzzle ratings run a few hundred points above over-the-board ratings — treat them as a measure of progress against yourself."), size = 12, color = Theatre.ivoryFaint)
    }
}

@Composable
private fun TodayAndStreakSection(progress: TrainingProgress) {
    val today = progress.sessionStats()
    ProgressSection(t("progress.today", "Today")) {
        ProgressRow(t("progress.attempted", "Attempted"), today.attempted.toString())
        ProgressRow(t("progress.solved", "Solved"), today.solved.toString())
        ProgressRow(t("progress.accuracy", "Accuracy"), "${(today.accuracy * 100).toInt()}%")
        ProgressRow(t("progress.dayStreak", "Day streak"), progress.currentStreak.toString())
    }
}

@Composable
private fun WeakSpotsSection(progress: TrainingProgress) {
    val weak = progress.weakestThemes()
    if (weak.isEmpty()) return
    val targeted = progress.trainingTargets().map { it.name }.toSet()

    ProgressSection(t("progress.weakSpots", "Weak spots")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (theme in weak) {
                val pct = (theme.record.accuracy * 100).toInt()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Body(Themes.readable(theme.name), size = 14, color = Theatre.ivory, maxLines = 1)
                            if (theme.name in targeted) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Theatre.brassGlow)
                                        .border(0.6.dp, Theatre.brass.copy(alpha = 0.5f), CircleShape)
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Label(t("progress.targeting", "targeting"), size = 8, color = Theatre.brassHot)
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            t("progress.themeAccuracy", "%lld%% of %lld", pct, theme.record.seen),
                            style = LocalFaces.current.figures(12, Theatre.ivoryDim),
                        )
                    }

                }
            }
        }
    }
}

@Composable
private fun EngineAndOnlineSection(progress: TrainingProgress) {
    val engineGames = progress.gamesPlayed(RatedPool.Engine)
    val durations = progress.rushRecords.map { it.duration.toInt() / 60 }.distinct().sorted()
    if (engineGames > 0 || durations.isNotEmpty()) {
        ProgressSection(t("progress.againstTheClock", "Timed & engine")) {
            for (minutes in durations) {
                ProgressRow(t("progress.rushMinutes", "Rush · %lld min", minutes), progress.rating(RatedPool.Rush(minutes)).toString())
            }
            if (engineGames > 0) ProgressRow(t("progress.engine", "Engine"), progress.rating(RatedPool.Engine).toString())
            Spacer(Modifier.height(4.dp))
            Body(
                t(
                    "progress.everyPoolIsRatedApart",
                    "Each of these is rated on its own. Solving with a clock running is a different skill from solving with all afternoon, and beating a bot whose strength you chose is a different measure again."
                ),
                size = 12,
                color = Theatre.ivoryFaint,
            )
        }
    }

    val account = com.artesoft.brasspawn.online.OnlineModel.shared(LocalContext.current)
    val online = account.takeIf { it.isSignedIn }
    val totals = online?.totals ?: listOf(progress.onlineWins, progress.onlineLosses, progress.onlineDraws)
    val playedClocks = TimeControl.entries.filter { clock ->
        (online?.record(clock)?.games ?: progress.gamesPlayed(RatedPool.Online(clock.minutes))) > 0
    }
    if (playedClocks.isNotEmpty() || totals.any { it > 0 }) {
        ProgressSection(t("progress.online", "Online")) {
            for (control in playedClocks) {
                ProgressRow(
                    "${control.label} · ${control.displayName}",
                    (online?.record(control)?.rating ?: progress.rating(RatedPool.Online(control.minutes))).toString(),
                )
            }
            ProgressRow(
                t("progress.record", "Record"),
                totals.joinToString("–"),
            )
            Spacer(Modifier.height(4.dp))
            Body(
                t(
                    "progress.onlineRatingIsKeptApart",
                    "Online rating is kept apart from the training ratings: it measures you against the people you play, not against a library. Each clock is rated on its own — three minutes and thirty are different games."
                ),
                size = 12,
                color = Theatre.ivoryFaint,
            )
        }
    }
}

@Composable
private fun GuessSection(progress: TrainingProgress) {
    val stats = progress.eloGuessStats
    if (stats.judged == 0) return
    ProgressSection(t("progress.guessTheElo", "Guess the Elo")) {
        ProgressRow(t("progress.gamesJudged", "Games judged"), stats.judged.toString())
        ProgressRow(t("progress.averageMiss", "Average miss"), t("guess.points", "%lld points", stats.averageError))
        ProgressRow(t("progress.closest", "Closest"), t("guess.points", "%lld points", stats.bestError))
        if (kotlin.math.abs(stats.bias) >= 40) {
            val note = if (stats.bias > 0)
                t("progress.biasHigh", "You read games as stronger than they are, by %lld points on average.", stats.bias)
            else t("progress.biasLow", "You read games as weaker than they are, by %lld points on average.", -stats.bias)
            Body(note, size = 12, color = Theatre.ivoryFaint)
        }
    }
}

@Composable
private fun LibrarySection(puzzles: Int, exercises: Int, drills: Int, games: Int) {
    ProgressSection(t("progress.library", "Library")) {
        ProgressRow(t("progress.tacticsPuzzles", "Tactics puzzles"), puzzles.toString())
        ProgressRow(t("progress.positional", "Positional"), exercises.toString())
        ProgressRow(t("progress.endgames", "Endgames"), drills.toString())
        ProgressRow(t("progress.games", "Games"), games.toString())
    }
}

@Composable
private fun ProgressSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(title, size = 10, color = Theatre.brass)
            Box(Modifier.weight(1f).height(1.dp).background(Theatre.rule))
        }
        Panel(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun ProgressRow(title: String, value: String, highlight: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Body(title, Modifier.weight(1f), size = 14, color = Theatre.ivory)
        Spacer(Modifier.width(12.dp))
        BasicText(
            value,
            style = LocalFaces.current.figures(15, if (highlight) Theatre.brassHot else Theatre.ivoryDim),
        )
    }
}

@Composable
private fun ResetProgressButton(onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Theatre.ink3)
            .border(1.dp, Theatre.bad.copy(alpha = 0.45f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Body(t("progress.resetAllProgress", "Reset all progress"), Modifier.weight(1f), size = 14, color = Theatre.bad)
        BrassIcon("trash", 18.dp)
    }
}
