package nl.ergobuddy.ui.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.components.appInsets
import nl.ergobuddy.ui.components.noIndicationClick
import nl.ergobuddy.ui.theme.Palette

private const val SHOWN_MS = 5_000L

/** A short message at the top of the screen; it goes away by itself or with a tap. */
@Composable
fun TestPlannedNotice(text: String, onDone: () -> Unit) {
    LaunchedEffect(text) {
        delay(SHOWN_MS)
        onDone()
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(appInsets().safeDrawing).padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Txt(
            text, 15,
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.dark).noIndicationClick(onDone).padding(horizontal = 18.dp, vertical = 14.dp),
            FontWeight.Bold, Color.White,
        )
    }
}
