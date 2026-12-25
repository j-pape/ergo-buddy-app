package nl.ergobuddy.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalDensity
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
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * The text that goes out with "Link delen": what the app is and where to get it. Never anything about a group or a person; the group code of a
 * waiting room is not in it, also when it is shared from there.
 */
@Composable
fun appShareText(): String = stringResource(Res.string.share_app_text, AppLink.URL)

/** The code with the address under it. At large text the code gets smaller (never below 150 dp) so that more of the page stays in sight. */
@Composable
private fun CodeWithAddress(size: Dp, modifier: Modifier = Modifier) {
    val big = LocalDensity.current.fontScale >= 1.5f
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QrCode(if (big) minOf(size, 150.dp) else size, description = stringResource(Res.string.share_app_qr_description, AppLink.SHOWN))
        Txt(AppLink.SHOWN, 16, weight = FontWeight.Bold, align = TextAlign.Center)
    }
}

/** The button that opens the share sheet; the failure ("nothing to share with") shows under it. [onShare] returns false when nothing on the phone can share. */
@Composable
private fun ShareButton(onShare: (String) -> Boolean, modifier: Modifier = Modifier, height: Dp = 52.dp) {
    val text = appShareText()
    var failed by remember { mutableStateOf(false) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        PillButton(stringResource(Res.string.share_app_button), { failed = !onShare(text) }, Modifier.fillMaxWidth(), ButtonStyle.DARK, height = height)
        if (failed) {
            val ios = nl.ergobuddy.ui.app.LocalAppPlatform.current == nl.ergobuddy.ui.app.AppPlatform.IOS
            Txt(stringResource(if (ios) Res.string.grp_share_failed_ios else Res.string.grp_share_failed), 12, Modifier.padding(top = 6.dp), color = Palette.high, align = TextAlign.Center)
        }
    }
}

/**
 * Instellingen > Deel de app: for somebody next to you, the code to scan; for somebody far away, the link. In portrait the code first and what it is
 * for under it; in landscape the code on the right and the words and the button on the left, so that it all stands on one small screen.
 */
@Composable
fun ShareAppPage(landscape: Boolean, onShare: (String) -> Boolean, onBack: () -> Unit) {
    val header = @Composable {
        PageHeader(stringResource(Res.string.set_share), stringResource(Res.string.set_share_sub), landscape, stringResource(Res.string.nav_settings), onBack)
    }
    val words = @Composable {
        Txt(stringResource(Res.string.share_app_scan), 16, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.share_app_scan_sub), Modifier.padding(top = 2.dp), size = 13)
    }
    PageBody {
        if (landscape) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    header()
                    Card(Modifier.fillMaxWidth(), radius = 22.dp, padding = PaddingValues(16.dp)) {
                        words()
                        ShareButton(onShare, Modifier.padding(top = 10.dp), height = 48.dp)
                    }
                }
                Card(Modifier.weight(1f), radius = 22.dp, padding = PaddingValues(16.dp)) {
                    CodeWithAddress(170.dp, Modifier.fillMaxWidth())
                }
            }
        } else {
            header()
            Card(Modifier.fillMaxWidth(), radius = 22.dp) {
                CodeWithAddress(200.dp, Modifier.fillMaxWidth())
                ShareButton(onShare, Modifier.padding(top = 10.dp))
            }
            Card(Modifier.fillMaxWidth(), radius = 22.dp) { words() }
        }
    }
}

/**
 * The same from the waiting room of a group, as a card over it: the code is not in the way of the group code, the people or the start button. In
 * landscape two columns: the code with the address, and the words with the buttons.
 */
@Composable
fun ShareAppDialog(landscape: Boolean, onShare: (String) -> Boolean, onClose: () -> Unit) {
    ModalCard(onClose, maxWidth = if (landscape) 560.dp else 380.dp) {
        val words = @Composable {
            Txt(stringResource(Res.string.share_app_ask), 18, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.share_app_scan_sub), Modifier.padding(top = 6.dp, bottom = 10.dp), size = 13)
        }
        val close = @Composable { PillButton(stringResource(Res.string.grp_close_message), onClose, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 44.dp) }
        if (landscape) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                CodeWithAddress(160.dp, Modifier.weight(1f))
                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column { words() }
                    ShareButton(onShare, height = 48.dp)
                    close()
                }
            }
        } else {
            // the code right under the title, so that it is in sight first, also at large text
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(stringResource(Res.string.share_app_ask), 18, weight = FontWeight.Bold)
                CodeWithAddress(180.dp, Modifier.fillMaxWidth())
                Muted(stringResource(Res.string.share_app_scan_sub), size = 13)
                ShareButton(onShare)
                close()
            }
        }
    }
}
