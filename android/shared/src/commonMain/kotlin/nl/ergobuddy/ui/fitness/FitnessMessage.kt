package nl.ergobuddy.ui.fitness

import nl.ergobuddy.ui.components.contentNames
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.fitness.FitnessComparison
import nl.ergobuddy.core.fitness.FitnessVerdict
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.GlyphIcon
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Title
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.components.appInsets
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** The message of designs 17 and 18: fitness seems to have changed, so an FTP test is suggested. It never changes the FTP. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FitnessMessage(state: FitnessUiState, onPlanTest: () -> Unit, onNotNow: () -> Unit) {
    val verdict = state.suggestion ?: return
    val comparison = state.comparison as? FitnessComparison.Compared ?: return
    val up = verdict == FitnessVerdict.BETTER
    BackHandler(enabled = true) { onNotNow() }
    // covers the whole app: touches must not reach what is behind it
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Palette.bg).pointerInput(Unit) { detectTapGestures { } }.windowInsetsPadding(appInsets().safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val landscape = maxWidth > maxHeight
        val head: @Composable () -> Unit = {
            state.justRowed?.let { s ->
                Column {
                    Title(stringResource(Res.string.fit_msg_done), size = if (landscape) 22 else 28)
                    val time = formatClock(s.durationSec)
                    val name = contentNames().workoutName(s.workoutId, s.workoutName)
                    Muted(
                        s.avgPowerW?.let { stringResource(Res.string.fit_msg_session, name, time, it) }
                            ?: stringResource(Res.string.fit_msg_session_short, name, time),
                        size = 14,
                    )
                }
            }
        }
        val card: @Composable () -> Unit = {
            Card(radius = 22.dp) {
                val tone = if (up) Palette.softIn else Palette.softLow
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(tone), contentAlignment = Alignment.Center) {
                        Txt(if (up) "↑" else "↓", 22, weight = FontWeight.Bold, color = if (up) Palette.good else Palette.low)
                    }
                    Txt(stringResource(if (up) Res.string.fit_msg_up_title else Res.string.fit_msg_down_title), 18, Modifier.weight(1f), FontWeight.Bold)
                }
                Txt(stringResource(if (up) Res.string.fit_msg_up_text else Res.string.fit_msg_down_text), 15, Modifier.padding(vertical = 10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Period(stringResource(Res.string.fit_msg_first), comparison.baselineW, comparison.referenceHr, Palette.field, Modifier.weight(1f))
                    GlyphIcon(Glyph.CHEVRON_RIGHT, 18.dp, Palette.mute)
                    Period(stringResource(Res.string.fit_msg_last), comparison.recentW, comparison.referenceHr, tone, Modifier.weight(1f))
                }
            }
        }
        val buttons: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                PillButton(stringResource(Res.string.fit_msg_plan), onPlanTest, Modifier.fillMaxWidth(), style = ButtonStyle.PRIMARY, height = 52.dp)
                Muted(stringResource(Res.string.fit_msg_plan_note), size = 13)
                PillButton(stringResource(Res.string.fit_msg_not_now), onNotNow, Modifier.fillMaxWidth(), style = ButtonStyle.OUTLINE, height = 52.dp)
            }
        }
        if (landscape) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                head()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.weight(1f)) { card() }
                    Box(Modifier.width(240.dp)) { buttons() }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    head()
                    card()
                }
                Box(Modifier.padding(top = 10.dp)) { buttons() }
            }
        }
    }
}

@Composable
private fun Period(label: String, watts: Double, referenceHr: Int, background: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(background).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Muted(label, size = 13)
        Txt(stringResource(Res.string.fit_msg_watts, roundHalfUpInt(watts)), 24, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.fit_msg_at, referenceHr), size = 12)
    }
}
