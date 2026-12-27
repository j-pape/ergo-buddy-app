package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.bingo.BingoHistory
import nl.ergobuddy.core.group.BingoLevel
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.ui.app.WorkoutsSide
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupChoice
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupEntry
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.race.RacePage
import nl.ergobuddy.ui.app.RaceSetup
import nl.ergobuddy.ui.slingshot.SlingshotPage
import nl.ergobuddy.ui.bingo.BingoPage
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workouts.GameBests
import nl.ergobuddy.ui.workouts.LibraryExtras
import nl.ergobuddy.ui.workouts.WorkoutDetailScreen
import nl.ergobuddy.ui.workouts.WorkoutsScreen
import nl.ergobuddy.ui.workouts.workoutView
import nl.ergobuddy.group.GroupWorkoutRef
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The Workouts page with its two sides, the workout page with its two start buttons, the start pages of the games and the group page in both modes. */
@OptIn(ExperimentalComposeUiApi::class)
class WorkoutsGamesScreenshotTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "workouts-games").apply { mkdirs() }
    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    /** 360x740 dp portrait, 740x360 landscape, at density 2; [fontScale] 2 is the 200 % text. */
    private fun shot(name: String, landscape: Boolean = false, fontScale: Float = 1f, content: @Composable (landscape: Boolean) -> Unit) {
        val (w, h) = if (landscape) 740 to 360 else 360 to 740
        val scene = ImageComposeScene(w * 2, h * 2, Density(2f, fontScale)) {
            ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { content(landscape) } }
        }
        try {
            val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name${if (landscape) "-liggend" else ""}${if (fontScale > 1f) "-200" else ""}.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    private val views = WorkoutLibrary.all.map { workoutView(it, sanne, 2026) }
    private val bests = GameBests(raceCourse = nl.ergobuddy.core.race.RaceCourse.M2000, race = "7:12", slingshot = "1.612", bingo = null)

    private fun library(side: WorkoutsSide, landscape: Boolean) = @Composable {
        WorkoutsScreen(
            views, null, {}, DurationFilter.ALL, {}, {}, landscape, onOpen = {},
            extras = LibraryExtras(side = side, onSide = {}, onEnterCode = {}, onRace = {}, onSlingshot = {}, onBingo = {}, bests = bests),
        )
    }

    @Test fun workoutsPageBothSides() {
        for (landscape in listOf(false, true)) for (fs in listOf(1f, 2f)) {
            shot("workouts", landscape, fs) { library(WorkoutsSide.WORKOUTS, it)() }
            shot("games", landscape, fs) { library(WorkoutsSide.GAMES, it)() }
        }
    }

    @Test fun theRaceCardSaysWhichDistanceTheBestIsOn() {
        fun texts(): List<String> {
            val h = UiHarness(720, 1480, 1f, 2f) { Box(Modifier.fillMaxSize().padding(16.dp)) { library(WorkoutsSide.GAMES, false)() } }
            h.frames()
            return h.nodes().flatMap { h.texts(it) }
        }
        val all = texts()
        assertTrue("Jouw beste 2 km: 7:12" in all, all.toString())
        // without a time on the 2 km the card names the distance the best is on
        val other = GameBests(raceCourse = nl.ergobuddy.core.race.RaceCourse.M1000, race = "3:35", slingshot = null, bingo = null)
        val h = UiHarness(720, 1480, 1f, 2f) {
            Box(Modifier.fillMaxSize().padding(16.dp)) {
                WorkoutsScreen(views, null, {}, DurationFilter.ALL, {}, {}, false, onOpen = {}, extras = LibraryExtras(side = WorkoutsSide.GAMES, onRace = {}, bests = other))
            }
        }
        h.frames()
        assertTrue("Jouw beste 1 km: 3:35" in h.nodes().flatMap { h.texts(it) })
    }

    @Test fun theThreeGamePicturesCloseUp() {
        for ((name, size) in listOf("plaatjes-groot" to 160, "plaatjes-klein" to 48)) {
            val scene = ImageComposeScene(3 * (size + 24) * 2, (size + 24) * 2, Density(2f)) {
                ErgoTheme(1f) {
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxSize().background(Palette.bg).padding(12.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp)) {
                        for (g in nl.ergobuddy.ui.game.GamePicture.entries) nl.ergobuddy.ui.game.GameTile(g, size.dp)
                    }
                }
            }
            try { File(dir, "$name.png").writeBytes(scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }) } finally { scene.close() }
        }
    }

    @Test fun workoutPageWithTheStartBar() {
        val view = workoutView(WorkoutLibrary.all.first { it.id == "pyramide-4x4" }, sanne, 2026)
        for (landscape in listOf(false, true)) for (fs in listOf(1f, 2f)) {
            shot("detail", landscape, fs) { WorkoutDetailScreen(view, emptyList(), it, {}, {}, onGroup = {}, groupLinked = true) }
            shot("detail-zonder-account", landscape, fs) { WorkoutDetailScreen(view, emptyList(), it, {}, {}, onGroup = {}, groupLinked = false) }
        }
    }

    @Test fun startPagesOfTheGames() {
        for (landscape in listOf(false, true)) for (fs in listOf(1f, 2f)) {
            shot("race", landscape, fs) { RacePage(RaceSetup(), emptyMap(), 200, it, { 0 }, {}, {}, {}, onGroup = {}, groupLinked = false) }
            shot("slingshot", landscape, fs) { SlingshotPage(null, it, {}, {}, onGroup = {}) }
            shot("bingo", landscape, fs) { BingoPage(BingoLevel.MEDIUM, null, it, {}, {}, {}, onGroup = {}) }
        }
    }

    private fun groupContext(linked: Boolean) = GroupContext(
        name = "Sanne", linked = linked,
        choices = listOf(GroupChoice("pyramide-4x4", "Pyramide", 35, GroupWorkoutRef.Library("pyramide-4x4"))),
        nowMs = 1_800_000_000_000, utcOffsetMinutes = { 60 },
    )

    @Test fun groupPageInBothModes() {
        for (landscape in listOf(false, true)) for (fs in listOf(1f, 2f)) {
            shot("groep-code", landscape, fs) { GroupPage(GroupUiState(), groupContext(true), GroupActions(), it, GroupEntry.Join) }
            shot("groep-maken", landscape, fs) { GroupPage(GroupUiState(), groupContext(true), GroupActions(), it, GroupEntry.Make("pyramide-4x4")) }
            shot("groep-maken-zonder-account", landscape, fs) { GroupPage(GroupUiState(), groupContext(false), GroupActions(), it, GroupEntry.Make("pyramide-4x4")) }
        }
    }
}
