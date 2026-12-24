package nl.ergobuddy

import kotlin.test.Test
import kotlin.test.assertEquals

class UprightReleaseTest {
    private var pending: (() -> Unit)? = null
    private var released = 0
    private val release = UprightRelease({ _, action -> pending = action; { pending = null } }, { released++ })

    private fun aSecondPasses() {
        val action = pending
        pending = null
        action?.invoke()
    }

    @Test
    fun onlyAPhoneHeldUprightForAMomentReleases() {
        // lying flat, on its side either way, upside down
        for (degrees in listOf(-1, 90, 270, 180, 45, 315)) release.turned(degrees)
        aSecondPasses()
        assertEquals(0, released)
        // upright for less than a moment, then flat again
        release.turned(5)
        release.turned(-1)
        aSecondPasses()
        assertEquals(0, released)
        // upright and staying there, the sensor reporting all the while
        release.turned(350)
        release.turned(2)
        release.turned(20)
        aSecondPasses()
        assertEquals(1, released)
    }
}
