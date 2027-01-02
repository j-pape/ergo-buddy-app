package nl.ergobuddy.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.fail

/**
 * Base class of every test that creates view models, device managers or other things with coroutines of their own. It is the ONE place that cleans up:
 * after each test it cancels every tracked scope, lets the cancellations run to the end (a coroutine that is cancelled while suspended on a test
 * dispatcher only finishes when that dispatcher is driven), joins them (a timeout is a leak), resets `Dispatchers.Main`, and then makes sure no
 * coroutine failed in the meantime. A leak therefore fails the test that caused it, with its name, instead of a random later test
 * ("UncaughtExceptionsBeforeTest").
 *
 * Use [track] for every view model and [trackScope] for other scopes; use [useTestMain] inside `runTest` (virtual time) or leave the default, an
 * unconfined `Dispatchers.Main`, for tests that do not use `runTest`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class ViewModelTestBase {
    private val scopes = ArrayList<CoroutineScope>()
    private val closeables = ArrayList<AutoCloseable>()
    private var scheduler: TestCoroutineScheduler? = null

    /** A test that runs longer than this in real time is cut loose and fails with a thread dump (a busy loop in virtual time is not caught by runTest's own timeout). */
    protected open val watchdogMs: Long = 90_000L

    @Volatile private var watchdogReport: String? = null
    private var watchdog: Thread? = null

    @BeforeTest
    fun baseSetUp() {
        TestTracker.current = this::class.simpleName ?: "?"
        Dispatchers.setMain(UnconfinedTestDispatcher())
        watchdogReport = null
        watchdog = Thread {
            try { Thread.sleep(watchdogMs) } catch (_: InterruptedException) { return@Thread }
            watchdogReport = "the test ran longer than ${watchdogMs / 1000} s; thread dump:\n" + Thread.getAllStackTraces().entries.joinToString("\n\n") { (t, st) ->
                "\"${t.name}\" ${t.state}\n" + st.joinToString("\n") { "    at $it" }
            }
            // cancelling the tracked scopes ends the endless loops (a view model's ticker) that keep runTest busy, so the test can finish and report this
            synchronized(scopes) { scopes.toList() }.forEach { runCatching { it.cancel() } }
        }.apply { isDaemon = true; name = "test-watchdog"; start() }
    }

    /**
     * `runTest` for tests with view models: Main on virtual time, and at the end of the body the tracked scopes are cancelled BEFORE runTest drains the
     * scheduler (it would otherwise spin for ever on a view model's ticker that is only cancelled in the teardown, after runTest).
     */
    protected fun runVmTest(body: suspend TestScope.() -> Unit) = runTest {
        useTestMain()
        try {
            body()
        } finally {
            synchronized(scopes) { scopes.toList() }.forEach { it.cancel() }
        }
    }

    /** Registers a view model: its scope is cancelled and awaited after the test. Returns the view model. */
    protected fun <T : ViewModel> track(vm: T): T = vm.also { synchronized(scopes) { scopes += it.viewModelScope } }

    /** Registers another scope (a device manager, a coordinator, ...). */
    protected fun trackScope(scope: CoroutineScope) { synchronized(scopes) { scopes += scope } }

    /** Registers something to close after the test (after the scopes are cancelled). */
    protected fun trackCloseable(c: AutoCloseable) { closeables += c }

    /** `Dispatchers.Main` on the virtual time of this `runTest`. */
    protected fun TestScope.useTestMain() {
        scheduler = testScheduler
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    }

    @AfterTest
    fun baseTearDown() {
        watchdog?.interrupt()
        watchdog = null
        var failure: Throwable? = null
        watchdogReport?.let { failure = IllegalStateException(it) }
        try {
            scopes.forEach { it.cancel() }
            // let the cancellations finish: coroutines on the test dispatcher only complete when it is driven
            scheduler?.let { runCatching { it.advanceUntilIdle() } }
            // join first (a coroutine that is merely slow to finish, e.g. on Dispatchers.IO, is fine); only one that does not finish in time is a leak
            runBlocking { withTimeout(10_000) { scopes.forEach { s -> s.coroutineContext[Job]?.join() } } }
        } catch (t: Throwable) {
            failure = failure ?: t
        } finally {
            scopes.clear()
            // databases and other resources are closed only after every scope is cancelled and joined
            (closeables + TestResources.drain()).forEach { runCatching { it.close() } }
            closeables.clear()
            scheduler = null
            Dispatchers.resetMain()
            // a test that showed English leaves the next one in Dutch again
            nl.ergobuddy.language.AppLanguage.use(nl.ergobuddy.core.language.Language.DUTCH)
        }
        // a coroutine that failed on its own (nobody awaited it) is reported by the next runTest as "uncaught exceptions before the test": do that here,
        // so it is blamed on this test
        try {
            runTest { }
        } catch (t: Throwable) {
            failure?.addSuppressed(t) ?: run { failure = t }
        }
        failure?.let { fail("Test left coroutines behind: ${it.message}\n${it.stackTraceToString()}") }
    }
}

/** Things created inside helpers (like `TestHost`) that must be closed after the test, once all scopes are gone. */
object TestResources {
    private val list = ArrayList<AutoCloseable>()
    @Synchronized fun register(c: AutoCloseable) { list += c }
    @Synchronized fun drain(): List<AutoCloseable> = list.toList().also { list.clear() }
}
