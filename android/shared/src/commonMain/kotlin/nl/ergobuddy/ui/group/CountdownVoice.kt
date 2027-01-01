package nl.ergobuddy.ui.group

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.Flow
import nl.ergobuddy.core.voice.Utterance
import nl.ergobuddy.core.voice.VoiceTemplates
import nl.ergobuddy.speech.Speaker

/**
 * Says "three, two, one". The app makes its voice only when it is first asked for, and making it takes longer than a second: so it is asked for as
 * soon as there is a lobby, not at "three".
 */
@Composable
internal fun CountdownVoice(inLobby: Boolean, countdown: Flow<Int>, firstLines: List<Utterance> = emptyList(), startsInSec: Int? = null, speaker: () -> Speaker) {
    LaunchedEffect(inLobby) { if (inLobby) speaker().prepare() }
    val counting = inLobby && startsInSec != null && startsInSec > 0
    LaunchedEffect(counting) { if (counting) speaker().countdownStarts((startsInSec ?: 0) * 1000L, firstLines) }
    // the line that comes right after "one" has to start on every phone together
    LaunchedEffect(firstLines) { firstLines.forEach { speaker().prepare(it) } }
    LaunchedEffect(countdown) { countdown.collect { speaker().let { s -> s.speak(VoiceTemplates.of(s.language).countdown(it), interrupt = true) } } }
}
