package nl.ergobuddy.ui.usage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.usage_later
import nl.ergobuddy.shared.resources.usage_new
import nl.ergobuddy.shared.resources.usage_no
import nl.ergobuddy.shared.resources.usage_text
import nl.ergobuddy.shared.resources.usage_title
import nl.ergobuddy.shared.resources.usage_yes
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.usage.UsageConsent
import org.jetbrains.compose.resources.stringResource

/**
 * How the two answers of the question about counting look, in one place: both on the screen, the same size and readable without scrolling, "Ja, prima" filled
 * and "Nee, liever niet" outlined. Nothing is preselected. Change [YES] and [NO] to ButtonStyle.OUTLINE to make them equal again.
 */
object UsageAnswerStyle {
    val YES = ButtonStyle.PRIMARY
    val NO = ButtonStyle.OUTLINE
}

/**
 * The two answer buttons, "Nee, liever niet" first (on top, or on the left side by side) and "Ja, prima" last (at the bottom, or on the right); [onAnswer] gets the
 * answer. They are drawn in that order, so a screen reader reads them in the order they are seen.
 */
@Composable
fun UsageAnswerButtons(onAnswer: (UsageConsent) -> Unit, sideBySide: Boolean = false, height: Dp = 52.dp) {
    val no: @Composable (Modifier) -> Unit = { m -> PillButton(stringResource(Res.string.usage_no), { onAnswer(UsageConsent.NO) }, m, UsageAnswerStyle.NO, height = height) }
    val yes: @Composable (Modifier) -> Unit = { m -> PillButton(stringResource(Res.string.usage_yes), { onAnswer(UsageConsent.YES) }, m, UsageAnswerStyle.YES, height = height) }
    if (sideBySide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            no(Modifier.weight(1f))
            yes(Modifier.weight(1f))
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            no(Modifier.fillMaxWidth())
            yes(Modifier.fillMaxWidth())
        }
    }
}

/**
 * The question again, for people who answered an older wording (or none) before, as a dialog on the home screen. [onDismiss] closes it without an answer, then it
 * comes back at the next cold start (twice at most).
 */
@Composable
fun UsageQuestionDialog(onDismiss: () -> Unit, onAnswer: (UsageConsent) -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        UsageQuestionPage(onAnswer)
    }
}

/**
 * What the dialog shows: a card that is never higher than the screen, with the text in a part that scrolls when a large font needs it, and the two answers under
 * it, always in view. On a phone on its side the answers are next to each other.
 */
@Composable
fun UsageQuestionPage(onAnswer: (UsageConsent) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing).padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        val screenHeight = maxHeight
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(max = screenHeight)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).background(androidx.compose.ui.graphics.Color.White),
        ) {
            val wide = maxWidth - 40.dp >= 440.dp
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { QuestionTexts() }
                UsageAnswerButtons(onAnswer, sideBySide = wide, height = 48.dp)
            }
        }
    }
}

@Composable
private fun QuestionTexts() {
    Txt(stringResource(Res.string.usage_title), 17, weight = androidx.compose.ui.text.font.FontWeight.Bold)
    Muted(stringResource(Res.string.usage_new), size = 11)
    Muted(stringResource(Res.string.usage_text), size = 12)
    Muted(stringResource(Res.string.usage_later), size = 11)
}
