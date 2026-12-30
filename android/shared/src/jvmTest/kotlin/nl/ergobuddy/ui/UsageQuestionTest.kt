package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.ergobuddy.core.profile.Sex
import nl.ergobuddy.group.TextStore
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.app.AppEnv
import nl.ergobuddy.ui.app.AppViewModel
import nl.ergobuddy.ui.app.OnboardingState
import nl.ergobuddy.ui.app.OnboardingStep
import nl.ergobuddy.ui.app.ProfileLoad
import nl.ergobuddy.ui.onboarding.OnboardingActions
import nl.ergobuddy.ui.onboarding.OnboardingScreen
import nl.ergobuddy.ui.onboarding.ProfileDraft
import nl.ergobuddy.ui.settings.PrivacyPage
import nl.ergobuddy.usage.UsageConsent
import nl.ergobuddy.usage.UsageEvent
import nl.ergobuddy.usage.UsageTracker
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The question about counting: one page in the first start of a new installation, just before the last one; nothing is on until the first start is finished. */
@OptIn(ExperimentalComposeUiApi::class)
class UsageQuestionTest : ViewModelTestBase() {
    override val watchdogMs: Long = 600_000L
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "meetellen").apply { mkdirs() }

    private class MemoryStore : TextStore {
        var text: String? = null
        override suspend fun load(): String? = text
        override suspend fun save(text: String?) { this.text = text }
    }

    private val draft = ProfileDraft(name = "Sanne", birthYear = "1986", sex = Sex.VROUW, weightKg = "78", maxHr = "185", restHr = "52")

    private fun tracker(store: MemoryStore): UsageTracker {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        trackScope(scope)
        return UsageTracker(store, { }, scope)
    }

    private fun appViewModel(host: TestHost, usage: UsageTracker?): AppViewModel {
        val vm = track(AppViewModel(host.data, AppEnv(host), host.devices, usage = usage))
        while (vm.profile.value == ProfileLoad.Loading) Thread.sleep(20)
        vm.onboardingDraft { draft }
        return vm
    }

    private fun AppViewModel.until(step: OnboardingStep) {
        var guard = 0
        while (onboarding.value.step != step && guard++ < 10) onboardingNext()
        assertEquals(step, onboarding.value.step)
    }

    private fun AppViewModel.finish() {
        var done = false
        finishOnboarding { done = true }
        val end = System.currentTimeMillis() + 10_000
        while (!done) { check(System.currentTimeMillis() < end) { "first start not finished" }; Thread.sleep(20) }
    }

    @Test fun theQuestionComesJustBeforeTheLastPageAndGoingBackChangesTheAnswer() {
        val store = MemoryStore()
        val usage = tracker(store)
        val vm = appViewModel(TestHost(), usage)
        vm.until(OnboardingStep.DEVICES)
        vm.onboardingNext()
        assertEquals(OnboardingStep.COUNTING, vm.onboarding.value.step)
        assertEquals(UsageConsent.NOT_ASKED, vm.onboarding.value.usage, "nothing is preselected")
        vm.onboardingUsage(UsageConsent.YES)
        assertEquals(OnboardingStep.DONE, vm.onboarding.value.step)
        vm.onboardingBack()
        assertEquals(OnboardingStep.COUNTING, vm.onboarding.value.step)
        assertEquals(UsageConsent.YES, vm.onboarding.value.usage, "the answer shows when someone comes back")
        vm.onboardingUsage(UsageConsent.NO)
        assertEquals(UsageConsent.NO, vm.onboarding.value.usage)
        vm.onboardingBack()
        vm.onboardingBack()
        assertEquals(OnboardingStep.DEVICES, vm.onboarding.value.step)
    }

    @Test fun nothingIsOnUntilTheFirstStartIsFinished() {
        val store = MemoryStore()
        val usage = tracker(store)
        val vm = appViewModel(TestHost(), usage)
        vm.until(OnboardingStep.COUNTING)
        vm.onboardingUsage(UsageConsent.YES)
        // someone who leaves halfway (the page is answered, the last one is not finished): nothing is switched on
        Thread.sleep(200)
        assertEquals(UsageConsent.NOT_ASKED, usage.consent.value)
        assertNull(store.text)
        vm.finish()
        assertEquals(UsageConsent.YES, usage.consent.value)
        val end = System.currentTimeMillis() + 5_000
        while (store.text == null && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("yes" in store.text.orEmpty())
    }

    @Test fun noGoesOnJustAsEasily() {
        val store = MemoryStore()
        val usage = tracker(store)
        val vm = appViewModel(TestHost(), usage)
        vm.until(OnboardingStep.COUNTING)
        vm.onboardingUsage(UsageConsent.NO)
        vm.finish()
        assertEquals(UsageConsent.NO, usage.consent.value)
        usage.record(UsageEvent.WORKOUT_STARTED, "own")
        Thread.sleep(200)
        assertNull(store.text?.takeIf { "own" in it })
    }

    @Test fun aBuildThatCannotSendHasNoQuestion() {
        val vm = appViewModel(TestHost(), null)
        vm.until(OnboardingStep.DEVICES)
        vm.onboardingNext()
        assertEquals(OnboardingStep.DONE, vm.onboarding.value.step)
        vm.onboardingBack()
        assertEquals(OnboardingStep.DEVICES, vm.onboarding.value.step)
    }

    @Test fun anUpdateOfAnInstalledAppIsNotAsked() {
        // someone whose first start is long done never sees the introduction again: the consent stays at not asked, which counts as no
        val store = MemoryStore()
        val usage = tracker(store)
        Thread.sleep(200)
        assertEquals(UsageConsent.NOT_ASKED, usage.consent.value)
        usage.record(UsageEvent.GAME_STARTED, "bingo")
        Thread.sleep(200)
        assertNull(store.text)
    }

    // ---- pictures and taps

    private class Phone(val name: String, val wDp: Int, val hDp: Int)

    private val phones = listOf(Phone("referentie", 369, 822), Phone("klein", 320, 568))

    private fun scene(p: Phone, landscape: Boolean, fontScale: Float, content: @androidx.compose.runtime.Composable () -> Unit) =
        UiHarness(((if (landscape) p.hDp else p.wDp) * 3f).toInt(), ((if (landscape) p.wDp else p.hDp) * 3f).toInt(), fontScale, 3f, content)

    private fun UiHarness.png(name: String) {
        val bytes = scene.render(scene.settle()).use { img -> img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes } }
        File(dir, "$name.png").writeBytes(bytes)
        assertTrue(bytes.size > 5_000, name)
    }

    @Test fun theQuestionPageHasTwoEqualButtonsAndReadsWellEverywhere() {
        for (p in phones) for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 1.3f)) {
            val tag = (if (landscape) "liggend" else "staand") + if (fontScale > 1f) "-130procent" else ""
            val answers = ArrayList<UsageConsent>()
            val h = scene(p, landscape, fontScale) { OnboardingScreen(OnboardingState(OnboardingStep.COUNTING, draft), 2026, OnboardingActions(onUsage = { answers += it })) }
            try {
                h.frames()
                h.png("vraag-${p.name}-$tag")
                val yes = assertNotNull(h.findText("Ja, prima"), "$tag yes")
                val no = assertNotNull(h.findText("Nee, liever niet"), "$tag no")
                // the buttons around the texts
                val yesButton = assertNotNull(yes.parent)
                val noButton = assertNotNull(no.parent)
                assertEquals(yesButton.size, noButton.size, "$tag: equal buttons")
                assertNotNull(h.findText("Mogen we meetellen?"))
                assertNull(h.findText("Nieuw: we tellen ook hoe vaak de app wordt geopend en of je alleen of in een groep roeit. Daarom vragen we het nog een keer."), "$tag: the line about what is new is for the renewed question only")
                val screenW = ((if (landscape) p.hDp else p.wDp) * 3f).toInt()
                for (n in listOf(yes, no)) assertTrue(n.boundsInRoot.left >= 0f && n.boundsInRoot.right <= screenW, "$tag: inside the width")
                if (landscape) assertTrue(no.boundsInRoot.left < yes.boundsInRoot.left, "$tag: no on the left") else assertTrue(no.boundsInRoot.top < yes.boundsInRoot.top, "$tag: no on top")
                val readingOrder = h.nodes().flatMap { h.texts(it) }
                assertTrue(readingOrder.indexOf("Nee, liever niet") < readingOrder.indexOf("Ja, prima"), "$tag: reading order $readingOrder")
                h.click(no)
                assertEquals(listOf(UsageConsent.NO), answers)
            } finally { h.close() }
        }
    }

    @Test fun theSwitchInPrivacyAndDataShowsTheAnswerAndChangesIt() {
        for (landscape in listOf(false, true)) for (fontScale in listOf(1f, 1.3f)) for (on in listOf(true, false)) {
            val tag = (if (landscape) "liggend" else "staand") + (if (fontScale > 1f) "-130procent" else "") + if (on) "-aan" else "-uit"
            val changes = ArrayList<Boolean>()
            val h = scene(phones[0], landscape, fontScale) {
                androidx.compose.runtime.CompositionLocalProvider(nl.ergobuddy.ui.app.LocalAccountAvailable provides true) {
                    PrivacyPage(landscape, false, false, {}, {}, {}, {}, {}, {}, counting = on, onCounting = { changes += it })
                }
            }
            try {
                h.frames()
                h.png("instelling-$tag")
                val title = assertNotNull(h.findText("Meetellen"), tag)
                assertTrue(title.boundsInRoot.left >= 0f, tag)
                val toggle = h.nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
                assertNotNull(toggle, "$tag: a switch")
                h.click(toggle)
                assertEquals(listOf(!on), changes)
            } finally { h.close() }
        }
    }

    @Test fun whereTheCountsCanBeSentThePageNeverClaimsThatNothingLeavesTheDevice() {
        for (counting in listOf(true, false)) for (account in listOf(true, false)) for (linked in listOf(true, false)) for (landscape in listOf(false, true)) {
            val tag = "counting=$counting account=$account linked=$linked landscape=$landscape"
            val h = scene(phones[0], landscape, 1.3f) {
                androidx.compose.runtime.CompositionLocalProvider(
                    nl.ergobuddy.ui.app.LocalAccountAvailable provides account, nl.ergobuddy.ui.app.LocalAccountLinked provides (account && linked),
                ) {
                    PrivacyPage(landscape, false, false, {}, {}, {}, {}, {}, {}, counting = if (counting) true else null)
                }
            }
            try {
                h.frames(40)
                val all = h.nodes().flatMap { h.texts(it) }.joinToString(" ")
                if (counting) {
                    assertNotNull(h.findText("Meetellen"), tag)
                    assertTrue("geen analytics" !in all.lowercase() && "verlaten je toestel niet" !in all && "Geen account," !in all, "$tag: a claim that is not true with a switch: $all")
                    assertTrue("welke workouts en games worden gestart en afgemaakt" in all, "$tag: the footer says what is counted")
                } else if (!account) {
                    // a build without internet: the old claim is the true one
                    assertTrue("verlaten je toestel niet" in all, tag)
                    assertNull(h.findText("Meetellen"), tag)
                }
            } finally { h.close() }
        }
    }

    @Test fun withoutATrackerThePrivacyPageHasNoSwitch() {
        val h = scene(phones[0], false, 1f) { PrivacyPage(false, false, false, {}, {}, {}, {}, {}, {}) }
        try {
            h.frames()
            assertNull(h.findText("Meetellen"))
        } finally { h.close() }
    }
}
