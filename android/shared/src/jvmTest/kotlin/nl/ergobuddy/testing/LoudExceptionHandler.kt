package nl.ergobuddy.testing

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlin.coroutines.CoroutineContext

/** Registered through ServiceLoader (META-INF/services): prints every uncaught coroutine exception with its stack trace, whichever test is running. */
class LoudExceptionHandler : AbstractCoroutineContextElement(CoroutineExceptionHandler), CoroutineExceptionHandler {
    override fun handleException(context: CoroutineContext, exception: Throwable) {
        report("[UNCAUGHT-COROUTINE] test=${TestTracker.current} thread=${Thread.currentThread().name} context=$context", exception)
    }
}

/** Name of the running test, for [LoudExceptionHandler]. Set by [ViewModelTestBase]. */
object TestTracker {
    @Volatile var current: String = "?"

    init {
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            report("[UNCAUGHT-THREAD] test=$current thread=${t.name}", e)
        }
    }
}

/** One single write to stderr (the build prints everything from "[UNCAUGHT" to "[END-UNCAUGHT]" to its console, see build.gradle.kts), with suppressed exceptions and causes. */
private fun report(header: String, exception: Throwable) {
    val text = java.io.StringWriter()
    java.io.PrintWriter(text).use { out ->
        out.println(header)
        exception.printStackTrace(out)
        out.println("[END-UNCAUGHT]")
    }
    System.err.print(text)
    System.err.flush()
}
