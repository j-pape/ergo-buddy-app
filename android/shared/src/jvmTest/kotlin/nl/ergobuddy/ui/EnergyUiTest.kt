package nl.ergobuddy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import nl.ergobuddy.core.energy.Energy
import nl.ergobuddy.core.energy.EnergyComparisons
import nl.ergobuddy.core.energy.EnergyStamp
import nl.ergobuddy.core.energy.EnergyStore
import nl.ergobuddy.core.energy.SeededPick
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.daysFromCivil
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.device.WorkoutSources
import nl.ergobuddy.erg.DemoErgometerSource
import nl.ergobuddy.speech.SilentSpeaker
import nl.ergobuddy.storage.StoredSession
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.energy.EnergyCard
import nl.ergobuddy.ui.energy.EnergyUi
import nl.ergobuddy.ui.energy.comparisonShort
import nl.ergobuddy.ui.energy.comparisonSentence
import nl.ergobuddy.ui.energy.comparisonTexts
import nl.ergobuddy.ui.energy.energyLine
import nl.ergobuddy.ui.history.HistoryScreen
import nl.ergobuddy.ui.history.ResultScreen
import nl.ergobuddy.ui.theme.ErgoTheme
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.workout.SessionInfo
import nl.ergobuddy.ui.workout.SummaryScreen
import nl.ergobuddy.ui.workout.WorkoutViewModel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The energy generated: the texts, the end screen of a workout, "Nog een" ending up in the history, and the history with its totals. */
@OptIn(ExperimentalCoroutinesApi::class)
class EnergyUiTest : ViewModelTestBase() {
    override val watchdogMs: Long = 300_000L

    private fun texts(width: Int = 1080, height: Int = 2400, fontScale: Float = 1f, content: @Composable () -> Unit): List<String> {
        val h = UiHarness(width, height, fontScale, 3f) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg).padding(16.dp)) { content() } } }
        try { h.frames(); return h.nodes().flatMap { h.texts(it) } } finally { h.close() }
    }

    private fun sentence(id: String, wh: Double) = texts { comparisonSentence(id, wh)?.let { nl.ergobuddy.ui.components.Txt(it) } }.single()
    private fun short(id: String, wh: Double) = texts { comparisonShort(id, wh)?.let { nl.ergobuddy.ui.components.Txt(it) } }.single()

    // ---- the wordings

    @Test fun everyComparisonOfTheTableHasItsWordingsAndNothingElseHasOne() {
        assertEquals(EnergyComparisons.all.map { it.id }.toSet(), comparisonTexts.keys)
    }

    @Test fun theSentencesFollowTheWordingOfTheAmount() {
        assertEquals("Genoeg om 4 koppen thee te zetten.", sentence("thee", 115.1))
        assertEquals("Genoeg om bijna 1 kop thee te zetten.", sentence("thee", 27.0))
        assertEquals("Genoeg om ongeveer 8,5 keer de vaatwasser te laten draaien.", sentence("vaatwasser", 6900.0))
        assertEquals("Genoeg om een gemiddeld huishouden bijna 1 dag van stroom te voorzien.", sentence("huishouden_dag", 6900.0))
        assertEquals("Genoeg om een koelkast ruim 4 dagen te laten draaien.", sentence("koelkast_dag", 1700.0))
        assertEquals("Genoeg om een koelkast 1 dag te laten draaien.", sentence("koelkast_dag", 400.0))
        assertEquals("Genoeg om 12 minuten te stofzuigen.", sentence("stofzuigen_min", 120.0))
        assertEquals("Genoeg om bijna 1 minuut te stofzuigen.", sentence("stofzuigen_min", 9.5))
        assertEquals("Genoeg om ongeveer 1,5 kop thee te zetten.", sentence("thee", 40.0))
        assertEquals("Genoeg om ruim 1 kop thee te zetten.", sentence("thee", 33.0))
        assertEquals("Genoeg om bijna 2 tosti’s te maken.", sentence("tosti", 115.0))
        assertEquals("Genoeg om 1 tosti te maken.", sentence("tosti", 65.0))
        assertEquals("Genoeg om bijna 10 koppen thee te zetten.", sentence("thee", 275.0))
        assertEquals("Genoeg om 12 koppen thee te zetten.", sentence("thee", 335.0))
        assertEquals("Genoeg om bijna 1 minuut warm te douchen.", sentence("douche_min", 240.0))
        assertEquals("Genoeg voor 1 wasbeurt.", sentence("was", 610.0))
        assertEquals("Genoeg voor 3 wasbeurten.", sentence("was", 1810.0))
        assertEquals("Genoeg om een ledlamp 15 uur te laten branden.", sentence("led_uur", 120.0))
        assertEquals("Genoeg om 3 km te rijden met een elektrische auto.", sentence("auto_km", 510.0))
    }

    @Test fun theShortFormsAreOneLine() {
        assertEquals("4 koppen thee", short("thee", 115.1))
        assertEquals("bijna 1 kop thee", short("thee", 27.0))
        assertEquals("ongeveer 8,5 keer de vaatwasser", short("vaatwasser", 6900.0))
        assertEquals("bijna 1 dag stroom voor een huishouden", short("huishouden_dag", 6900.0))
        assertEquals("ruim 4 dagen koelkast", short("koelkast_dag", 1700.0))
        assertEquals("12 minuten stofzuigen", short("stofzuigen_min", 120.0))
        assertEquals("15 uur ledlamp", short("led_uur", 120.0))
        assertEquals("ongeveer 1,5 minuut warm douchen", short("douche_min", 390.0))
    }

    @Test fun everyComparisonReadsWellAtAnAmountOfFourAndAtNearlyOne() {
        for (c in EnergyComparisons.all) for (amount in listOf(0.95, 1.5, 4.0, 4.5, 12.0)) {
            val wh = amount * c.whPerUnit
            val s = sentence(c.id, wh)
            val t = short(c.id, wh)
            assertTrue(s.endsWith("."), s)
            assertTrue(!s.contains("%") && !s.contains("{") && t.isNotBlank() && !t.contains("%"), "$s | $t")
        }
    }

    @Test fun theLineOfAWorkoutHasTheEnergyAndTheShortForm() {
        assertEquals("115 Wh · 4 koppen thee", texts { energyLine(115.1, "thee")?.let { nl.ergobuddy.ui.components.Txt(it) } }.single())
        assertEquals("115 Wh", texts { energyLine(115.1, null)?.let { nl.ergobuddy.ui.components.Txt(it) } }.single())
        assertEquals("1,7 kWh · ruim 4 dagen koelkast", texts { energyLine(1700.0, "koelkast_dag")?.let { nl.ergobuddy.ui.components.Txt(it) } }.single())
        // an id that is not known (a removed comparison): only the energy, no crash
        assertEquals("115 Wh", texts { energyLine(115.1, "everest")?.let { nl.ergobuddy.ui.components.Txt(it) } }.single())
        assertEquals("115 Wh opgewekt", texts { EnergyCard(115.1, "acht_leeg_dom") }.single())
        assertTrue(texts { energyLine(0.2, "thee")?.let { nl.ergobuddy.ui.components.Txt(it) } }.isEmpty(), "nothing for an energy that rounds to nothing")
        assertTrue(texts { energyLine(null, null)?.let { nl.ergobuddy.ui.components.Txt(it) } }.isEmpty())
    }

    // ---- the card

    @Test fun theCardShowsTheEnergyTheSentenceAndTheButton() {
        val page = texts { EnergyCard(115.1, "thee", onAnother = {}) }
        assertEquals(listOf("115 Wh opgewekt", "Nog een", "Genoeg om 4 koppen thee te zetten."), page.filter { it.isNotBlank() })
        val without = texts { EnergyCard(115.1, "thee") }
        assertTrue("Nog een" !in without)
        assertTrue(texts { EnergyCard(0.2, "thee") }.isEmpty(), "no card for nothing")
        assertEquals(listOf("5 Wh opgewekt"), texts { EnergyCard(5.0, null) })
    }

    // ---- the end screen of a workout

    private class Store : EnergyStore {
        val stamps = HashMap<Long, EnergyStamp>()
        val changes = ArrayList<Pair<Long, String>>()
        var recent = listOf<String>()
        override suspend fun stamp(sessionId: Long) = stamps[sessionId]
        override suspend fun recentComparisonIds(limit: Int) = recent
        override suspend fun setComparison(sessionId: Long, comparisonId: String) { changes += sessionId to comparisonId; stamps[sessionId] = stamps.getValue(sessionId).copy(comparisonId = comparisonId) }
    }

    /** Saves like the repository: the energy and a comparison are kept with the session. */
    private class StoringSink(val store: Store, val fail: Boolean = false) : SessionSink {
        val saved = ArrayList<SessionRecord>()
        override suspend fun save(record: SessionRecord): Long {
            if (fail) error("disk full")
            saved += record
            val id = saved.size.toLong()
            val wh = Energy.of(record)
            store.stamps[id] = EnergyStamp(wh, wh?.let { EnergyComparisons.choose(it, store.recent, SeededPick(id.toInt())::next)?.id })
            return id
        }
    }

    private fun TestScope.workoutVm(sink: SessionSink?, store: EnergyStore?, seed: Int = 0) = track(
        WorkoutViewModel(
            nl.ergobuddy.core.workout.DemoWorkouts.pyramid, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } },
            sessionSink = sink, energyStore = store, random = SeededPick(seed)::next,
        ),
    )

    @Test fun aFinishedWorkoutShowsItsEnergyWithTheStoredComparison() = runTest {
        useTestMain()
        val store = Store()
        val sink = StoringSink(store)
        val vm = workoutVm(sink, store)
        try {
            assertNull(vm.energy.value)
            advanceTimeBy(60_000)
            vm.requestStop(); vm.confirmStop()
            advanceTimeBy(500); runCurrent()
            val energy = assertNotNull(vm.energy.value)
            assertEquals(Energy.of(sink.saved.single())!!, energy.wh, 1e-9)
            assertEquals(store.stamps.getValue(1).comparisonId, energy.comparisonId)
            assertTrue(energy.canChange)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun anotherOneShowsADifferentComparisonAndKeepsItForTheHistory() = runTest {
        useTestMain()
        val store = Store()
        val vm = workoutVm(StoringSink(store), store)
        try {
            advanceTimeBy(60_000)
            vm.requestStop(); vm.confirmStop()
            advanceTimeBy(500); runCurrent()
            val seen = mutableListOf(vm.energy.value!!.comparisonId!!)
            repeat(4) {
                vm.anotherEnergy(); runCurrent()
                val now = vm.energy.value!!.comparisonId!!
                assertNotEquals(seen.last(), now, "another is another")
                assertEquals(now, store.stamps.getValue(1).comparisonId, "what the history will show")
                seen += now
            }
            assertEquals(4, store.changes.size)
            assertTrue(seen.toSet().size >= 4, "$seen")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aFailedSaveStillShowsTheCard() = runTest {
        useTestMain()
        val store = Store()
        val vm = workoutVm(StoringSink(store, fail = true), store)
        try {
            advanceTimeBy(60_000)
            vm.requestStop(); vm.confirmStop()
            advanceTimeBy(500); runCurrent()
            assertTrue(vm.saveFailed.value)
            val energy = assertNotNull(vm.energy.value)
            assertNotNull(energy.comparisonId)
            // and "Nog een" works without anything to store it in
            vm.anotherEnergy(); runCurrent()
            assertNotEquals(energy.comparisonId, vm.energy.value!!.comparisonId)
            assertTrue(store.changes.isEmpty())
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aWorkoutWithoutASinkShowsTheCardToo() = runTest {
        useTestMain()
        val vm = workoutVm(null, null)
        try {
            advanceTimeBy(60_000)
            vm.requestStop(); vm.confirmStop()
            advanceTimeBy(500); runCurrent()
            assertNotNull(vm.energy.value)
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun aWorkoutStoppedAtOnceHasNothingToShow() = runTest {
        useTestMain()
        val store = Store()
        val vm = workoutVm(StoringSink(store), store)
        try {
            advanceTimeBy(1_000)
            vm.requestStop(); vm.confirmStop()
            advanceTimeBy(500); runCurrent()
            assertNull(vm.energy.value, "no card for an energy that rounds to nothing")
        } finally { vm.viewModelScope.cancel() }
    }

    @Test fun theSavedWorkoutReallyShowsTheSameInTheHistory() = runTest {
        useTestMain()
        val host = TestHost()
        val vm = workoutVm(host.data.sessions, host.data.sessions)
        try {
            advanceTimeBy(60_000)
            vm.requestStop(); vm.confirmStop()
            advanceTimeBy(500)
            // the database works on its own threads: wait for it
            awaitFor { vm.energy.value != null }
            vm.anotherEnergy()
            val chosen = vm.energy.value!!.comparisonId
            awaitFor { host.data.sessions.all().singleOrNull()?.comparisonId == chosen }
            val stored = host.data.sessions.all().single()
            assertEquals(chosen, stored.comparisonId)
            assertEquals(vm.energy.value!!.wh, stored.energyWh!!, 1e-9)
        } finally { vm.viewModelScope.cancel() }
    }

    private suspend fun TestScope.awaitFor(condition: suspend () -> Boolean) {
        repeat(400) {
            runCurrent()
            if (condition()) return
            Thread.sleep(15)
        }
        error("did not happen in time")
    }

    // ---- the history

    private val offset = 60
    private fun ms(y: Int, m: Int, d: Int, h: Int = 18) = (daysFromCivil(y, m, d) * 24 + h - 1) * 3_600_000L
    private val now = ms(2026, 12, 21, 10)

    private fun stored(id: Long, startedAt: Long, wh: Double?, comparison: String?, name: String = "Duurtraining 3×10", demo: Boolean = false): StoredSession {
        val base = nl.ergobuddy.share.duur(name = name)
        return StoredSession(id, base.copy(startedAtMs = startedAt, source = base.source?.copy(demo = demo)), "u$id", wh, comparison)
    }

    private fun history(sessions: List<StoredSession>, landscape: Boolean = false, nowMs: Long? = now, period: nl.ergobuddy.core.energy.PeriodType = nl.ergobuddy.core.energy.PeriodType.SEASON): @Composable () -> Unit = {
        HistoryScreen(sessions, nl.ergobuddy.core.history.Last7Days(3, 7200, 20_000), listOf(60, 0, 90, 120, 45, 0, 80, 100), 12, offset, landscape, {}, {}, header = false, nowMs = nowMs, initialPeriod = period)
    }

    private fun some(count: Int, whEach: Double = 115.0) = (1..count).map { i ->
        val id = EnergyComparisons.all[i % 5].id
        stored(i.toLong(), now - (count - i) * 2L * 86_400_000L / 3, whEach, id)
    }

    @Test fun theHistoryShowsALinePerWorkoutAndTheSeasonTotal() {
        val sessions = some(60)
        for (landscape in listOf(false, true)) {
            val page = texts(if (landscape) 2400 else 1080, if (landscape) 1080 else 5400) { history(sessions, landscape)() }
            assertTrue("Dit seizoen: 6,9 kWh · 60 workouts" in page, "landscape=$landscape: ${page.take(30)}")
            assertTrue(page.any { it.startsWith("115 Wh · ") }, "a line per workout")
            assertTrue(page.count { it == "Week" } == 1 && "Maand" in page && "Seizoen" in page && "Alles" in page)
            assertTrue(page.any { it.startsWith("Genoeg om ") }, "the comparison of the total")
        }
    }

    @Test fun oneWorkoutIsSingular() {
        val page = texts { history(some(1), nowMs = now)() }
        assertTrue("Dit seizoen: 115 Wh · 1 workout" in page, page.toString())
    }

    @Test fun theTotalChoiceFollowsThePeriod() {
        val sessions = listOf(
            stored(1, ms(2026, 12, 21, 8), 100.0, "thee"), stored(2, ms(2026, 12, 15), 200.0, "thee"), stored(3, ms(2026, 12, 1), 300.0, "thee"),
            stored(4, ms(2026, 10, 1), 400.0, "thee"), stored(5, ms(2026, 8, 31), 500.0, "thee"),
        )
        val h = UiHarness(1080, 2400, 1f, 3f) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { history(sessions)() } } }
        try {
            h.frames()
            fun page() = h.nodes().flatMap { h.texts(it) }
            assertTrue("Dit seizoen: 1,0 kWh · 4 workouts" in page(), page().toString())
            h.click(h.findText("Week")!!); h.frames()
            assertTrue("Deze week: 100 Wh · 1 workout" in page(), page().toString())
            h.click(h.findText("Maand")!!); h.frames()
            assertTrue("Deze maand: 600 Wh · 3 workouts" in page(), page().toString())
            h.click(h.findText("Alles")!!); h.frames()
            assertTrue("Alles: 1,5 kWh · 5 workouts" in page(), page().toString())
        } finally { h.close() }
    }

    @Test fun anEmptyPeriodShowsTheLatestOneWithItsName() {
        val sessions = listOf(stored(1, ms(2026, 11, 20), 100.0, "thee"), stored(2, ms(2026, 11, 3), 200.0, "thee"), stored(3, ms(2025, 12, 1), 50.0, "thee"))
        val h = UiHarness(1080, 2400, 1f, 3f) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { history(sessions)() } } }
        try {
            h.frames()
            fun page() = h.nodes().flatMap { h.texts(it) }
            h.click(h.findText("Week")!!); h.frames()
            assertTrue("Week van 16 november: 100 Wh · 1 workout" in page(), page().toString())
            h.click(h.findText("Maand")!!); h.frames()
            assertTrue("November 2026: 300 Wh · 2 workouts" in page(), page().toString())
        } finally { h.close() }
        // next season: the previous one is named
        val later = now + 290L * 86_400_000L
        val h2 = UiHarness(1080, 2400, 1f, 3f) { ErgoTheme(1f) { Box(Modifier.fillMaxSize().background(Palette.bg)) { history(sessions, nowMs = later)() } } }
        try {
            h2.frames()
            assertTrue("Seizoen 2026/2027: 300 Wh · 2 workouts" in h2.nodes().flatMap { h2.texts(it) }, h2.nodes().flatMap { h2.texts(it) }.toString())
        } finally { h2.close() }
    }

    @Test fun demoSessionsShowTheirLineButNeverCount() {
        val sessions = listOf(stored(1, ms(2026, 12, 20), 115.0, "thee", demo = true), stored(2, ms(2026, 12, 19), 200.0, "thee"))
        val page = texts { history(sessions)() }
        assertTrue("Dit seizoen: 200 Wh · 1 workout" in page, page.toString())
        assertTrue("115 Wh · 4 koppen thee" in page, "the line of the demo session shows")
    }

    @Test fun withoutAnyEnergyThereIsNoTotalCard() {
        val sessions = listOf(stored(1, ms(2026, 12, 20), null, null), stored(2, ms(2026, 12, 19), null, null), stored(3, ms(2026, 12, 18), 100.0, "thee", demo = true))
        val page = texts { history(sessions)() }
        assertTrue(page.none { it == "Seizoen" || it.startsWith("Dit seizoen") || it.endsWith(" Wh") }, page.toString())
    }

    @Test fun theResultPageShowsTheSameCardWithoutAnotherButton() {
        val s = stored(1, ms(2026, 12, 20), 115.1, "thee")
        val page = texts {
            ResultScreen(s, emptyList(), HeartRateZones(185), "zondag 20 december 2026", null, 200, false, {}, {})
        }
        assertTrue("115 Wh opgewekt" in page, page.toString())
        assertTrue("Genoeg om 4 koppen thee te zetten." in page)
        assertTrue("Nog een" !in page)
        val none = texts { ResultScreen(stored(2, ms(2026, 12, 20), null, null), emptyList(), HeartRateZones(185), "zondag 20 december 2026", null, 200, false, {}, {}) }
        assertTrue(none.none { it.endsWith("opgewekt") })
    }

    @Test fun theEndScreenShowsTheCardInPortraitAndLandscape() {
        val w = nl.ergobuddy.core.workout.DemoWorkouts.pyramid
        val summary = nl.ergobuddy.ui.workout.WorkoutSummary(w, true, 2_040_000, 188.0, 151.0, w.blocks.indices.map { nl.ergobuddy.core.workout.BlockResult(it, 60_000, 50_000) }, record = nl.ergobuddy.share.duur())
        for ((wd, ht) in listOf(1080 to 2400, 2400 to 1080)) {
            val page = texts(wd, ht) { SummaryScreen(summary, {}, energy = EnergyUi(115.1, "thee", true)) }
            assertTrue("115 Wh opgewekt" in page, page.toString())
            assertTrue("Genoeg om 4 koppen thee te zetten." in page)
            assertTrue("Nog een" in page)
            val single = texts(wd, ht) { SummaryScreen(summary, {}, energy = EnergyUi(115.1, "thee", false)) }
            assertTrue("115 Wh opgewekt" in single && "Nog een" !in single)
            assertTrue(texts(wd, ht) { SummaryScreen(summary, {}) }.none { it.endsWith("opgewekt") })
        }
    }

    // ---- pictures for the owner

    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "energie").apply { mkdirs() }

    private fun shotAll(name: String, content: @Composable (landscape: Boolean) -> Unit) {
        for (landscape in listOf(false, true)) ReferencePhone.shot(dir, name, landscape) { content(landscape) }
        ReferencePhone.shot(dir, "$name-130procent", false, fontScale = 1.3f) { content(false) }
    }

    @Test fun picturesOfTheEndScreenAndTheHistory() {
        val w = nl.ergobuddy.core.workout.DemoWorkouts.pyramid
        val record = nl.ergobuddy.share.duur()
        val summary = nl.ergobuddy.ui.workout.WorkoutSummary(w, true, 2_820_000, 114.0, 115.0, w.blocks.indices.map { nl.ergobuddy.core.workout.BlockResult(it, 60_000, if (it % 2 == 0) 50_000 else 20_000) }, record = record, distanceM = record.distanceM)
        val wh = Energy.of(record)!!
        shotAll("1-eindscherm") { _ -> SummaryScreen(summary, {}, sharing = nl.ergobuddy.share.FakeImageSharing(), utcOffsetMinutes = 60, energy = EnergyUi(wh, "thee", true)) }
        shotAll("2-eindscherm-lange-zin") { _ -> SummaryScreen(summary, {}, sharing = nl.ergobuddy.share.FakeImageSharing(), utcOffsetMinutes = 60, energy = EnergyUi(6500.0, "huishouden_dag", true)) }
        shotAll("2b-eindscherm-alleen-wh") { _ -> SummaryScreen(summary, {}, sharing = nl.ergobuddy.share.FakeImageSharing(), utcOffsetMinutes = 60, energy = EnergyUi(5.0, null, false)) }
        // history: a season of workouts of all sizes
        val sizes = listOf(60.0, 115.0, 95.0, 240.0, 35.0, 130.0, 160.0, 75.0, 310.0, 22.0)
        val pick = SeededPick(5)
        val recent = ArrayList<String>()
        val list = (1..60).map { i ->
            val e = sizes[i % sizes.size] * (1 + (i % 7) * 0.05)
            val c = EnergyComparisons.choose(e, recent, pick::next)?.id
            if (c != null) recent.add(0, c)
            stored(i.toLong(), now - (60 - i) * 86_400_000L * 2 / 3, e, c, name = listOf("Duurtraining 3×10", "Pyramide", "Drempel 3×8", "Rustige duur 45 min", "Tabata-roeien")[i % 5])
        }.reversed()
        shotAll("3-historie") { l -> history(list, l)() }
        // a week that has nothing: the latest week with workouts, by name
        val old = list.map { it.copy(record = it.record.copy(startedAtMs = it.record.startedAtMs - 40L * 86_400_000L)) }
        shotAll("4-historie-vorige-week") { l -> history(old, l, period = nl.ergobuddy.core.energy.PeriodType.WEEK)() }
        shotAll("4c-historie-vorige-maand") { l -> history(old, l, period = nl.ergobuddy.core.energy.PeriodType.MONTH)() }
        val one = listOf(old.first())
        ReferencePhone.shot(dir, "4b-historie-een-workout", false) { history(one)() }
        // result page of one session
        shotAll("5-resultaatpagina") { l -> ResultScreen(list.first(), emptyList(), HeartRateZones(185), "maandag 21 december 2026", null, 200, l, {}, {}) }
    }

    @Test fun theEndScreenOfAnFtpTestKeepsTheResultFirstAndTheEnergyBelowIt() = runTest {
        useTestMain()
        val store = Store()
        val workout = WorkoutLibrary.ftpTest8.resolve(ResolveContext(EffectiveFtp(200, false), HeartRateZones(185)))
        val vm = track(
            WorkoutViewModel(
                workout, SilentSpeaker, { DemoErgometerSource(it, timeScale = 20.0).let { d -> WorkoutSources(d, null, d) } }, sessionSink = StoringSink(store),
                sessionInfo = SessionInfo(nl.ergobuddy.core.profile.FtpTest.EIGHT_MIN_ID, EffectiveFtp(200, false)), energyStore = store, random = SeededPick(3)::next,
            ),
        )
        try {
            advanceTimeBy(461_000)
            runCurrent()
            val summary = assertNotNull(vm.summary.value)
            val energy = assertNotNull(vm.energy.value)
            val page = texts(1080, 3000) { SummaryScreen(summary, {}, {}, false, 180, energy = energy) }
            val offer = page.indexOfFirst { it.startsWith("Nieuwe FTP") }
            val card = page.indexOfFirst { it.endsWith("opgewekt") }
            assertTrue(offer in 0 until card, "the FTP offer comes before the energy card: $page")
            shotAll("6-eindscherm-ftp-test") { _ -> SummaryScreen(summary, {}, {}, false, 180, energy = energy) }
            ReferencePhone.shot(dir, "6-eindscherm-ftp-test-onderaan", false, scroll = 8) { SummaryScreen(summary, {}, {}, false, 180, energy = energy) }
        } finally { vm.viewModelScope.cancel() }
    }
}
