package nl.ergobuddy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import nl.ergobuddy.account.HttpSyncApi
import nl.ergobuddy.core.profile.UserProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.Collections

/**
 * Before the app is linked it makes no request at all. This starts the app as built (the activity, its graph, the real HTTP client) and writes down
 * every connection anything tries to open: the JVM asks its proxy selector for each of them. The selector points them at a closed port, so nothing
 * leaves the machine either way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class UnlinkedAppTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val attempts: MutableList<String> = Collections.synchronizedList(ArrayList())
    private var previous: ProxySelector? = null

    @Before fun recordConnections() {
        previous = ProxySelector.getDefault()
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                attempts.add(uri.host.orEmpty())
                return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1)))
            }

            override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
        })
    }

    @After fun restore() {
        ProxySelector.setDefault(previous)
    }

    @Test fun startingAndUsingAnUnlinkedAppOpensNoConnection() = runBlocking {
        val graph = AppGraph.get(context)
        graph.data.profile.save(UserProfile(name = "Sanne", birthYear = 1986, weightKg = 78.0, heightCm = 180, onboardingDone = true))
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        graph.data.favorites.set("duur-45", true, 1)
        graph.account?.requestSync(forced = true)
        delay(1_000)
        // group workouts are not in a normal build; where they are, the started app has not used them either
        assertEquals(BuildConfig.GROUPS_ENABLED, graph.groups != null)
        assertEquals(emptyList<String>(), attempts.toList())
        activity.pause().stop().destroy()

        // the recording does see what the app's HTTP client opens; a name that never resolves
        if (BuildConfig.ACCOUNT_ENABLED) {
            val api = HttpSyncApi("https://probe.invalid")
            try {
                runCatching { api.changes("no-token", null, 1) }
            } finally {
                api.close()
            }
            assertTrue(attempts.toString(), "probe.invalid" in attempts)
        } else {
            assertNull(graph.account)
        }
    }
}
