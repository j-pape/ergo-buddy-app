package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import nl.ergobuddy.core.group.MemberId
import nl.ergobuddy.ui.workout.ErgLabel
import nl.ergobuddy.group.rowingStatus
import nl.ergobuddy.core.workout.WorkoutState
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.core.workout.RestTargets
import nl.ergobuddy.core.group.RowingStatus
import nl.ergobuddy.core.group.PelotonPresenter
import nl.ergobuddy.core.group.GroupWorkout
import nl.ergobuddy.core.group.GroupSession
import nl.ergobuddy.core.group.GroupMessage
import nl.ergobuddy.core.group.PelotonFrame
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockDuration
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.group.GroupRunner
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.Workout
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.GroupResultScreen
import nl.ergobuddy.ui.group.ONE_LANE_UP_TO
import nl.ergobuddy.ui.group.PelotonBand
import nl.ergobuddy.ui.group.RestStanding
import nl.ergobuddy.ui.group.pelotonLayout
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutUiState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class PelotonBandTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    @Test
    fun noDotCoversAnotherAndNoneFallsOffTheLine() {
        val random = Random(1)
        for (count in 1..20) repeat(200) {
            // close together is the hard case
            val spread = random.nextDouble(0.0, 1.0)
            val from = random.nextDouble(0.0, 1.0 - spread)
            val positions = List(count) { from + random.nextDouble() * spread }.sorted()
            val dot = if (count > 12) 35f else 38f
            val places = pelotonLayout(positions, 420f, dot, 41f)
            places.forEach { p -> assertTrue(p.x >= dot / 2 - 0.01f && p.x <= 420f - dot / 2 + 0.01f, "$count: ${p.x}") }
            assertTrue(places.zipWithNext().all { (a, b) -> b.x >= a.x - 0.01f }, "the order of the standing: $count $places")
            for (a in places.indices) for (b in a + 1 until places.size) {
                if (places[a].lane == places[b].lane) assertTrue(abs(places[a].x - places[b].x) >= dot - 0.01f, "$count: $positions $places")
            }
            assertEquals(if (count > ONE_LANE_UP_TO) 2 else 1, places.maxOf { it.lane } + 1)
        }
    }

    private val rest = BlockKind.REST
    private val workout = RestTargets.apply(
        Workout(
            "Pyramide 4×4",
            listOf(240, 120, 240, 120, 240).mapIndexed { i, s ->
                if (i % 2 == 0) Block("Drempel", BlockKind.INTERVAL, BlockDuration.Time(s), Target.Power(190, 210))
                else Block("Rust", rest, BlockDuration.Time(s), null)
            },
        ),
        200,
    )

    private val names = listOf(
        "Mark", "Sanne", "Tom", "Jos", "Eva", "Pieter", "Lisa", "Anouk", "Bram", "Femke", "Daan", "Fenna", "Hugo", "Iris", "Jan", "Kees", "Lotte", "Maud", "Nick", "Wim",
    )

    /** What the screen would show at [atMs] after the start: a whole group played up to that moment, and the own rowing through the real engine. */
    private fun moment(count: Int, atMs: Long, silent: Int? = null): Triple<PelotonFrame, WorkoutState, Double> {
        val shape = GroupWorkout.of(workout, false)
        val ids = (0 until count).map { MemberId("m$it") }
        val sessions = ids.mapIndexed { i, id -> GroupSession(id, ids[0], names[i], shape) }
        val me = sessions[minOf(3, count - 1)]
        val presenter = PelotonPresenter(me)
        var now = 1_000L
        fun deliver(from: MemberId, messages: List<GroupMessage>) {
            for (to in sessions) if (to.self != from) for (m in messages) deliver(to.self, to.receive(from, m, now))
        }
        sessions.forEach { deliver(it.self, it.join(now)); now += 10 }
        deliver(ids[0], sessions[0].start(now))
        val start = sessions[0].startAtMs!!
        var position = 0L
        val runner = GroupRunner(workout, "groep", null) { position }
        runner.start(0)
        var state = runner.tick(0)
        var frame = presenter.frame(now)
        var power = 0.0
        val random = Random(count)
        val quality = DoubleArray(count) { random.nextDouble(0.55, 0.98) }
        val good = BooleanArray(count) { true }
        while (position < atMs) {
            now += 500
            position = maxOf(0, now - start)
            val resting = workout.blocks[state.blockIndex].kind == rest
            if (random.nextInt(16) == 0) for (i in 0 until count) good[i] = random.nextDouble() < quality[i]
            power = if (resting) 82.0 + random.nextInt(6) else if (good[sessions.indexOf(me)]) 198.0 + random.nextInt(6) else 176.0 + random.nextInt(6)
            state = runner.onSample(WorkoutSample(timeMs = 0, powerW = power, spm = if (resting) 19.0 else 26.0, heartRate = if (resting) 128.0 else 163.0))
            sessions.forEachIndexed { i, session ->
                val status = if (session === me) rowingStatus(state, true) else if (good[i]) RowingStatus.IN_TARGET else RowingStatus.OFF_TARGET
                session.observe(now, status)
                // the connection of one falls away a minute before the picture
                if (i != silent || position < atMs - 60_000) deliver(session.self, session.tick(now))
            }
            if (position > 0) frame = presenter.frame(now)
        }
        return Triple(frame, state, power)
    }

    @Test
    fun theGroupScreenFitsOnTwoPhones() {
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group").apply { mkdirs() }
        // half way the second work block; half way the second rest; just after the second work block
        val moments = listOf("race" to 480_000L, "rust" to 660_000L, "blok" to 601_000L)
        for (count in listOf(2, 6, 12, 20)) for ((name, at) in moments) {
            val (frame, state, power) = moment(count, at)
            // two real phones and a larger one
            for ((width, height) in listOf(822 to 369, 890 to 400, 851 to 393)) {
                val scene = ImageComposeScene(width * 2, height * 2, Density(2f)) {
                    ErgoTheme(1f) {
                        WorkoutScreen(
                            WorkoutUiState(workout, state, ergLabel = ErgLabel.WATERROWER),
                            band = { PelotonBand(frame, workout, state.blockIndex, state.blockFraction) },
                            card = frame.takeIf { it.restRows.isNotEmpty() }?.let {
                                { RestStanding(it, power, state.block.target as? Target.Power) }
                            },
                            note = "Groep van Mark · $count roeiers",
                        )
                    }
                }
                try {
                    val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                    File(dir, "workout-groep-$name-$count-$width.png").writeBytes(bytes)
                } finally {
                    scene.close()
                }
            }
        }
    }

    @Test
    fun theResultOfAPlayedGroup() {
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group").apply { mkdirs() }
        for (count in listOf(2, 6, 20)) {
            val result = moment(count, workout.totalDurationSec * 1000L + 5_000).first.result!!
            assertEquals(count, result.rows.size)
            for ((width, height) in listOf(822 to 369, 369 to 822, 851 to 393, 393 to 851)) {
                val scene = ImageComposeScene(width * 2, height * 2, Density(2f)) {
                    ErgoTheme(1f) {
                        GroupResultScreen(result, workout.name, workout.totalDurationSec * 1000L, workout.blocks.map { it.name }, "Jos", {}, {})
                    }
                }
                try {
                    val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                    File(dir, "uitslag-$count-$width.png").writeBytes(bytes)
                } finally {
                    scene.close()
                }
            }
        }
    }

    /** The standing in a rest reads in the unit of the rower: the bar is drawn in watts, the numbers follow the setting. */
    @Test
    fun theRestStandingReadsInBothUnits() {
        val (frame, state, power) = moment(6, 660_000L)
        assertTrue(frame.restRows.isNotEmpty())
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "telefoon")
        for (display in nl.ergobuddy.core.present.PowerDisplay.entries) {
            ReferencePhone.shot(dir, "rust-groep-${display.name.lowercase()}", landscape = true) {
                androidx.compose.runtime.CompositionLocalProvider(nl.ergobuddy.ui.components.LocalPowerDisplay provides nl.ergobuddy.ui.components.PowerDisplayControl(display)) {
                    WorkoutScreen(
                        WorkoutUiState(workout, state, ergLabel = ErgLabel.WATERROWER),
                        band = { PelotonBand(frame, workout, state.blockIndex, state.blockFraction) },
                        card = frame.takeIf { it.restRows.isNotEmpty() }?.let { { RestStanding(it, power, state.block.target as? Target.Power) } },
                        note = "Groep van Mark · 6 roeiers",
                    )
                }
            }
        }
    }

    @Test
    fun whoLostTheConnectionStaysInSight() {
        val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group").apply { mkdirs() }
        for ((name, at) in listOf("race" to 480_000L, "rust" to 660_000L)) for (count in listOf(6, 20)) {
            val (frame, state, power) = moment(count, at, silent = 1)
            assertEquals(listOf("SA"), frame.gone.map { it.letters })
            assertEquals(count - 1, frame.dots.size, "one is apart, nobody is lost")
            val scene = ImageComposeScene(822 * 2, 369 * 2, Density(2f)) {
                ErgoTheme(1f) {
                    WorkoutScreen(
                        WorkoutUiState(workout, state, ergLabel = ErgLabel.WATERROWER),
                        band = { PelotonBand(frame, workout, state.blockIndex, state.blockFraction) },
                        card = frame.takeIf { it.restRows.isNotEmpty() }?.let { { RestStanding(it, power, state.block.target as? Target.Power) } },
                        note = "Groep van Mark · $count roeiers",
                    )
                }
            }
            try {
                val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                File(dir, "weg-$name-$count.png").writeBytes(bytes)
            } finally {
                scene.close()
            }
        }
    }
}
