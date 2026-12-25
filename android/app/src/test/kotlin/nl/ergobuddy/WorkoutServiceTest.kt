package nl.ergobuddy

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The one foreground service is for a connected rowing machine: from Android 14 it may only be started with the permission to use one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WorkoutServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun itStartsOnlyWithTheBluetoothPermissionAndStopsOnlyWhatWasStarted() {
        shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        WorkoutService.update(app, "Workout", "Blok")
        WorkoutService.stop(app)
        assertNull("nothing to start or stop", shadowOf(app).nextStartedService)

        // granted later, as when the machine is connected during the workout: the next update starts it
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        WorkoutService.update(app, "Workout", "Blok")
        assertNotNull(shadowOf(app).nextStartedService)
        WorkoutService.stop(app)
        assertEquals(WorkoutService::class.java.name, shadowOf(app).nextStartedService.component?.className)
    }

    @Test
    fun theOnlyServiceTypeIsConnectedDevice() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertEquals(listOf("connectedDevice"), Regex("foregroundServiceType=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList())
        assertEquals(false, "DATA_SYNC" in manifest)
    }
}
