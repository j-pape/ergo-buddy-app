package nl.ergobuddy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The build switch: the account is in every build, `-PaccountEnabled=false` leaves it out. Without it nothing that could synchronise exists, so nothing can trigger it: the activity has no
 * account, which is also what hides the Account page (`AccountSwitchUiTest`). The permission is checked in `NetworkAccessTest`. Run these tests
 * both ways.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class AccountSwitchTest {
    @Test
    fun theAccountExistsOnlyWhenTheBuildHasIt() {
        val graph = AppGraph.get(ApplicationProvider.getApplicationContext<Context>())
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        if (BuildConfig.ACCOUNT_ENABLED) {
            assertNotNull(graph.account)
            assertNotNull(activity.account)
        } else {
            assertNull(graph.account)
            assertNull(activity.account)
        }
    }
}
