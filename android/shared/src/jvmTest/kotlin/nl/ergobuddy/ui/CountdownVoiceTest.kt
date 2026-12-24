package nl.ergobuddy.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableSharedFlow
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.speech.Speaker
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.group.CountdownVoice
import kotlin.test.Test
import kotlin.test.assertEquals

class CountdownVoiceTest : ViewModelTestBase() {
    @Test
    fun theVoiceExistsBeforeThreeIsDue() {
        val log = ArrayList<String>()
        val speaker by lazy {
            log += "made"
            object : Speaker {
                override fun speak(utterance: Utterance, interrupt: Boolean) {
                    log += "said"
                }
                override fun stop() = Unit
                override fun release() = Unit
            }
        }
        val countdown = MutableSharedFlow<Int>(extraBufferCapacity = 4)
        var inLobby by mutableStateOf(false)
        val ui = UiHarness { CountdownVoice(inLobby, countdown) { speaker } }
        ui.frames()
        assertEquals(emptyList<String>(), log, "no lobby, no voice")
        inLobby = true
        ui.frames()
        assertEquals(listOf("made"), log, "ready as soon as there is a lobby")
        countdown.tryEmit(3)
        ui.frames()
        assertEquals(listOf("made", "said"), log)
        ui.close()
    }
}
