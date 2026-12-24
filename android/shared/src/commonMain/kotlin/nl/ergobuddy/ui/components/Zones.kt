package nl.ergobuddy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.PowerZones
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

val hrZoneNames: List<StringResource> = listOf(Res.string.zone_hr_1, Res.string.zone_hr_2, Res.string.zone_hr_3, Res.string.zone_hr_4, Res.string.zone_hr_5)
val powerZoneNames: List<StringResource> = listOf(Res.string.zone_pw_1, Res.string.zone_pw_2, Res.string.zone_pw_3, Res.string.zone_pw_4, Res.string.zone_pw_5, Res.string.zone_pw_6)

/** `< 110 bpm`, `111–129 bpm`, `> 167 bpm`: the range of a heart rate zone as the designs print it (upper bound = lower bound of the next zone). */
fun hrRangeText(zones: HeartRateZones, zone: Int): String {
    val lo = zones.lowerBound(zone)
    val hi = zones.upperBound(zone)
    return when {
        hi == null -> "> $lo bpm"
        zone == 1 -> "< $hi bpm"
        else -> "$lo–$hi bpm"
    }
}

fun powerRangeText(zones: PowerZones, zone: Int): String {
    val lo = zones.lowerBound(zone)
    val hi = zones.upperBound(zone)
    return when {
        hi == null -> "> $lo W"
        zone == 1 -> "< $hi W"
        else -> "$lo–$hi W"
    }
}

/** Split range of a power zone: `2:27–2:13` (slow to fast), with open ends given by the caller's texts. */
@Composable
fun splitRangeText(zones: PowerZones, zone: Int, slowerText: @Composable (String) -> String, fasterText: @Composable (String) -> String): String {
    val r = zones.splitRange(zone)
    val fast = r.fastestSec?.let { formatClock(it) }
    val slow = r.slowestSec?.let { formatClock(it) }
    return when {
        slow == null && fast != null -> slowerText(fast)
        fast == null && slow != null -> fasterText(slow)
        fast != null && slow != null -> "$slow–$fast"
        else -> ""
    }
}

/** The vertical colour bar of the heart rate zones with the bounds beside it (the live "thermometer" of the onboarding). */
@Composable
fun ZoneThermometer(zones: HeartRateZones, modifier: Modifier = Modifier, segmentHeight: androidx.compose.ui.unit.Dp = 44.dp) {
    val bounds = listOf(zones.maxHr) + zones.lowerBounds.reversed()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(34.dp).height(segmentHeight * 5 + 16.dp), horizontalAlignment = Alignment.End) {
            // label k sits at the top of segment k (max at the very top)
            for ((k, b) in bounds.withIndex()) {
                Box(Modifier.height(if (k == 0) segmentHeight else segmentHeight), contentAlignment = Alignment.TopEnd) {
                    Txt(b.toString(), if (k == 0) 12 else 11, weight = if (k == 0) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal, color = if (k == 0) Palette.ink else Palette.mute)
                }
            }
        }
        Column(Modifier.width(26.dp).clip(RoundedCornerShape(13.dp)).border(2.dp, Palette.ink, RoundedCornerShape(13.dp))) {
            for (z in 5 downTo 1) Box(Modifier.fillMaxWidth().height(segmentHeight).background(Palette.zones[z - 1]))
        }
    }
}

/** Thin horizontal strip with the zone colours (width of a zone follows [weights]). */
@Composable
fun ZoneStrip(weights: List<Float>, colors: List<androidx.compose.ui.graphics.Color>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(14.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        weights.forEachIndexed { i, w -> Box(Modifier.weight(w).height(14.dp).background(colors[i])) }
    }
}

@Composable
fun zoneName(names: List<StringResource>, zone: Int): String = stringResource(names[zone - 1])
