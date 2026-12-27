package nl.ergobuddy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.ergobuddy.core.race.TimeEntry
import nl.ergobuddy.shared.resources.Res
import nl.ergobuddy.shared.resources.time_entry_minutes
import nl.ergobuddy.shared.resources.time_entry_minutes_down
import nl.ergobuddy.shared.resources.time_entry_minutes_say
import nl.ergobuddy.shared.resources.time_entry_minutes_up
import nl.ergobuddy.shared.resources.time_entry_minutes_value
import nl.ergobuddy.shared.resources.time_entry_seconds_value
import nl.ergobuddy.shared.resources.time_entry_seconds
import nl.ergobuddy.shared.resources.time_entry_seconds_down
import nl.ergobuddy.shared.resources.time_entry_seconds_say
import nl.ergobuddy.shared.resources.time_entry_seconds_up
import nl.ergobuddy.ui.theme.LocalFont
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * A time in minutes and seconds: two big boxes with a colon between them, each with a minus and a plus of 48 dp. Held down a button repeats and speeds up;
 * tapping a number lets you type it (digits only, two of them) and Done or leaving the box takes it over. Minutes step by one, seconds by five
 * ([TimeEntry]); the time is [totalSec] and always within [range], so an invalid entry cannot exist.
 */
@Composable
fun MinutesSeconds(totalSec: Int, range: IntRange, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(totalSec)
    val change by rememberUpdatedState(onChange)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Top) {
        Group(
            stringResource(Res.string.time_entry_minutes), (totalSec / 60).toString(), stringResource(Res.string.time_entry_minutes_value, totalSec / 60),
            stringResource(Res.string.time_entry_minutes_up), stringResource(Res.string.time_entry_minutes_down), stringResource(Res.string.time_entry_minutes_say),
            onUp = { change(TimeEntry.minuteUp(now, range)) }, onDown = { change(TimeEntry.minuteDown(now, range)) },
            upEnabled = totalSec < range.last, downEnabled = totalSec > range.first,
            onTyped = { change(TimeEntry.typedMinutes(now, it, range)) },
        )
        Box(Modifier.heightIn(min = 64.dp).widthIn(min = 20.dp), contentAlignment = Alignment.Center) { Txt(":", 40, weight = FontWeight.Bold, color = Palette.mute) }
        Group(
            stringResource(Res.string.time_entry_seconds), (totalSec % 60).toString().padStart(2, '0'), stringResource(Res.string.time_entry_seconds_value, totalSec % 60),
            stringResource(Res.string.time_entry_seconds_up), stringResource(Res.string.time_entry_seconds_down), stringResource(Res.string.time_entry_seconds_say),
            onUp = { change(TimeEntry.secondsUp(now, range)) }, onDown = { change(TimeEntry.secondsDown(now, range)) },
            upEnabled = totalSec < range.last, downEnabled = totalSec > range.first,
            onTyped = { change(TimeEntry.typedSeconds(now, it, range)) },
        )
    }
}

@Composable
private fun Group(
    caption: String, shown: String, valueText: String, upText: String, downText: String, sayText: String,
    onUp: () -> Unit, onDown: () -> Unit, upEnabled: Boolean, downEnabled: Boolean, onTyped: (Int) -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NumberBox(shown, valueText, sayText, onTyped)
        Txt(caption, 12, color = Palette.mute, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RepeatButton("−", downText, downEnabled, onDown)
            RepeatButton("+", upText, upEnabled, onUp)
        }
    }
}

/** The big number; a tap turns it into a field for two digits. [shown] is what it says, [valueText] what a screen reader says ("Minuten, 7"). */
@Composable
private fun NumberBox(shown: String, valueText: String, sayText: String, onTyped: (Int) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val box = Modifier.heightIn(min = 64.dp).widthIn(min = 84.dp).clip(shape).background(Palette.field).border(2.dp, if (editing) Palette.ink else Palette.fieldBorder, shape)
    if (!editing) {
        Box(
            box.pointerInput(Unit) { detectTapGestures { editing = true } }
                .semantics(mergeDescendants = true) { contentDescription = valueText; role = Role.Button; onClick(sayText) { editing = true; true } },
            contentAlignment = Alignment.Center,
        ) { Txt(shown, 36, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), FontWeight.Bold, maxLines = 1) }
    } else {
        var text by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        val manager = LocalFocusManager.current
        var wasFocused by remember { mutableStateOf(false) }
        fun commit() {
            if (!editing) return
            editing = false
            text.toIntOrNull()?.let(onTyped)
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Box(box, contentAlignment = Alignment.Center) {
            BasicTextField(
                text, { v -> text = v.filter(Char::isDigit).take(2) },
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp).widthIn(min = 64.dp).focusRequester(focus).onFocusChanged { f -> if (f.isFocused) wasFocused = true else if (wasFocused) commit() }
                    .semantics { contentDescription = sayText },
                textStyle = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Palette.ink, textAlign = TextAlign.Center, fontFamily = LocalFont.current),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit(); manager.clearFocus() }),
            )
        }
    }
}

/** A round button of 48 dp: a tap steps once, held it repeats and speeds up (the first repeat after 0,45 s, then ever faster down to 12 steps a second). */
@Composable
private fun RepeatButton(label: String, description: String, enabled: Boolean, onStep: () -> Unit) {
    val step by rememberUpdatedState(onStep)
    val on by rememberUpdatedState(enabled)
    val scope = rememberCoroutineScope()
    Box(
        Modifier.size(48.dp).clip(CircleShape).border(2.dp, if (enabled) Palette.ink else Palette.fieldBorder, CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    if (on) step()
                    val job = scope.launch {
                        delay(450)
                        var n = 0
                        while (on) { step(); delay((160L - n * 12L).coerceAtLeast(80L)); n++ }
                    }
                    tryAwaitRelease()
                    job.cancel()
                })
            }
            .semantics { contentDescription = description; role = Role.Button; onClick(description) { if (on) step(); true } },
        contentAlignment = Alignment.Center,
    ) {
        // drawn, not typed: the sign keeps its size when the text of the system is large
        val c = if (enabled) Palette.ink else Palette.mute
        androidx.compose.foundation.Canvas(Modifier.size(20.dp).clearAndSetSemantics { }) {
            val w = size.width; val t = 3.dp.toPx()
            drawLine(c, androidx.compose.ui.geometry.Offset(w * .1f, w / 2), androidx.compose.ui.geometry.Offset(w * .9f, w / 2), t, androidx.compose.ui.graphics.StrokeCap.Round)
            if (label == "+") drawLine(c, androidx.compose.ui.geometry.Offset(w / 2, w * .1f), androidx.compose.ui.geometry.Offset(w / 2, w * .9f), t, androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}
