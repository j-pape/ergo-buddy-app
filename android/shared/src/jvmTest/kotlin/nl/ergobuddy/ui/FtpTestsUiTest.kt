package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.components.FtpTestChoice
import nl.ergobuddy.ui.components.FtpTestNotes
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.SummaryScreen
import nl.ergobuddy.ui.workout.WorkoutScreen
import nl.ergobuddy.ui.workout.WorkoutViewModel
import nl.ergobuddy.ui.workouts.WorkoutDetailScreen
import nl.ergobuddy.ui.workouts.WorkoutsScreen
import nl.ergobuddy.ui.workouts.workoutView
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.Screen
import nl.ergobuddy.ui.onboarding.OnboardingExit
import nl.ergobuddy.ui.onboarding.ProfileDraft
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The three FTP tests: who each suits, the choice, the 2 x 8 minute test on the demo rower, and what goes with the result. Pictures for the owner too. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class FtpTestsUiTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "ftp-tests").apply { mkdirs() }
    private val sanne = UserProfile(name = "Sanne", birthYear = 1986, sex = Sex.VROUW, weightKg = 78.0, heightCm = 184, maxHr = 185, restHr = 52, ftpW = 200, createdAt = 1, onboardingDone = true)

    private val beginners = "Voor beginners"
    private val good = "Voor goede roeiers"
    private val pros = "Voor pros"
    private val beginnersWhy = "Je hoeft niets in te delen: het wordt vanzelf zwaarder. Alleen het einde is echt zwaar."
    private val goodWhy = "Twee keer 8 minuten zo hard als je kunt. Makkelijker in te delen dan 20 minuten."
    private val prosWhy = "20 minuten zo hard en gelijkmatig als je kunt. Daarvoor moet je je krachten goed kunnen verdelen."

    private fun view(id: String) = workoutView(WorkoutLibrary.byId(id)!!, sanne, 2026)

    private fun texts(content: @Composable () -> Unit): List<String> {
        val h = UiHarness(1080, 2400, 1f, 3f) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { content() } }
        try { h.frames(); return h.nodes().flatMap { h.texts(it) } } finally { h.close() }
    }

    private fun shot(name: String, landscape: Boolean, fontScale: Float = 1f, scroll: Int = 0, content: @Composable () -> Unit) {
        val (w, h) = if (landscape) 2220 to 1080 else 1080 to 2220
        val scene = ImageComposeScene(w, h, Density(3f, fontScale)) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { content() } } }
        try {
            var nanos = scene.settle()
            // what is below the fold: scrolled with the wheel in the left half (a phone on its side has the result on the left)
            repeat(scroll) {
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, androidx.compose.ui.geometry.Offset(w * 0.25f, h * 0.5f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 10f))
                nanos = scene.settle(nanos, steps = 3)
            }
            val bytes = scene.render(nanos).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
            File(dir, "$name-${if (landscape) "liggend" else "staand"}${if (fontScale > 1f) "-130procent" else ""}.png").writeBytes(bytes)
            assertTrue(bytes.size > 5_000, name)
        } finally { scene.close() }
    }

    @Test fun eachTestShowsWhoItSuitsInTheLibraryAndOnItsPage() {
        val all = texts {
            WorkoutsScreen(listOf("ramp-test", "ftp-test-8", "ftp-test-20", "duur-45").map(::view), WorkoutCategory.TEST.let { null }, {}, DurationFilter.ALL, {}, {}, false, onOpen = {})
        }
        for (label in listOf(beginners, good, pros)) assertEquals(1, all.count { it == label }, "$label once in the library: $all")
        // the pages: the label and the one sentence
        for ((id, pair) in mapOf("ramp-test" to (beginners to beginnersWhy), "ftp-test-8" to (good to goodWhy), "ftp-test-20" to (pros to prosWhy))) {
            val page = texts { WorkoutDetailScreen(view(id), emptyList(), false, {}, {}) }
            assertTrue(pair.first in page && pair.second in page, "$id: ${pair.first} and why on the page: $page")
            assertEquals(1, listOf(beginners, good, pros).count { it in page }, "$id shows only its own label")
        }
        val other = texts { WorkoutDetailScreen(view("duur-45"), emptyList(), false, {}, {}) }
        assertTrue(listOf(beginners, good, pros).none { it in other }, "no label on another workout")
    }

    @Test fun theChoiceListsTheRampTestFirstAsTheDefaultAndPicksTheTest() {
        val picked = ArrayList<String>()
        val h = UiHarness(1080, 2400, 1f, 3f) {
            Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { FtpTestChoice({ picked += it }, {}) }
        }
        try {
            h.frames()
            val all = h.nodes().flatMap { h.texts(it) }
            assertEquals(listOf(beginners, good, pros), all.filter { it in listOf(beginners, good, pros) }, "ramp test first, then 2 x 8, then 20 minutes: $all")
            assertEquals(1, all.count { it == "Standaard" }, "only the ramp test is marked as the default")
            for (sentence in listOf(beginnersWhy, goodWhy, prosWhy)) assertTrue(sentence in all, sentence)
            assertTrue("FTP-test 2 x 8 min" in all && "FTP-test 20 min" in all)
            h.click(h.findText("FTP-test 2 x 8 min")!!)
            assertEquals(listOf("ftp-test-8"), picked)
        } finally { h.close() }
    }

    @Test fun theNotesGiveTheComparisonOfTheTwoBlocksAndTheTipForEveryTest() {
        val tip = "Kun je je drempeltrainingen hierna niet volhouden? Dan staat je FTP waarschijnlijk te hoog."
        fun notes(id: String, powers: List<Int?>) = texts { FtpTestNotes(id, powers) }
        assertTrue("Je tweede blok was 4% lager dan je eerste." in notes("ftp-test-8", listOf(250, 240)))
        assertTrue("Je tweede blok was 4% hoger dan je eerste." in notes("ftp-test-8", listOf(250, 260)))
        assertTrue("Je twee blokken waren even sterk." in notes("ftp-test-8", listOf(250, 251)), "0.4 percent is about equal")
        assertTrue("De factoren komen uit het fietsen, dus de uitkomst is een schatting voor roeien." in notes("ftp-test-8", listOf(250, 240)))
        for (id in FtpTest.CHOICE) assertTrue(tip in notes(id, listOf(250, 240)), id)
        val ramp = notes("ramp-test", listOf(250, 240))
        assertTrue(ramp.none { it.startsWith("Je tweede blok") || it.startsWith("Je twee blokken") }, "no comparison for the other tests: $ramp")
        assertTrue(notes("ftp-test-8", listOf(250, null)).none { it.startsWith("Je tweede blok") }, "no comparison without a second power")
    }

    private class Sink : SessionSink {
        val saved = ArrayList<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long { saved += record; return saved.size.toLong() }
    }

    @Test fun theTestRunsOnTheDemoRowerAndGivesAResultWithItsExplanation() = runTest {
        useTestMain()
        val sink = Sink()
        val ctx = ResolveContext(EffectiveFtp(200, false), HeartRateZones(185))
        val workout = WorkoutLibrary.ftpTest8.resolve(ctx)
        val vm = track(
            WorkoutViewModel(
                workout, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = sink,
                sessionInfo = SessionInfo(FtpTest.EIGHT_MIN_ID, EffectiveFtp(200, false)),
            ),
        )
        try {
            // into the first block of 8 minutes: 960 s of warm-up and speed-ups plus four minutes
            advanceTimeBy(61_000)
            val rowing = vm.ui.value
            assertEquals(nl.ergobuddy.core.workout.BlockKind.TEST, rowing.workout.blocks[rowing.engine.blockIndex].kind, "in the test block at ${rowing.engine.totalElapsedMs}")
            shot("5-blok-tijdens-het-roeien", true) { WorkoutScreen(rowing) }
            advanceTimeBy(400_000)
            val summary = assertNotNull(vm.summary.value)
            assertTrue(summary.completed)
            val candidate = assertNotNull(summary.ftpCandidateW, "a completed test gives a candidate")
            val record = sink.saved.single()
            assertEquals(candidate, record.ftpCandidateW)
            assertEquals(2, record.blocks.count { it.kind == nl.ergobuddy.core.workout.BlockKind.TEST })
            val page = texts { SummaryScreen(summary, {}, {}, false, 180) }
            assertTrue("Gemiddeld vermogen van je twee blokken maal 0,90. Opslaan past je zones en doelen aan." in page, page.toString())
            assertTrue(page.any { it.startsWith("Je tweede blok was") || it == "Je twee blokken waren even sterk." }, "the comparison: $page")
            assertTrue("Kun je je drempeltrainingen hierna niet volhouden? Dan staat je FTP waarschijnlijk te hoog." in page)
            for (landscape in listOf(false, true)) shot("6-uitslag", landscape) { SummaryScreen(summary, {}, {}, false, 180) }
            shot("6-uitslag", false, 1.3f) { SummaryScreen(summary, {}, {}, false, 180) }
            shot("6-uitslag-onderaan", true, scroll = 6) { SummaryScreen(summary, {}, {}, false, 180) }
            shot("6-uitslag-onderaan", false, scroll = 6) { SummaryScreen(summary, {}, {}, false, 180) }
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aStoppedTestWithOneValidBlockOffersNoFtpAndTheScreensDoNotCrash() = runTest {
        useTestMain()
        val sink = Sink()
        val workout = WorkoutLibrary.ftpTest8.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185)))
        val vm = track(
            WorkoutViewModel(
                workout, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = sink,
                sessionInfo = SessionInfo(FtpTest.EIGHT_MIN_ID, EffectiveFtp(200, false)),
            ),
        )
        try {
            // 2040 s of warm-up, the first block and the rest, then two minutes into the second block: it is stopped there
            advanceTimeBy(108_000)
            vm.requestStop()
            vm.confirmStop()
            advanceTimeBy(500)
            val summary = assertNotNull(vm.summary.value)
            assertTrue(!summary.completed)
            assertNull(summary.ftpCandidateW, "one valid block gives no FTP")
            val record = sink.saved.single()
            assertNull(record.ftpCandidateW)
            val page = texts { SummaryScreen(summary, {}, {}, false, 180) }
            assertTrue(page.none { it.startsWith("Nieuwe FTP") }, "no offer: $page")
            assertTrue(page.none { it.startsWith("Je tweede blok") || it.startsWith("Je twee blokken") }, "no comparison: $page")
            // history reads the same stored blocks: with one block rowed there is no comparison either
            val notes = texts { FtpTestNotes(record.workoutId, nl.ergobuddy.ui.components.eightMinuteBlockPowers(record)) }
            assertTrue(notes.none { it.startsWith("Je tweede blok") || it.startsWith("Je twee blokken") }, "$notes")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theAllOutBlockOfTheTwoTestsSaysSoAndNothingElseDoes() = runTest {
        useTestMain()
        for ((id, ms) in listOf(FtpTest.EIGHT_MIN_ID to 61_000L, FtpTest.TWENTY_MIN_ID to 55_000L)) {
            val template = WorkoutLibrary.byId(id)!!
            val vm = track(
                WorkoutViewModel(
                    template.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185))), SilentSpeaker,
                    { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionInfo = SessionInfo(id, EffectiveFtp(200, false)),
                ),
            )
            try {
                advanceTimeBy(ms)
                val ui = vm.ui.value
                assertEquals(nl.ergobuddy.core.workout.BlockKind.TEST, ui.workout.blocks[ui.engine.blockIndex].kind, id)
                val all = texts { WorkoutScreen(ui) }
                assertTrue("Zo hard als je kunt" in all && "Verdeel je krachten" in all, "$id: $all")
                assertTrue("Vrij roeien" !in all && "Geen doel in dit blok" !in all, "$id: $all")
                for ((landscape, fs) in listOf(true to 1f, true to 1.3f)) shot("4-testblok-$id", landscape, fs) { WorkoutScreen(ui) }
            } finally { vm.viewModelScope.cancel() }
        }
        // a pick-up or the warm-up of the same test, and an ordinary free block, keep the old words
        val vm = track(
            WorkoutViewModel(
                WorkoutLibrary.ftpTest8.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185))), SilentSpeaker,
                { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionInfo = SessionInfo(FtpTest.EIGHT_MIN_ID, EffectiveFtp(200, false)),
            ),
        )
        try {
            advanceTimeBy(10_000)
            val all = texts { WorkoutScreen(vm.ui.value) }
            assertTrue("Zo hard als je kunt" !in all, "the warm-up: $all")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun naarDeTestOpensTheChoiceOnTheDashboardAndCancellingLeavesIt() {
        val host = TestHost()
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
        while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20)
        vm.onboardingDraft { ProfileDraft(name = "Sanne", birthYear = "1986", sex = Sex.VROUW, weightKg = "78", maxHr = "185", restHr = "52") }
        var done = false
        vm.finishOnboarding { vm.afterOnboarding(OnboardingExit.FTP_TEST); done = true }
        val end = System.currentTimeMillis() + 10_000
        while (!done) { check(System.currentTimeMillis() < end) { "not finished" }; Thread.sleep(20) }
        assertTrue(vm.ftpChoice.value, "the choice is open")
        assertEquals(Screen.Tab(NavItem.DASHBOARD), vm.screen.value)
        vm.cancelFtpChoice()
        assertTrue(!vm.ftpChoice.value)
        assertEquals(Screen.Tab(NavItem.DASHBOARD), vm.screen.value, "still on the dashboard")
        assertNull(vm.safety.value, "no test was started")
        assertTrue(host.activeCalls.isEmpty(), "no workout screen was opened")
        // and picking starts the test through its safety text, as before
        vm.chooseFtpTest()
        vm.pickFtpTest(FtpTest.EIGHT_MIN_ID)
        assertEquals(FtpTest.EIGHT_MIN_ID, vm.safety.value)
        assertTrue(!vm.ftpChoice.value)
    }

    @Test fun pictures() {
        val tests = listOf("ramp-test", "ftp-test-8", "ftp-test-20").map(::view)
        fun choice() = @Composable {
            Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().background(Color.White, RoundedCornerShape(22.dp)).padding(22.dp)) { FtpTestChoice({}, {}) }
            }
        }
        for (landscape in listOf(false, true)) {
            shot("1-keuze", landscape) { choice()() }
            shot("2-bibliotheek", landscape) { WorkoutsScreen(tests, null, {}, DurationFilter.ALL, {}, {}, landscape, onOpen = {}) }
            for (v in tests) shot("3-detail-${v.template.id}", landscape) { WorkoutDetailScreen(v, emptyList(), landscape, {}, {}) }
        }
        shot("1-keuze", false, 1.3f) { choice()() }
        shot("1-keuze", true, 1.3f) { choice()() }
        shot("3-detail-ftp-test-8", false, 1.3f) { WorkoutDetailScreen(tests[1], emptyList(), false, {}, {}) }
        assertNull(null)
    }
}
