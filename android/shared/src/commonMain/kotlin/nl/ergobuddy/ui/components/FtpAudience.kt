package nl.ergobuddy.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.FtpTestAudience
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.cancel
import nl.ergobuddy.shared.resources.ftp_aud_beginners
import nl.ergobuddy.shared.resources.ftp_aud_beginners_why
import nl.ergobuddy.shared.resources.ftp_aud_good
import nl.ergobuddy.shared.resources.ftp_aud_good_why
import nl.ergobuddy.shared.resources.ftp_aud_pros
import nl.ergobuddy.shared.resources.ftp_aud_pros_why
import nl.ergobuddy.shared.resources.ftp_choice_default
import nl.ergobuddy.shared.resources.ftp_choice_title
import nl.ergobuddy.shared.resources.wk_about_minutes_long
import nl.ergobuddy.shared.resources.wk_minutes_long
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

@Composable
fun ftpAudienceLabel(a: FtpTestAudience): String = stringResource(
    when (a) { FtpTestAudience.BEGINNERS -> Res.string.ftp_aud_beginners; FtpTestAudience.GOOD_ROWERS -> Res.string.ftp_aud_good; FtpTestAudience.PROS -> Res.string.ftp_aud_pros },
)

@Composable
fun ftpAudienceWhy(a: FtpTestAudience): String = stringResource(
    when (a) { FtpTestAudience.BEGINNERS -> Res.string.ftp_aud_beginners_why; FtpTestAudience.GOOD_ROWERS -> Res.string.ftp_aud_good_why; FtpTestAudience.PROS -> Res.string.ftp_aud_pros_why },
)

/** Who the test suits best, as a label on its card in the library; nothing for a workout that is no FTP test. */
@Composable
fun FtpAudienceBadge(workoutId: String?, modifier: Modifier = Modifier) {
    val a = FtpTest.audience(workoutId) ?: return
    Badge(ftpAudienceLabel(a), modifier, bg = Palette.accent, fg = Palette.ink)
}

/** The label and the one sentence of why, on the detail page of an FTP test. */
@Composable
fun FtpAudienceNote(workoutId: String?, modifier: Modifier = Modifier) {
    val a = FtpTest.audience(workoutId) ?: return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Badge(ftpAudienceLabel(a), bg = Palette.accent, fg = Palette.ink)
        Txt(ftpAudienceWhy(a), 13, color = Palette.ink)
    }
}

/**
 * The choice of the three FTP tests: ramp test first and marked as the default, then the 2 x 8 minute test and the 20 minute test, each with who it suits, its length
 * and the one sentence of why. Picking one starts it. On a wide screen (a phone on its side) the three stand next to each other, so that nothing needs scrolling.
 */
@Composable
fun FtpTestChoice(onPick: (String) -> Unit, onCancel: () -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints {
        val wide = maxWidth >= 600.dp
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(Res.string.ftp_choice_title), 19, weight = FontWeight.Bold)
            if (wide) {
                androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (id in FtpTest.CHOICE) ChoiceCard(id, onPick, Modifier.weight(1f))
                }
            } else {
                for (id in FtpTest.CHOICE) ChoiceCard(id, onPick, Modifier.fillMaxWidth())
            }
            PillButton(stringResource(Res.string.cancel), onCancel, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 44.dp)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ChoiceCard(id: String, onPick: (String) -> Unit, modifier: Modifier) {
    val template = WorkoutLibrary.byId(id) ?: return
    val a = FtpTest.audience(id) ?: return
    Card(modifier, color = Palette.softLow, radius = 16.dp, onClick = { onPick(id) }, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Badge(ftpAudienceLabel(a), bg = Palette.accent, fg = Palette.ink)
            if (id == FtpTest.WORKOUT_ID) Badge(stringResource(Res.string.ftp_choice_default), bg = Color.White, fg = Palette.subtle)
        }
        val minutes = (template.totalDurationSec + 30) / 60
        Txt(contentNames().workoutName(template.id, template.name), 16, Modifier.padding(top = 6.dp), FontWeight.Bold)
        Muted(stringResource(if (template.openEnded) Res.string.wk_about_minutes_long else Res.string.wk_minutes_long, minutes), size = 12)
        Txt(ftpAudienceWhy(a), 13, Modifier.padding(top = 4.dp), color = Palette.ink)
    }
}
