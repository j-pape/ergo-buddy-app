package nl.ergobuddy.ui.components

import nl.ergobuddy.core.present.ftpLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.ramp.RampResultCalc
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Answer { ASKING, CONFIRMING, SAVED, DECLINED }

/**
 * "Nieuwe FTP: X W" with "Opslaan in profiel" / "Niet nu". Never saves by itself. A candidate more than 20 % away from the [knownFtpW] first asks for a
 * confirmation; [lessReliable] adds the "minder betrouwbaar" label. [rampBased] explains the number as 75 % of the best minute (ramp test) instead of 0.95 x the 20 minute average.
 */
@Composable
fun FtpOfferCard(candidateW: Int, knownFtpW: Int?, lessReliable: Boolean, onSave: (Int) -> Unit, modifier: Modifier = Modifier, rampBased: Boolean = false, explanation: StringResource? = null) {
    var answer by remember { mutableStateOf(Answer.ASKING) }
    Card(modifier, color = Palette.dark, radius = 20.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val display = LocalPowerDisplay.current.display
            Txt(stringResource(Res.string.ftp_new, ftpLabel(candidateW, display)), 22, weight = FontWeight.Bold, color = Color.White)
            if (lessReliable) Badge(stringResource(Res.string.ramp_result_less), bg = Palette.warn, fg = Palette.ink)
        }
        when (answer) {
            Answer.ASKING -> {
                Txt(stringResource(explanation ?: if (rampBased) Res.string.ftp_new_text_ramp else Res.string.ftp_new_text), 12, Modifier.padding(top = 4.dp, bottom = 10.dp), color = Palette.darkMute)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(stringResource(Res.string.ftp_save), {
                        if (RampResultCalc.needsConfirmation(candidateW, knownFtpW)) answer = Answer.CONFIRMING else { answer = Answer.SAVED; onSave(candidateW) }
                    }, style = ButtonStyle.ACCENT, height = 40.dp)
                    PillButton(stringResource(Res.string.ftp_not_now), { answer = Answer.DECLINED }, style = ButtonStyle.OUTLINE, height = 40.dp)
                }
            }
            Answer.CONFIRMING -> {
                Txt(stringResource(Res.string.ramp_confirm_title), 14, Modifier.padding(top = 6.dp), FontWeight.Bold, Color.White)
                Txt(stringResource(Res.string.ramp_confirm_text, ftpLabel(candidateW, LocalPowerDisplay.current.display), ftpLabel(knownFtpW ?: 0, LocalPowerDisplay.current.display)), 12, Modifier.padding(top = 2.dp, bottom = 10.dp), color = Palette.darkMute)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(stringResource(Res.string.ramp_confirm_yes), { answer = Answer.SAVED; onSave(candidateW) }, style = ButtonStyle.ACCENT, height = 40.dp)
                    PillButton(stringResource(Res.string.cancel), { answer = Answer.DECLINED }, style = ButtonStyle.OUTLINE, height = 40.dp)
                }
            }
            Answer.SAVED -> Txt(stringResource(Res.string.ftp_saved), 14, Modifier.padding(top = 6.dp), FontWeight.Bold, Palette.good)
            Answer.DECLINED -> Txt(stringResource(Res.string.ftp_not_saved), 13, Modifier.padding(top = 6.dp), color = Palette.darkMute)
        }
    }
}
