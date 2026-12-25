package nl.ergobuddy.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * The text that goes out with "Link delen": what the app is and where to get it. Never anything about a group or a person; the group code of a
 * waiting room is not in it, also when it is shared from there.
 */
@Composable
fun appShareText(): String = stringResource(Res.string.share_app_text, AppLink.URL)

/** The code with the address under it and the button that opens the share sheet; [onShare] returns false when nothing on the phone can share. */
@Composable
private fun CodeAndButton(onShare: (String) -> Boolean, codeSize: Dp, modifier: Modifier = Modifier) {
    val text = appShareText()
    var failed by remember { mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QrCode(codeSize, description = stringResource(Res.string.share_app_qr_description, AppLink.SHOWN))
        Txt(AppLink.SHOWN, 16, weight = FontWeight.Bold, align = TextAlign.Center)
        PillButton(stringResource(Res.string.share_app_button), { failed = !onShare(text) }, Modifier.fillMaxWidth(), ButtonStyle.DARK, height = 52.dp)
        if (failed) Txt(stringResource(if (nl.ergobuddy.ui.app.LocalAppPlatform.current == nl.ergobuddy.ui.app.AppPlatform.IOS) Res.string.grp_share_failed_ios else Res.string.grp_share_failed), 12, color = Palette.high, align = TextAlign.Center)
    }
}

/** Instellingen > Deel de app: for somebody next to you, the code to scan; for somebody far away, the link. */
@Composable
fun ShareAppPage(landscape: Boolean, onShare: (String) -> Boolean, onBack: () -> Unit) {
    PageBody {
        PageHeader(stringResource(Res.string.set_share), stringResource(Res.string.set_share_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        TwoPane(landscape, 1f, 1f, left = {
            Card(Modifier.fillMaxWidth(), radius = 22.dp) {
                Txt(stringResource(Res.string.share_app_scan), 16, weight = FontWeight.Bold)
                Muted(stringResource(Res.string.share_app_scan_sub), Modifier.padding(top = 2.dp), size = 13)
            }
        }, right = {
            Card(Modifier.fillMaxWidth(), radius = 22.dp) {
                CodeAndButton(onShare, 200.dp, Modifier.fillMaxWidth())
            }
        })
    }
}

/** The same from the waiting room of a group, as a card over it: the code is not in the way of the group code, the people or the start button. */
@Composable
fun ShareAppDialog(onShare: (String) -> Boolean, onClose: () -> Unit) {
    ModalCard(onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(Res.string.share_app_ask), 18, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.share_app_scan_sub), size = 13)
            CodeAndButton(onShare, 180.dp, Modifier.fillMaxWidth())
            PillButton(stringResource(Res.string.grp_close_message), onClose, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 44.dp)
        }
    }
}
