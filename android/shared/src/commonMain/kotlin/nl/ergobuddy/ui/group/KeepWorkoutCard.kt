package nl.ergobuddy.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.ergobuddy.group.KeptWorkouts
import nl.ergobuddy.group.WorkoutOffer
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * Offers to keep the workout of a group training when this phone does not have it; shows nothing otherwise. Never in the way of anything.
 *
 * @param onLater set right after the group: a question with "Niet nu". Without it (the training in Historie) only the button.
 */
@Composable
fun KeepWorkoutCard(kept: KeptWorkouts, key: String?, onLater: (() -> Unit)?) {
    var offer by remember(key) { mutableStateOf<WorkoutOffer?>(null) }
    var done by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(kept, key) { offer = kept.offer(key) }
    val found = offer ?: return
    val keep: () -> Unit = { scope.launch { done = kept.keep(found.key) } }
    when {
        done -> Card(Modifier.fillMaxWidth(), color = Palette.softIn, radius = 18.dp) { Txt(stringResource(Res.string.grp_keep_done), 13, weight = FontWeight.Bold) }
        onLater == null -> PillButton(stringResource(Res.string.grp_keep_button), keep, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 48.dp)
        else -> Card(Modifier.fillMaxWidth(), radius = 18.dp) {
            Txt(stringResource(Res.string.grp_keep_text), 13, weight = FontWeight.Bold)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(stringResource(Res.string.grp_keep), keep, Modifier.weight(1f), ButtonStyle.PRIMARY, height = 36.dp)
                PillButton(stringResource(Res.string.grp_keep_later), onLater, Modifier.weight(1f), ButtonStyle.OUTLINE, height = 36.dp)
            }
        }
    }
}
