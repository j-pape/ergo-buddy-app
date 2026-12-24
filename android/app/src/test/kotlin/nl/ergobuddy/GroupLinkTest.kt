package nl.ergobuddy

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone only offers this app for a join link when the build can join. The website's side is `assetlinks.test.ts`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class GroupLinkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun theJoinLinkIsOnlyClaimedByABuildWithGroups() {
        val name = ComponentName(context, GroupLinkActivity::class.java)
        val info = context.packageManager.getActivityInfo(name, PackageManager.MATCH_DISABLED_COMPONENTS)
        assertEquals(BuildConfig.GROUPS_ENABLED, info.enabled)
    }
}
