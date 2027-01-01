package nl.ergobuddy.ui.share

import nl.ergobuddy.ui.components.midSentence
import nl.ergobuddy.ui.components.contentNames
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.ergobuddy.ImageSharing
import nl.ergobuddy.PngImage
import nl.ergobuddy.SaveOutcome
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Glyph
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.components.dateLong
import nl.ergobuddy.ui.theme.Palette
import nl.ergobuddy.ui.theme.ubuntu
import org.jetbrains.compose.resources.stringResource

/** The two pictures as shown in the preview and as the files that are saved or shared. */
class ShareImages(val chartPreview: ImageBitmap, val totalsPreview: ImageBitmap, val files: List<PngImage>)

/** Draws both images and encodes them as PNG without metadata; meant for a background thread. */
fun buildShareImages(data: ShareImageData, labels: ShareLabels, fonts: ShareFonts, heartRate: Boolean, sharing: ImageSharing, baseName: String): ShareImages {
    val chart = ShareImageRenderer.renderChart(data, labels, fonts, heartRate)
    val totals = ShareImageRenderer.renderTotals(data, labels, fonts, heartRate)
    val suffix = if (heartRate && data.hasHeartRate) "-hartslag" else ""
    return ShareImages(
        chart, totals,
        listOf(
            PngImage("$baseName-grafiek$suffix.png", PngSanitizer.strip(sharing.encodePng(chart))),
            PngImage("$baseName-cijfers$suffix.png", PngSanitizer.strip(sharing.encodePng(totals))),
        ),
    )
}

/** `ergo-buddy-2026-12-22`: the date of the training; no name of the user. */
fun shareBaseName(startedAtMs: Long, utcOffsetMinutes: Int): String {
    val d = civilDateOf(startedAtMs, utcOffsetMinutes)
    return "ergo-buddy-${d.year}-${d.month.toString().padStart(2, '0')}-${d.day.toString().padStart(2, '0')}"
}

/** What the open preview is about. */
class ShareRequest(val record: SessionRecord, val utcOffsetMinutes: Int, val sharing: ImageSharing)

/**
 * The state of the preview, kept above the screens: a screen is rebuilt when the phone is turned (landscape and portrait are different layouts), which
 * would close a preview that belonged to it. The heart-rate switch survives a turn but is off at every new opening.
 */
class ShareDialogController {
    var request by mutableStateOf<ShareRequest?>(null)
        private set
    var heartRate by mutableStateOf(false)

    fun open(request: ShareRequest) { heartRate = false; this.request = request }
    fun close() { request = null }
}

val LocalShareDialog = androidx.compose.runtime.compositionLocalOf<ShareDialogController?> { null }

/** Provides the preview controller to everything inside and shows the preview over it. Used once, at the root of the app. */
@Composable
fun ProvideShareDialog(content: @Composable () -> Unit) {
    val controller = remember { ShareDialogController() }
    androidx.compose.runtime.CompositionLocalProvider(LocalShareDialog provides controller) {
        content()
        ShareDialogHost(controller)
    }
}

@Composable
internal fun ShareDialogHost(controller: ShareDialogController) {
    val r = controller.request ?: return
    ShareImagesDialog(r.record, r.utcOffsetMinutes, r.sharing, controller.heartRate, { controller.heartRate = it }, controller::close)
}

/** The button "Afbeeldingen delen" that opens the preview; hidden where the platform cannot save or share ([sharing] null). */
@Composable
fun ShareImagesButton(record: SessionRecord, utcOffsetMinutes: Int, sharing: ImageSharing?, modifier: Modifier = Modifier, style: ButtonStyle = ButtonStyle.OUTLINE) {
    if (sharing == null) return
    val provided = LocalShareDialog.current
    val own = remember { ShareDialogController() }
    val controller = provided ?: own
    PillButton(stringResource(Res.string.share_button), { controller.open(ShareRequest(record, utcOffsetMinutes, sharing)) }, modifier, style, icon = Glyph.DOWNLOAD, height = 52.dp)
    // without a host above (a screen on its own, in tests) the button shows the preview itself
    if (provided == null) ShareDialogHost(own)
}

private sealed interface Rendering {
    data object Busy : Rendering
    data object Failed : Rendering
    class Done(val images: ShareImages) : Rendering
}

@Composable
internal fun ShareImagesDialog(record: SessionRecord, utcOffsetMinutes: Int, sharing: ImageSharing, heartRate: Boolean, onHeartRate: (Boolean) -> Unit, onClose: () -> Unit) {
    val dateText = dateLong(civilDateOf(record.startedAtMs, utcOffsetMinutes), withYear = true).midSentence()
    val names = contentNames()
    val data = remember(record, dateText, names) { ShareImageData.from(record, dateText, names) }
    val labels = ShareLabels(
        site = "ergo-buddy.nl", time = stringResource(Res.string.share_img_time), avgPower = stringResource(Res.string.share_img_avg_power),
        inTarget = stringResource(Res.string.share_img_in_target), distance = stringResource(Res.string.share_img_distance), avgSplit = stringResource(Res.string.share_img_avg_split),
        strokeRate = stringResource(Res.string.share_img_stroke_rate), avgHeartRate = stringResource(Res.string.share_img_avg_hr),
        timeInTarget = stringResource(Res.string.share_img_time_in_target), legendPower = stringResource(Res.string.share_img_legend_power),
        legendTarget = stringResource(Res.string.share_img_legend_target), legendHeartRate = stringResource(Res.string.share_img_legend_hr),
        minutes = stringResource(Res.string.share_img_minutes), seconds = stringResource(Res.string.share_img_seconds), perMinute = stringResource(Res.string.share_img_per_minute),
        noSamples = stringResource(Res.string.share_img_no_samples),
    )
    val fonts = ShareFonts(LocalFontFamilyResolver.current, ubuntu())
    val baseName = shareBaseName(record.startedAtMs, utcOffsetMinutes)
    var rendering by remember { mutableStateOf<Rendering>(Rendering.Busy) }
    LaunchedEffect(heartRate, data, fonts.family) {
        rendering = Rendering.Busy
        rendering = try {
            // off the main thread: drawing and encoding two 1080 x 1350 pictures takes a moment
            ShareImageRenderer.prepare(fonts)
            Rendering.Done(withContext(Dispatchers.Default) { buildShareImages(data, labels, fonts, heartRate, sharing, baseName) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Rendering.Failed
        }
    }
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    // one action at a time: a second tap while saving or sharing does nothing
    var busy by remember { mutableStateOf(false) }
    val ios = nl.ergobuddy.ui.app.LocalAppPlatform.current == nl.ergobuddy.ui.app.AppPlatform.IOS
    val saved = if (ios) stringResource(Res.string.share_saved_ios) else stringResource(Res.string.share_saved, "Pictures/Ergo-Buddy")
    val saveFailed = stringResource(Res.string.share_save_failed)
    val shareFailed = stringResource(Res.string.share_share_failed)
    val done = (rendering as? Rendering.Done)?.images

    val saveAction: () -> Unit = save@{
        val files = done?.files ?: return@save
        if (busy) return@save
        busy = true
        message = null
        scope.launch {
            try { message = when (sharing.saveToGallery(files)) { is SaveOutcome.Saved -> saved to true; SaveOutcome.Failed -> saveFailed to false } } finally { busy = false }
        }
    }
    val shareAction: () -> Unit = share@{
        val files = done?.files ?: return@share
        if (busy) return@share
        busy = true
        message = null
        scope.launch {
            try { if (!sharing.share(files)) message = shareFailed to false } finally { busy = false }
        }
    }
    val title: @Composable () -> Unit = { Txt(stringResource(Res.string.share_title), 20, weight = FontWeight.Bold) }
    val status: @Composable () -> Unit = {
        when (rendering) {
            Rendering.Busy -> Muted(stringResource(Res.string.share_rendering), size = 13)
            Rendering.Failed -> Txt(stringResource(Res.string.share_render_failed), 13, color = Palette.high)
            is Rendering.Done -> Unit
        }
        message?.let { (text, ok) -> Txt(text, 13, weight = FontWeight.Medium, color = if (ok) Palette.good else Palette.high) }
    }
    val switch: @Composable () -> Unit = {
        if (data.hasHeartRate) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Txt(stringResource(Res.string.share_hr_switch), 15, weight = FontWeight.Bold)
                Muted(stringResource(Res.string.share_hr_hint), size = 12)
            }
            nl.ergobuddy.ui.components.Toggle(heartRate, onHeartRate)
        }
    }
    val buttons: @Composable (Boolean) -> Unit = { compact ->
        PillButton(stringResource(if (ios) Res.string.share_save_ios else Res.string.share_save), saveAction, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, enabled = done != null && !busy, height = if (compact) 48.dp else 52.dp)
        PillButton(stringResource(Res.string.share_share), shareAction, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, enabled = done != null && !busy, height = if (compact) 48.dp else 52.dp)
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing).padding(12.dp), contentAlignment = Alignment.Center) {
            val card = Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White)
            if (maxWidth > maxHeight) {
                // landscape (the phone often still lies like that after a workout): the pictures left, the controls right, the buttons never below the fold
                Row(card.widthIn(max = 780.dp).fillMaxWidth().heightIn(max = maxHeight).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    BoxWithConstraints(Modifier.weight(1.4f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val each = minOf((maxWidth - 10.dp) / 2, maxHeight * (ShareImageRenderer.WIDTH.toFloat() / ShareImageRenderer.HEIGHT))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Preview(done?.chartPreview, stringResource(Res.string.share_preview_chart), Modifier.width(each))
                            Preview(done?.totalsPreview, stringResource(Res.string.share_preview_totals), Modifier.width(each))
                        }
                    }
                    // the switch, the result and the buttons are fixed and always in view; only the explanation gives way when the phone is low
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        switch()
                        status()
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Muted(stringResource(Res.string.share_note), size = 12) }
                        buttons(true)
                        PillButton(stringResource(Res.string.share_close), onClose, Modifier.fillMaxWidth(), ButtonStyle.GHOST, height = 40.dp)
                    }
                }
            } else {
                Column(card.widthIn(max = 420.dp).fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    title()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Preview(done?.chartPreview, stringResource(Res.string.share_preview_chart), Modifier.weight(1f))
                        Preview(done?.totalsPreview, stringResource(Res.string.share_preview_totals), Modifier.weight(1f))
                    }
                    status(); switch()
                    buttons(false)
                    Muted(stringResource(Res.string.share_note), size = 12)
                    PillButton(stringResource(Res.string.share_close), onClose, Modifier.fillMaxWidth(), ButtonStyle.GHOST, height = 44.dp)
                }
            }
        }
    }
}

@Composable
private fun Preview(image: ImageBitmap?, description: String, modifier: Modifier) {
    Box(modifier.aspectRatio(ShareImageRenderer.WIDTH.toFloat() / ShareImageRenderer.HEIGHT).clip(RoundedCornerShape(10.dp)).border(1.5.dp, Palette.good, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, description, Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
        else Muted("…", size = 14)
    }
}
