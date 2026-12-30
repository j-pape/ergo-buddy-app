package nl.ergobuddy.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.profile.FtpTest8
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.ftp8_calc
import nl.ergobuddy.shared.resources.ftp8_equal
import nl.ergobuddy.shared.resources.ftp8_estimate
import nl.ergobuddy.shared.resources.ftp8_higher
import nl.ergobuddy.shared.resources.ftp8_lower
import nl.ergobuddy.shared.resources.ftp_tip
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The text under "Nieuwe FTP" that explains the calculation of the 2 x 8 minute test; null for the other tests (the offer card has its own text for those). */
fun ftpExplanationFor(workoutId: String?): StringResource? = if (workoutId == FtpTest.EIGHT_MIN_ID) Res.string.ftp8_calc else null

/**
 * The average power of the two test blocks of a stored 2 x 8 minute session, in the order rowed; empty for any other workout and when a block was not rowed long enough
 * to count (the comparison is only for a test that gave a result).
 */
fun eightMinuteBlockPowers(record: SessionRecord?): List<Int?> {
    if (record?.workoutId != FtpTest.EIGHT_MIN_ID) return emptyList()
    val blocks = record.blocks.filter { it.kind == BlockKind.TEST }
    if (blocks.size != 2 || blocks.any { it.durationSec < FtpTest8.MIN_VALID_SEC }) return emptyList()
    return blocks.map { it.avgPowerW }
}

/**
 * What goes with the result of an FTP test: for the 2 x 8 minute test that the factors come from cycling, and how the second block compares with the first (whole
 * percent of power: lower, higher, or about equal when it rounds to 0); for every test the tip about threshold workouts that cannot be kept up.
 */
@Composable
fun FtpTestNotes(workoutId: String?, blockPowers: List<Int?>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (workoutId == FtpTest.EIGHT_MIN_ID) {
            Muted(stringResource(Res.string.ftp8_estimate), size = 12)
            val change = FtpTest8.comparison(blockPowers.getOrNull(0)?.toDouble(), blockPowers.getOrNull(1)?.toDouble())
            if (change != null) {
                val text = when {
                    change < 0 -> stringResource(Res.string.ftp8_lower, -change)
                    change > 0 -> stringResource(Res.string.ftp8_higher, change)
                    else -> stringResource(Res.string.ftp8_equal)
                }
                Txt(text, 14, Modifier.padding(top = 2.dp), FontWeight.Bold, Palette.ink)
            }
        }
        Muted(stringResource(Res.string.ftp_tip), size = 12)
    }
}
