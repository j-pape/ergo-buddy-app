package nl.ergobuddy

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.group.TextStore
import nl.ergobuddy.usage.UsageApi
import nl.ergobuddy.usage.UsageConsent
import nl.ergobuddy.usage.UsageCount
import nl.ergobuddy.usage.UsageEvent
import nl.ergobuddy.usage.UsageTracker
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * When the app counts as opened, through the lifecycle of the real activity: a cold start, and coming back after half an hour away. A rotation, the screen lock
 * calls of a workout and a short visit elsewhere are not openings, and a workout that runs while the app is away keeps it the same opening.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class OpeningsLifecycleTest {
    private class MemoryStore : TextStore {
        var text: String? = null
        override suspend fun load(): String? = text
        override suspend fun save(text: String?) { this.text = text }
    }

    private val reports = ArrayList<List<UsageCount>>()
    private var now = 0L
    private val minute = 60_000L
    private lateinit var tracker: UsageTracker

    private fun openings() = reports.flatten().count { it.event == UsageEvent.APP_OPENED }

    @Before fun aTrackerThatCountsAndSaidYes() {
        reports.clear()
        now = 1_000L
        val graph = AppGraph.get(ApplicationProvider.getApplicationContext<Context>())
        tracker = UsageTracker(MemoryStore(), UsageApi { reports += it }, CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), enabled = true, platform = "android") { now }
        graph.usage = tracker
        tracker.setConsent(UsageConsent.YES)
    }

    private fun start() = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()

    private fun settled() = runBlocking { tracker.flush(); kotlinx.coroutines.yield() }

    @Test fun aColdStartIsOneOpening() {
        start()
        settled()
        assertEquals(1, openings())
    }

    @Test fun backAfterHalfAnHourIsAnOpeningAndAfterFiveMinutesIsNot() {
        val c = start()
        settled()
        c.pause().stop()
        now += 5 * minute
        c.restart().start().resume()
        settled()
        assertEquals("back after five minutes", 1, openings())
        c.pause().stop()
        now += 31 * minute
        c.restart().start().resume()
        settled()
        assertEquals("back after 31 minutes", 2, openings())
    }

    @Test fun theScreenLockCallsOfAWorkoutWhileVisibleMakeNoShortAbsenceAnOpening() {
        val c = start()
        settled()
        val activity = c.get()
        // a workout starts and ends in front of the user: the calls that lock and release the orientation
        activity.lockLandscape(true)
        activity.lockLandscape(false)
        activity.releaseLandscapeWhenUpright()
        now += 20 * minute
        c.pause().stop()
        now += 20 * minute
        c.restart().start().resume()
        settled()
        assertEquals("away for 20 minutes only", 1, openings())
    }

    @Test fun aRotationIsNoOpening() {
        val c = start()
        settled()
        c.configurationChange(Configuration().apply { setToDefaults(); orientation = Configuration.ORIENTATION_LANDSCAPE })
        settled()
        assertEquals(1, openings())
        // also a rotation while the phone has been lying around for an hour in front of the user
        now += 60 * minute
        c.configurationChange(Configuration().apply { setToDefaults(); orientation = Configuration.ORIENTATION_PORTRAIT })
        settled()
        assertEquals(1, openings())
    }

    @Test fun aWorkoutThatRunsWhileTheAppIsAwayKeepsItTheSameOpening() {
        val c = start()
        settled()
        c.get().onWorkoutActive(true)
        c.pause().stop()
        now += 40 * minute
        c.restart().start().resume()
        settled()
        assertEquals(1, openings())
        // and once it is over the time away starts counting from there
        c.get().onWorkoutActive(false)
        c.pause().stop()
        now += 10 * minute
        c.restart().start().resume()
        settled()
        assertEquals(1, openings())
    }
}
