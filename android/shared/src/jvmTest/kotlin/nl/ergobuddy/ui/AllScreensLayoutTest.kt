package nl.ergobuddy.ui

import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.onboarding.OnboardingScreen
import nl.ergobuddy.ui.onboarding.OnboardingActions
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.OnboardingState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.core.profile.EffectiveFtp
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.session.BlockRecord
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.core.workout.library.ResolveContext
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.core.workout.library.resolve
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.components.LocalAppInsets
import nl.ergobuddy.ui.theme.ErgoTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import nl.ergobuddy.core.plan.Level
import nl.ergobuddy.core.plan.PlanCatalog
import nl.ergobuddy.core.plan.PlanGoal
import nl.ergobuddy.core.plan.PlanProgress
import nl.ergobuddy.core.plan.PlanRequest
import nl.ergobuddy.core.plan.PlannedWorkout
import nl.ergobuddy.core.plan.RunningPlan
import nl.ergobuddy.storage.TestAdviceEntity
import nl.ergobuddy.storage.toStored
import nl.ergobuddy.ui.plan.PlanContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.storage.importing.ImportKind
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.importing.SkipReason
import nl.ergobuddy.storage.importing.Skipped
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.storage.sync.SyncResult
import nl.ergobuddy.ui.account.AccountActions
import nl.ergobuddy.ui.account.AccountPage
import nl.ergobuddy.ui.account.ImportActions
import nl.ergobuddy.ui.account.ImportError
import nl.ergobuddy.ui.account.ImportPage
import nl.ergobuddy.ui.account.ImportUiState
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.NavShell
import nl.ergobuddy.ui.settings.SettingsChips
import nl.ergobuddy.ui.plan.WizardStep
import java.io.File
import kotlin.test.BeforeTest
import nl.ergobuddy.core.language.Language
import nl.ergobuddy.core.language.LanguageChoice
import nl.ergobuddy.language.AppLanguage
import nl.ergobuddy.ui.components.LocalLanguage
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Walks through ALL main screens at the reference phone size, portrait and landscape, at font scale 1.0 and 1.15, with realistic data (3-digit watts, durations
 * over an hour, long workout names, a long profile name) and fails on any text that is cut off ("..."), clipped, or broken into single characters
 * (a one-word text on more than one line, or more lines than words). A new screen that squeezes a value or a button fails here.
 */
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
open class AllScreensLayoutTest : ViewModelTestBase() {
    /** The language every screen is shown in; [AllScreensLayoutEnglishTest] runs all of these in English. */
    protected open val language: Language = Language.DUTCH

    /** A text of the screens in [language], to find a button or a title. */
    private fun t(dutch: String, english: String) = if (language == Language.DUTCH) dutch else english

    private val screenshots: File get() = if (language == Language.DUTCH) ReferencePhone.dir else File(ReferencePhone.dir.path + "-en")

    @BeforeTest
    fun useTheLanguage() = AppLanguage.use(language)

    private fun chosen(vm: AppViewModel) {
        // first the decision of the first start, which runs on another thread here and would otherwise land on top of this choice
        runBlocking { withTimeout(10_000) { vm.languageChoice.first { it != null } } }
        vm.setLanguage(if (language == Language.DUTCH) LanguageChoice.DUTCH else LanguageChoice.ENGLISH)
    }

    // many full-screen renders; on a busy machine they take more than the default 90 s
    override val watchdogMs: Long = 300_000L
    private val profile = UserProfile(
        name = "Thomas", birthYear = 1990, sex = Sex.MAN, weightKg = 81.0, heightCm = 186, maxHr = 190, restHr = 58, ftpW = 230, ftpTestedAt = 1_794_000_000_000L,
        createdAt = 1, onboardingDone = true,
    )
    private val day = 86_400_000L
    private val now = TestHost().now

    private fun session(id: String, name: String, daysAgo: Int, durationSec: Int, watts: Int, hr: Int, pct: Int): SessionRecord {
        val t = WorkoutLibrary.byId(id)!!
        val w = t.resolve(ResolveContext(EffectiveFtp(230, false), HeartRateZones(190)))
        val blocks = w.blocks.mapIndexed { i, b -> BlockRecord(i, b.name, b.kind, "", b.durationSec, if (b.target == null) null else pct, watts, hr) }
        return SessionRecord(id, name, now - daysAgo * day, durationSec, durationSec * 4, watts, hr, 116, 24, pct, 200, false, true, null, blocks, emptyList())
    }

    // 3-digit watts, a session over an hour, long names
    private val records = listOf(
        session("duurtraining-3x10", "Duurtraining 3×10 minuten", 0, 2820, 114, 115, 76),
        session("pyramide-4x4", "FTP-test (ramp) met een lange naam", 0, 328, 99, 121, 100),
        session("herstelroeien-20", "Herstelroeien", 2, 3900, 112, 118, 95),
        session("tempotraining-4x6", "Tempotraining 4×6", 4, 2100, 176, 158, 81),
        session("sprint-8x30", "Sprint 8×30", 6, 1500, 231, 169, 60),
    )

    private class Probe(val scene: ImageComposeScene) {
        fun nodes(): List<SemanticsNode> {
            val out = ArrayList<SemanticsNode>()
            fun walk(n: SemanticsNode) { out += n; n.children.forEach(::walk) }
            scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
            return out
        }
        fun text(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        fun layout(n: SemanticsNode): TextLayoutResult? {
            val out = ArrayList<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            return out.firstOrNull()
        }
    }

    /** What is wrong with the words on a screen (everything a rower reads or hears read out); nothing to check in Dutch. */
    protected open fun wording(label: String, texts: List<String>): List<String> = emptyList()

    private fun problems(label: String, p: Probe): List<String> {
        val out = ArrayList<String>()
        out += wording(label, p.nodes().flatMap { listOfNotNull(p.text(it)) + it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() })
        for (n in p.nodes()) {
            val t = p.text(n)?.takeIf { it.isNotBlank() } ?: continue
            val lay = p.layout(n) ?: continue
            // the layout result of a node that was measured again at another width (a stale one) says nothing about what is on the screen
            if (kotlin.math.abs(lay.size.width - n.size.width) > 2) continue
            val words = t.trim().split(Regex("[ \n]+")).size   // a no-break space keeps "114 W" one word
            val cut = (0 until lay.lineCount).any { lay.isLineEllipsized(it) }
            val perChar = (words == 1 && lay.lineCount > 1) || lay.lineCount > words
            if (cut || perChar) out += "$label: \"${t.replace('\n', '/')}\" ${if (cut) "is cut off" else ""} ${if (perChar) "breaks inside a word (${lay.lineCount} lines)" else ""} [node ${n.size.width}x${n.size.height} px, layout ${lay.size.width}x${lay.size.height}, parent ${n.parent?.size?.width}]"
        }
        return out
    }

    private fun screens(): List<Pair<String, (AppViewModel) -> Unit>> = listOf(
        "dashboard" to { vm -> vm.open(NavItem.DASHBOARD) },
        "workouts" to { vm -> vm.open(NavItem.WORKOUTS) },
        "workout-detail" to { vm -> vm.openWorkoutDetail("pyramide-4x4") },
        "workout-detail-ftp-test" to { vm -> vm.openWorkoutDetail("ftp-test-20") },
        "history" to { vm -> vm.open(NavItem.HISTORY) },
        "wizard" to { vm -> vm.openWizard() },
        "settings" to { vm -> vm.open(NavItem.SETTINGS) },
        "settings-profile" to { vm -> vm.openSettings(SettingsPage.PROFILE) },
        "settings-zones" to { vm -> vm.openSettings(SettingsPage.ZONES) },
        "settings-power" to { vm -> vm.openSettings(SettingsPage.POWER) },
        "settings-language" to { vm -> vm.openSettings(SettingsPage.LANGUAGE) },
        "settings-devices" to { vm -> vm.openSettings(SettingsPage.DEVICES) },
        "settings-privacy" to { vm -> vm.openSettings(SettingsPage.PRIVACY) },
        "settings-about" to { vm -> vm.openSettings(SettingsPage.ABOUT) },
        "pairing" to { vm -> vm.startWorkout("duur-45") },
        "wipe-dialog" to { vm -> vm.openSettings(SettingsPage.PRIVACY); vm.askWipe(true) },
    )

    // ---- with the account feature in the build: one more settings entry and chip, and the account page of the real app
    private fun accountScenarios(): List<Scenario> = listOf(
        Scenario("account-settings", account = true) { vm -> vm.open(NavItem.SETTINGS) },
        Scenario("account-settings-page", account = true) { vm -> vm.openSettings(SettingsPage.ACCOUNT) },
        Scenario("account-settings-privacy", account = true) { vm -> vm.openSettings(SettingsPage.PRIVACY) },
    )

    // ---- screens of the training plan and the fitness tab: a running plan (week 2, Monday 21 December 2026) with the workouts of week 1 rowed
    private val monday = 20_808L
    private val progress = PlanProgress(PlanCatalog.forFtp(200))
    private fun request(goal: PlanGoal = PlanGoal.FASTER_2K, days: List<Int> = listOf(1, 4, 6)) = PlanRequest(goal, 8, 3, 45, Level.ONCE_OR_TWICE, monday - 7, days)

    private class Scenario(val name: String, val plan: RunningPlan? = null, val plannedTest: Boolean = false, val account: Boolean = false, val go: (AppViewModel) -> Unit)

    private fun toStep(vm: AppViewModel, clicks: Int, days: List<Int> = emptyList()) {
        vm.plan.chooseGoal(PlanGoal.FASTER_2K)
        repeat(minOf(clicks, 3)) { vm.plan.next() }
        days.forEach(vm.plan::toggleDay)
        repeat(clicks - minOf(clicks, 3)) { vm.plan.next() }
    }

    private fun planScenarios(): List<Scenario> {
        val fixed = progress.start(request(), ftpW = 200)
        val restDays = progress.start(request(days = listOf(2, 4, 6)), ftpW = 200)
        val dashboard = { vm: AppViewModel -> vm.open(NavItem.DASHBOARD) }
        val wizard = { clicks: Int -> { vm: AppViewModel -> vm.plan.startWizard(); vm.openWizard(); if (clicks > 0) toStep(vm, clicks, if (clicks >= 3) listOf(1, 4, 6) else emptyList()) } }
        return listOf(
            Scenario("plan-dashboard", fixed, go = dashboard),
            Scenario("plan-dashboard-rest-day", restDays, go = dashboard),
            Scenario("plan-dashboard-test-planned", fixed, plannedTest = true, go = { vm -> vm.open(NavItem.DASHBOARD); runBlocking { withTimeout(10_000) { vm.fitness.state.first { it.testPlanned } } } }),
            Scenario("plan-tab", fixed, go = { vm -> vm.open(NavItem.SCHEMA) }),
            Scenario("plan-tab-empty", go = { vm -> vm.open(NavItem.SCHEMA) }),
            Scenario("plan-wizard-goal", go = wizard(0)),
            Scenario("plan-wizard-days", go = wizard(3)),
            Scenario("plan-wizard-summary", go = wizard(6)),
            Scenario("fitness-tab", fixed, plannedTest = true, go = { vm -> vm.open(NavItem.HISTORY); vm.fitness.selectHistoryTab(1); runBlocking { withTimeout(10_000) { vm.fitness.state.first { it.loaded } } } }),
        ) + longRaceScenarios()
    }

    private fun longRaceScenarios(): List<Scenario> {
        val steps = listOf(
            "distance" to WizardStep.LENGTH, "turns" to WizardStep.TURNS, "days" to WizardStep.DAYS, "long-day" to WizardStep.LONG_DAY,
            "time" to WizardStep.TIME, "preview" to WizardStep.PREVIEW,
        ).map { (name, step) -> Scenario("long-wizard-$name", go = { vm -> LongRaceFixtures.wizard(vm, step) }) }
        return steps + listOf(
            Scenario("long-dashboard", LongRaceFixtures.running, go = { vm -> vm.open(NavItem.DASHBOARD) }),
            Scenario("long-tab", LongRaceFixtures.running, go = { vm -> vm.open(NavItem.SCHEMA) }),
            Scenario("race-day-dashboard", LongRaceFixtures.raceDay, go = { vm -> vm.open(NavItem.DASHBOARD) }),
            Scenario("race-day-tab", LongRaceFixtures.raceDay, go = { vm -> vm.open(NavItem.SCHEMA) }),
        )
    }

    private fun rowedPlanWeeks(host: TestHost, plan: RunningPlan) = runBlocking {
        for (week in plan.plan.weeks) for (w in week.workouts) {
            val day = week.monday + (w.weekday ?: 1) - 1
            if (day >= monday) continue
            host.data.sessions.save(
                SessionRecord(
                    w.workoutId, nl.ergobuddy.core.workout.library.WorkoutLibrary.byId(w.workoutId)!!.name, day * 86_400_000L + 9 * 3_600_000L, 2400, 8500, 180, 150, 125, 24, 80, 200, false, true, null,
                    emptyList(), emptyList(), nl.ergobuddy.core.session.RecordingSource(false, null, null, null),
                ),
            )
        }
    }

    private fun run(landscape: Boolean, fontScale: Float, snapshots: Boolean = false, display: nl.ergobuddy.core.present.PowerDisplay = nl.ergobuddy.core.present.PowerDisplay.WATT) {
        val found = collect(landscape, fontScale, display)
        assertTrue(found.isEmpty(), "Texts that are cut off or broken up:\n" + found.distinct().joinToString("\n"))
    }

    /**
     * Split at the largest font: the screens had problems at 1.3 before there was a split (they are only tested up to 1.15), so only what split adds to the
     * problems of the watts at the same size fails.
     */
    private fun runSplitAgainstWatts(landscape: Boolean, fontScale: Float) {
        val inWatts = collect(landscape, fontScale, nl.ergobuddy.core.present.PowerDisplay.WATT).toSet()
        val inSplit = collect(landscape, fontScale, nl.ergobuddy.core.present.PowerDisplay.SPLIT)
        val added = inSplit.filter { it !in inWatts }.distinct()
        assertTrue(added.isEmpty(), "Texts that the split cuts off or breaks up (the watts do not):\n" + added.joinToString("\n"))
    }

    private fun collect(landscape: Boolean, fontScale: Float, display: nl.ergobuddy.core.present.PowerDisplay): List<String> {
        val found = ArrayList<String>()
        val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
        val all = (screens() + ("result" to { vm: AppViewModel -> vm.openSession(vm.sessions.value.first().id) }) +
            ("result-delete" to { vm: AppViewModel -> vm.openSession(vm.sessions.value.first().id) })).map { Scenario(it.first, go = it.second) } + planScenarios() + accountScenarios()
        for (sc in all) {
            val name = sc.name
            val host = TestHost()
            if (sc.account) {
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                trackScope(scope)
                val api = HttpSyncApi("http://127.0.0.1:9").also { a -> trackCloseable(AutoCloseable { a.close() }) }
                host.account = AccountController(host.data, api, DeviceInfo("test", "android", "1"), host::nowMs, scope)
            }
            runBlocking {
                host.data.profile.save(profile)
                records.reversed().forEach { host.data.sessions.save(it) }
                if (sc.plan != null) host.data.plans.save(sc.plan.toStored(1))
                if (sc.plannedTest) host.data.testAdvice.save(TestAdviceEntity(comparisonSinceMs = null, quietUntilMs = null, testPlanned = true))
            }
            if (sc.plan != null) rowedPlanWeeks(host, sc.plan)
            val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
            runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
            vm.setPowerDisplay(display)
            chosen(vm)
            val expected = runBlocking { host.data.sessions.all().size }
            runBlocking { withTimeout(10_000) { vm.sessions.first { it.size >= expected } } }
            if (sc.plan != null) runBlocking { withTimeout(10_000) { vm.plan.content.first { it is PlanContent.Active } } }
            sc.go(vm)
            val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
                ErgoTheme(1f) { CompositionLocalProvider(LocalLanguage provides language, LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { AppContent(vm, host) } }
            }
            try {
                var nanos = 0L
                nanos = scene.settle(nanos, steps = 6)
                if (name == "result-delete") {
                    // the confirmation dialog of "Training verwijderen"
                    val button = Probe(scene).nodes().first { Probe(scene).text(it) == t("Training verwijderen", "Delete session") }
                    val c = button.boundsInRoot.center
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, androidx.compose.ui.geometry.Offset(c.x, c.y))
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, androidx.compose.ui.geometry.Offset(c.x, c.y))
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, androidx.compose.ui.geometry.Offset(c.x, c.y))
                    nanos = scene.settle(nanos, steps = 4)
                }
                scene.render(nanos).close()
                val label = "$name ${if (landscape) "landscape" else "portrait"} font $fontScale"
                found += problems(label, Probe(scene))
                if (fontScale == 1f) ReferencePhone.shot(screenshots, "layout-${if (display == nl.ergobuddy.core.present.PowerDisplay.SPLIT) "split-" else ""}$name", landscape, fontScale) { AppContent(vm, host) }
            } finally { scene.close() }
        }
        return found
    }

    /** The states of the account and import pages need no server: each is shown inside the shell as the app shows it. */
    private fun accountPages(landscape: Boolean, fontScale: Float) {
        val found = ArrayList<String>()
        val actions = AccountActions({}, {}, {}, {})
        val importActions = ImportActions({}, {}, {}, {})
        // a long name on the server, something waiting and the question about older workouts: everything the linked page can show
        val linked = AccountStatus(AccountStatus.State.LINKED, "Sanne van der Westhuizen-de Vries", true, now - day, "upgrade_required", pending = 12, undecidedSessions = 143)
        val report = ImportReport.Imported(
            2, ImportKind.entries.associateWith { 128 }, mapOf(ImportKind.PROFILE to 1),
            ImportKind.entries.flatMap { k -> listOf(Skipped(k, "x", SkipReason.ALREADY_PRESENT), Skipped(k, "y", SkipReason.LOCAL_KEPT)) },
        )
        fun account(state: AccountUiState): Pair<SettingsPage, @Composable () -> Unit> = SettingsPage.ACCOUNT to { AccountPage(state, actions, landscape, { 60 }, {}) }
        fun import(state: ImportUiState): Pair<SettingsPage, @Composable () -> Unit> = SettingsPage.PRIVACY to { ImportPage(state, importActions, landscape, {}) }
        val pages = listOf(
            "account-not-linked" to account(AccountUiState()),
            "account-linking" to account(AccountUiState(linking = true)),
            "account-code-rejected" to account(AccountUiState(linkProblem = LinkResult.CodeRejected)),
            "account-too-many" to account(AccountUiState(linkProblem = LinkResult.TooManyAttempts(600))),
            "account-update-needed" to account(AccountUiState(linkProblem = LinkResult.UpgradeRequired)),
            "account-linked" to account(AccountUiState(linked, syncProblem = SyncResult.UpgradeRequired)),
            "account-syncing" to account(AccountUiState(linked, syncing = true)),
            "account-unlink" to account(AccountUiState(AccountStatus(AccountStatus.State.LINKED, "Sanne", false, now, null))),
            "account-revoked" to account(AccountUiState(AccountStatus(AccountStatus.State.REVOKED, "Sanne", false, now, null))),
            "import-start" to import(ImportUiState.Start),
            // the file name as the app exports it (a renamed, longer one may wrap, which is fine)
            "import-preview" to import(ImportUiState.Preview("ergo-buddy-2026-12-22.json", report, false, true)),
            "import-done" to import(ImportUiState.Done(report)),
            "import-failed" to import(ImportUiState.Failed(ImportError.INVALID, "sessions[12].startedAt")),
        )
        // the screens that say something else once linked
        fun privacy(wipe: Boolean): Pair<SettingsPage, @Composable () -> Unit> =
            SettingsPage.PRIVACY to { nl.ergobuddy.ui.settings.PrivacyPage(landscape, wipe, true, {}, {}, {}, {}, {}, {}) }
        val linkedPages = listOf(
            "linked-privacy" to privacy(wipe = false),
            "linked-wipe-dialog" to privacy(wipe = true),
            "linked-profile" to (SettingsPage.PROFILE to @Composable { nl.ergobuddy.ui.settings.ProfilePage(profile, 2026, landscape, {}, {}, {}) }),
        )
        val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
        for ((name, page) in pages + linkedPages) {
            val (chip, content) = page
            val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
                ErgoTheme(1f) {
                    CompositionLocalProvider(LocalLanguage provides language, LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets(), LocalAccountAvailable provides true, nl.ergobuddy.ui.app.LocalAccountLinked provides name.startsWith("linked-")) {
                        NavShell(NavItem.SETTINGS, {}) { l ->
                            if (l) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { SettingsChips(chip, {}); content() }
                            else Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
                        }
                    }
                }
            }
            try {
                var nanos = scene.settle(0L, steps = 6)
                if (name == "account-unlink") {
                    // the confirmation dialog of "Ontkoppelen"
                    val c = Probe(scene).nodes().first { Probe(scene).text(it) == t("Ontkoppelen", "Unlink") }.boundsInRoot.center
                    val at = androidx.compose.ui.geometry.Offset(c.x, c.y)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at)
                    nanos = scene.settle(nanos, steps = 4)
                    assertTrue(Probe(scene).nodes().count { Probe(scene).text(it) == t("Ontkoppelen", "Unlink") } > 1, "the unlink dialog is not shown")
                }
                scene.render(nanos).close()
                found += problems("$name ${if (landscape) "landscape" else "portrait"} font $fontScale", Probe(scene))
            } finally { scene.close() }
        }
        assertTrue(found.isEmpty(), "Texts that are cut off or broken up:\n" + found.distinct().joinToString("\n"))
    }

    @Test fun accountPagesPortrait() = accountPages(landscape = false, fontScale = 1f)
    @Test fun accountPagesLandscape() = accountPages(landscape = true, fontScale = 1f)
    @Test fun accountPagesPortraitLargerFont() = accountPages(landscape = false, fontScale = 1.15f)
    @Test fun accountPagesLandscapeLargerFont() = accountPages(landscape = true, fontScale = 1.15f)

    /** The introduction has its own screens, before there is a profile. */
    private fun onboarding(landscape: Boolean, fontScale: Float) {
        val found = ArrayList<String>()
        val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
        // above the navigation bar: what is lower is behind it
        val usable = h - if (landscape) 0 else 153
        for (step in OnboardingStep.entries) {
            val state = OnboardingState(step, ProfileDraft(name = "Thomas", birthYear = "1990", weightKg = "81", maxHr = "190", restHr = "58", ftp = "230"))
            val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
                ErgoTheme(1f) {
                    CompositionLocalProvider(LocalLanguage provides language, LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets(), LocalAccountAvailable provides true) {
                        OnboardingScreen(state, 2026, OnboardingActions())
                    }
                }
            }
            try {
                val nanos = scene.settle(0L, steps = 6)
                scene.render(nanos).close()
                if (fontScale == 1f) ReferencePhone.shot(screenshots, "layout-onboarding-${step.name.lowercase()}", landscape) {
                    CompositionLocalProvider(LocalAccountAvailable provides true, LocalLanguage provides language) { OnboardingScreen(state, 2026, OnboardingActions()) }
                }
                val label = "onboarding $step ${if (landscape) "landscape" else "portrait"} font $fontScale"
                found += problems(label, Probe(scene))
                // at the normal font size the first screen needs no scrolling
                if (step == OnboardingStep.WELCOME && fontScale == 1f) {
                    for (text in listOf(t("Aan de slag", "Get started"), t("Ik heb een export", "I have an export"))) {
                        val node = Probe(scene).nodes().firstOrNull { Probe(scene).text(it) == text }
                        if (node == null || node.boundsInRoot.height < 30f || node.boundsInRoot.bottom > usable) found += "$label: \"$text\" is not fully on the screen (${node?.boundsInRoot})"
                    }
                }
                val button = when (step) { OnboardingStep.ABOUT, OnboardingStep.HEART, OnboardingStep.DEVICES -> t("Volgende", "Next"); OnboardingStep.POWER -> t("Klaar", "Done"); else -> null }
                if (button != null) {
                    val node = Probe(scene).nodes().firstOrNull { Probe(scene).text(it) == button }
                    if (node == null || node.boundsInRoot.width < 30f || node.boundsInRoot.right > w || node.boundsInRoot.bottom > usable) found += "$label: \"$button\" is not fully on the screen (${node?.boundsInRoot})"
                }
            } finally { scene.close() }
        }
        assertTrue(found.isEmpty(), "Texts that are cut off or broken up:\n" + found.distinct().joinToString("\n"))
    }

    @Test fun onboardingPortrait() = onboarding(landscape = false, fontScale = 1f)
    @Test fun onboardingLandscape() = onboarding(landscape = true, fontScale = 1f)
    @Test fun onboardingPortraitLargerFont() = onboarding(landscape = false, fontScale = 1.15f)
    @Test fun onboardingLandscapeLargerFont() = onboarding(landscape = true, fontScale = 1.15f)
    @Test fun onboardingPortraitLargestFont() = onboarding(landscape = false, fontScale = 1.3f)
    @Test fun onboardingLandscapeLargestFont() = onboarding(landscape = true, fontScale = 1.3f)

    @Test fun allScreensPortrait() = run(landscape = false, fontScale = 1f)
    @Test fun allScreensLandscape() = run(landscape = true, fontScale = 1f)
    @Test fun allScreensPortraitLargerFont() = run(landscape = false, fontScale = 1.15f)
    @Test fun allScreensLandscapeLargerFont() = run(landscape = true, fontScale = 1.15f)

    // power targets read as split: every screen again, in both directions, at font 1.0 and 1.3 (and the watts at 1.3, which the larger-font runs above skip)
    @Test fun allScreensSplitPortrait() = run(landscape = false, fontScale = 1f, display = nl.ergobuddy.core.present.PowerDisplay.SPLIT)
    @Test fun allScreensSplitLandscape() = run(landscape = true, fontScale = 1f, display = nl.ergobuddy.core.present.PowerDisplay.SPLIT)
    @Test fun allScreensSplitPortraitLargestFont() = runSplitAgainstWatts(landscape = false, fontScale = 1.3f)
    @Test fun allScreensSplitLandscapeLargestFont() = runSplitAgainstWatts(landscape = true, fontScale = 1.3f)

    @Test
    fun theSelectedMenuLabelNeverTouchesTheEdgeOfItsPill() {
        val menuProblems = ArrayList<String>()
        val host = TestHost()
        runBlocking { host.data.profile.save(profile) }
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices))
        runBlocking { while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20) }
        chosen(vm)
        for (scale in listOf(1f, 1.1f, 1.15f)) for (item in NavItem.entries) {
            vm.open(item)
            val scene = ImageComposeScene(ReferencePhone.SHORT, ReferencePhone.LONG, Density(ReferencePhone.DENSITY, scale)) {
                ErgoTheme(1f) { CompositionLocalProvider(LocalAppInsets provides ReferencePhone.insets(false).toAppInsets()) { AppContent(vm, host) } }
            }
            try {
                var nanos = 0L
                nanos = scene.settle(nanos, steps = 4)
                val p = Probe(scene)
                // the icons are evenly spread; the pill of the chosen item holds its label with room to spare, stays on the screen, and no label touches its neighbour
                if (p.nodes().none { p.text(it) == "Dashboard" && it.positionInRoot.y > ReferencePhone.LONG / 2 }) continue   // the schema wizard has no bar
                val names = listOf("Dashboard", "Workouts", t("Schema", "Plan"), t("Historie", "History"), t("Instellingen", "Settings"))
                val labels = names.map { n -> p.nodes().firstOrNull { p.text(it) == n && it.positionInRoot.y > ReferencePhone.LONG / 2 } ?: error("label $n not in the bottom bar") }
                labels.forEachIndexed { i, label ->
                    // the dark pill is the label with 8 dp on each side (and the icon above it)
                    val pad = 8 * ReferencePhone.DENSITY
                    if (label.boundsInRoot.left - pad < -0.5f || label.boundsInRoot.right + pad > ReferencePhone.SHORT + 0.5f) menuProblems += "pill of \"${names[i]}\" leaves the screen at font scale $scale"
                }
                for (i in 0 until labels.size - 1) {
                    val gap = (labels[i + 1].boundsInRoot.left - labels[i].boundsInRoot.right) / ReferencePhone.DENSITY
                    if (gap < 4f) menuProblems += "\"${names[i]}\" and \"${names[i + 1]}\" are only $gap dp apart at font scale $scale"
                }
                // evenly spread: the distance between the icons (centres of the labels) differs by less than 15 percent
                val centres = labels.map { it.boundsInRoot.center.x }
                val gaps = centres.zipWithNext { a, c -> c - a }
                if (gaps.max() > gaps.min() * 1.15f) menuProblems += "menu items are unevenly spread at font scale $scale: $gaps"
            } finally { scene.close() }
        }
        assertTrue(menuProblems.isEmpty(), menuProblems.distinct().joinToString("\n"))
    }

    private fun stopDialog(landscape: Boolean, fontScale: Float, inRamp: Boolean) {
        val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
        val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, fontScale)) {
            ErgoTheme(1f) { CompositionLocalProvider(LocalLanguage provides language, LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) { nl.ergobuddy.ui.workout.StopDialog(inRamp, {}, {}, {}, {}) } }
        }
        try {
            var nanos = 0L
            nanos = scene.settle(nanos, steps = 6)
            scene.render(nanos).close()
            val found = problems("stop dialog ramp=$inRamp landscape=$landscape font $fontScale", Probe(scene))
            assertTrue(Probe(scene).nodes().any { Probe(scene).text(it) == t("Weggooien", "Discard") }, "dialog not shown")
            assertTrue(found.isEmpty(), found.joinToString("\n"))
        } finally { scene.close() }
    }

    @Test fun theStartQuestionFitsEveryOrientationAndFontSize() {
        for (landscape in listOf(false, true)) for (scale in listOf(1f, 1.15f)) {
            val (w, h) = if (landscape) ReferencePhone.LONG to ReferencePhone.SHORT else ReferencePhone.SHORT to ReferencePhone.LONG
            val scene = ImageComposeScene(w, h, Density(ReferencePhone.DENSITY, scale)) {
                ErgoTheme(1f) {
                    CompositionLocalProvider(LocalLanguage provides language, LocalAppInsets provides ReferencePhone.insets(landscape).toAppInsets()) {
                        nl.ergobuddy.ui.plan.StartQuestion(long = true, replaces = true, onCancel = {}, onStart = {})
                    }
                }
            }
            try {
                scene.render(scene.settle(steps = 4)).close()
                val found = problems("start question landscape=$landscape font $scale", Probe(scene))
                assertTrue(Probe(scene).nodes().any { Probe(scene).text(it) == t("Lees dit eerst", "Read this first") }, "dialog not shown")
                assertTrue(found.isEmpty(), found.joinToString("\n"))
            } finally { scene.close() }
        }
    }

    @Test fun stopDialogFitsEveryOrientationAndFontSize() {
        for (landscape in listOf(false, true)) for (scale in listOf(1f, 1.15f)) for (ramp in listOf(false, true)) stopDialog(landscape, scale, ramp)
    }
}
