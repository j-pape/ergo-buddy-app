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
import nl.ergobuddy.core.group.Game
import nl.ergobuddy.core.race.RaceCourse
import nl.ergobuddy.core.race.RaceEngine
import nl.ergobuddy.core.race.RaceEntry
import nl.ergobuddy.core.race.RaceGame
import nl.ergobuddy.core.race.RaceOpponent
import nl.ergobuddy.core.race.RaceRanking
import nl.ergobuddy.core.race.RaceTrack
import nl.ergobuddy.core.workout.WorkoutSample
import nl.ergobuddy.erg.ConnectionDot
import nl.ergobuddy.group.ConnectionState
import nl.ergobuddy.group.GroupPreview
import nl.ergobuddy.group.GroupRaceUi
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.LobbyMember
import nl.ergobuddy.group.RaceRower
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.GroupActions
import nl.ergobuddy.ui.group.GroupContext
import nl.ergobuddy.ui.group.GroupPage
import nl.ergobuddy.ui.group.GroupRaceResult
import nl.ergobuddy.ui.group.LaneWords
import nl.ergobuddy.ui.group.lanes
import nl.ergobuddy.ui.group.line
import nl.ergobuddy.ui.race.RacePhase
import nl.ergobuddy.ui.race.RaceResultUi
import nl.ergobuddy.ui.race.RaceScreen
import nl.ergobuddy.ui.race.RaceUiState
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.ErgLabel
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** A race of a group on the reference phone and at 700x330 dp: lobby, the race with 6 and 20 rowers, the broken 2k, stopping and the standing. */
@OptIn(ExperimentalComposeUiApi::class)
class GroupRaceScreenshotTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "group-race").apply { mkdirs() }
    private val names = listOf("Yara", "Noor", "Jij", "Milan", "Daan", "Lotte", "Tijn", "Saar", "Bram", "Lieke", "Sem", "Eva", "Finn", "Julia", "Luuk", "Zoë", "Mees", "Nina", "Thijs", "Pien")

    private fun shot(name: String, width: Int = 822, height: Int = 369, content: @Composable () -> Unit) {
        for ((tag, w, h) in listOf(Triple("telefoon", width, height), Triple("700x330", 700, 330))) {
            val scene = ImageComposeScene(w * 2, h * 2, Density(2f, 1f)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { content() } } }
            try {
                val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
                File(dir, "$name-$tag.png").writeBytes(bytes)
                assertTrue(bytes.size > 5_000, name)
            } finally { scene.close() }
        }
    }

    /** A rower at a steady speed until [atMs]; [stoppedAt] = gave up then. */
    private fun track(course: RaceCourse, speed: Double, atMs: Long, stoppedAt: Long? = null): RaceTrack {
        val track = RaceTrack(course)
        val until = stoppedAt ?: atMs
        var t = 1_000L
        var before = 0.0
        while (t <= until && !track.isFinished) {
            val metres = minOf(speed * t / 1000.0, course.totalMetres.toDouble())
            for (leg in course.legs.indices) {
                val end = course.legStart(leg + 1)
                if (before < end && metres >= end) track.add(nl.ergobuddy.core.race.RacePoint((end / speed * 1000).toLong(), leg, course.legs[leg].metres.toDouble()))
            }
            if (!track.isFinished && metres < course.totalMetres) {
                val leg = course.legAt(metres)
                track.add(nl.ergobuddy.core.race.RacePoint(t, leg, metres - course.legStart(leg)))
            }
            before = metres
            t += 1_000
        }
        return track
    }

    private class Field(val race: GroupRaceUi, val ownMetres: Double, val own: RaceEngine)

    private var speed: (Int) -> Double = { 4.6 - it * 0.04 }

    private fun field(course: RaceCourse, count: Int, atMs: Long, stopped: Set<Int> = emptySet()): Field {
        val engine = RaceEngine(course, null)
        engine.start(10_000)
        var t = 10_000L
        var strokes = 0
        while (t < 10_000 + atMs && engine.tick(t).status == nl.ergobuddy.core.race.RaceStatus.RUNNING) {
            t += 1_000
            if (t / 1000 % 2 == 0L) strokes++
            engine.onSample(WorkoutSample(t, if (2 in stopped && t > 10_000 + atMs / 2) 0.0 else 262.0, 30.0, 168.0, null, strokes))
            engine.tick(t)
        }
        val tracks = (0 until count).map { if (it == 2) engine.track else track(course, speed(it), atMs, if (it in stopped) atMs / 2 else null) }
        val entries = tracks.mapIndexed { i, t -> RaceEntry("m$i", i.toLong(), t, out = i in stopped) }
        val ranking = RaceRanking.rank(entries)
        val rowers = ranking.rows.map { row ->
            val i = row.id.drop(1).toInt()
            val leader = tracks[ranking.rows.first().id.drop(1).toInt()]
            val gap = nl.ergobuddy.core.race.RaceGap.between(tracks[i], tracks[i].lastElapsedMs, leader, 3_000).seconds
            RaceRower(row.id, names[i], names[i].take(2).uppercase(), i, i == 2, tracks[i].courseMetresAt(atMs), maxOf(0.0, -(gap ?: 0.0)), tracks[i].legTimesMs())
        }
        return Field(GroupRaceUi(rowers, ranking), tracks[2].courseMetresAt(atMs), engine)
    }

    private fun race(name: String, course: RaceCourse, count: Int, atMs: Long, stopped: Set<Int> = emptySet()) {
        val f = field(course, count, atMs, stopped)
        val state = f.own.tick(10_000 + atMs)
        val ui = RaceUiState(
            course, RacePhase.RACING, null, state, RaceOpponent(RaceOpponent.NONE, null), false, null, 168, 5, true, ErgLabel.PM5,
            ConnectionDot.CONNECTED, ConnectionDot.CONNECTED, true, false, null,
        )
        val words = LaneWords("%1\$s m te gaan", "snelste", "nog uitroeien", "+%1\$s s", "gestopt")
        shot(name) { RaceScreen(ui, lanes(course, f.race, state, "JIJ", words), onToggleVoice = {}, onStop = {}, group = line(course, f.race, state, 0.4)) }
    }

    private fun result(name: String, course: RaceCourse, count: Int, atMs: Long, stopped: Set<Int> = emptySet()) {
        val f = field(course, count, atMs, stopped)
        val run = f.own.run()
        val game = RaceGame(
            course = course.id, complete = true, dataGap = false, finishMs = run.finishMs, scoredMs = run.scoredMs, legMs = run.legTimesMs,
            checkpointsMs = run.checkpointsMs.orEmpty(), stoppedDm = null, machineMetres = null, opponent = RaceOpponent(RaceOpponent.NONE, null),
        )
        val own = RaceResultUi(game, 0, run.scoredMs, false, false, null, null, null, null, 30, 168, null, false, false)
        shot(name, 411, 820) { Box(Modifier.fillMaxSize().padding(16.dp)) { GroupRaceResult(course, f.race, own, false, {}, {}) } }
        shot("$name-liggend") { Box(Modifier.fillMaxSize().padding(16.dp)) { GroupRaceResult(course, f.race, own, true, {}, {}) } }
    }

    private fun lobby(name: String, count: Int) {
        val members = (0 until count).map {
            LobbyMember("m$it", names[it], self = it == 2, starter = it == 0, rowerConnected = it % 5 != 4, left = false, away = false, letters = names[it].take(2).uppercase(), colour = it)
        }
        val preview = GroupPreview("", "", emptyList(), 0, false, game = Game.Race(RaceCourse.M2000))
        val state = GroupUiState(GroupStep.InLobby(Lobby("48251973", "Race 2 km", 0, null, starter = false, members = members, connection = ConnectionState.Online, preview = preview)))
        val context = GroupContext("Jij", true, emptyList(), 1_798_000_000_000) { 60 }
        shot(name) { Box(Modifier.fillMaxSize().padding(10.dp)) { GroupPage(state, context, GroupActions(), true) } }
    }

    @Test fun everyStateOfAGroupRace() {
        lobby("wachtruimte", 6)
        lobby("wachtruimte-20", 20)
        race("race-6", RaceCourse.M2000, 6, 310_000)
        race("race-20", RaceCourse.M2000, 20, 310_000)
        race("race-20-finish", RaceCourse.M2000, 20, 450_000)
        race("broken-uitroeien", RaceCourse.BROKEN_2000, 6, 280_000)
        race("broken-sprint", RaceCourse.BROKEN_2000, 6, 420_000)
        race("gestopt", RaceCourse.M2000, 6, 310_000, stopped = setOf(4))
        // one who stopped early, one very slow and one very fast: the own boat stays in the picture, those are pinned at the edge
        speed = { listOf(7.5, 4.6, 4.52, 1.6, 4.4, 4.35)[it % 6] }
        race("ver-uit-elkaar", RaceCourse.M2000, 6, 330_000, stopped = setOf(5))
        speed = { 4.6 - it * 0.04 }
        result("uitslag-voorlopig", RaceCourse.M2000, 6, 450_000, stopped = setOf(5))
        result("uitslag", RaceCourse.M2000, 6, 700_000, stopped = setOf(5))
        result("uitslag-broken", RaceCourse.BROKEN_2000, 6, 700_000)
    }
}
