package nl.ergobuddy.ui.settings

import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.ui.components.PowerDisplayPicker
import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.powerLabel
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.roundHalfUpInt
import nl.ergobuddy.core.profile.ActiveHrMethod
import nl.ergobuddy.core.profile.HrZoneMethod
import nl.ergobuddy.core.profile.activeHrMethod
import nl.ergobuddy.core.profile.PowerZones
import nl.ergobuddy.core.profile.ProfileInput
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.effectiveFtp
import nl.ergobuddy.core.profile.effectiveMaxHr
import nl.ergobuddy.core.profile.heartRateZones
import nl.ergobuddy.core.profile.powerZones
import nl.ergobuddy.core.workout.HeartRateZones
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

private sealed interface ZoneEdit {
    data class Hr(val zone: Int) : ZoneEdit
    data class Power(val zone: Int) : ZoneEdit
}

/** Percentage of a heart rate bound (of the maximum, or of the heart rate reserve with Karvonen). */
internal fun hrBoundPct(bound: Int, max: Int, rest: Int): Int = roundHalfUpInt((bound - rest) * 100.0 / (max - rest))

/**
 * The percentage typed for heart rate zone [zone] (2..5) when acceptable: a whole number whose bound lies strictly between the neighbouring bounds
 * ([bounds] are the current lower bounds of zones 2 to 5) and below 100 %; null otherwise.
 */
internal fun validHrPct(text: String, zone: Int, bounds: List<Int>, max: Int, rest: Int): Int? {
    val pct = ProfileInput.int(text)?.takeIf { it in 1..99 } ?: return null
    val bound = hrBoundFromPct(pct, max, rest)
    val below = if (zone == 2) 0 else bounds[zone - 3]
    val above = if (zone == 5) Int.MAX_VALUE else bounds[zone - 1]
    return pct.takeIf { bound > below && bound < above }
}

internal fun hrBoundFromPct(pct: Int, max: Int, rest: Int): Int = roundHalfUpInt(rest + (max - rest) * pct / 100.0)

/**
 * Zones (15): heart rate zones (percent of max or Karvonen) and power zones (percent of FTP or own bounds). Tap a percentage to change that bound;
 * a bound must stay between its neighbours. "Terug naar standaard" removes every custom value.
 */
@Composable
fun ZonesPage(
    profile: UserProfile,
    currentYear: Int,
    landscape: Boolean,
    onSave: ((UserProfile) -> UserProfile) -> Unit,
    onBack: () -> Unit,
) {
    var edit by remember { mutableStateOf<ZoneEdit?>(null) }
    var needRest by remember { mutableStateOf(false) }
    val max = profile.effectiveMaxHr(currentYear).value
    val hr = profile.heartRateZones(currentYear)
    val karvonen = profile.hrZoneMethod == HrZoneMethod.KARVONEN && profile.restHr != null && profile.hrZoneBounds == null
    val rest = if (profile.hrZoneMethod == HrZoneMethod.KARVONEN) profile.restHr ?: 0 else 0
    val ftp = profile.effectiveFtp()
    val pw = profile.powerZones()
    val customPower = profile.powerZoneBoundsPct != null

    PageBody {
        PageHeader(stringResource(Res.string.set_zones), stringResource(Res.string.set_zones_sub), landscape, stringResource(Res.string.nav_settings), onBack, action = {
            PillButton(stringResource(Res.string.zones_reset), { onSave { it.copy(hrZoneMethod = HrZoneMethod.KARVONEN, hrZoneBounds = null, powerZoneBoundsPct = null) }; needRest = false }, style = ButtonStyle.OUTLINE, height = 40.dp)
        })
        TwoPane(landscape, left = {
            Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                Txt(stringResource(Res.string.zones_hr), 18, weight = FontWeight.Bold)
                SegmentedControl(
                    listOf(stringResource(Res.string.zones_pct_max), stringResource(Res.string.zones_karvonen)), if (profile.hrZoneMethod == HrZoneMethod.KARVONEN) 1 else 0,
                    { i ->
                        if (i == 1 && profile.restHr == null) needRest = true
                        else { needRest = false; onSave { it.copy(hrZoneMethod = if (i == 1) HrZoneMethod.KARVONEN else HrZoneMethod.PERCENT_MAX, hrZoneBounds = null) } }
                    },
                    Modifier.padding(top = 10.dp),
                )
                Txt(
                    stringResource(
                        when (profile.activeHrMethod()) {
                            ActiveHrMethod.OWN_BOUNDS -> Res.string.zones_active_own
                            ActiveHrMethod.KARVONEN -> Res.string.zones_active_karvonen
                            ActiveHrMethod.PERCENT_MAX -> if (profile.hrZoneMethod == HrZoneMethod.KARVONEN) Res.string.zones_active_pct_no_rest else Res.string.zones_active_pct
                        },
                    ),
                    13, Modifier.padding(top = 8.dp), color = Palette.ink, weight = FontWeight.Medium,
                )
                if (needRest) Txt(stringResource(Res.string.zones_need_rest), 12, Modifier.padding(top = 6.dp), color = Palette.high)
                ZoneStrip(List(5) { 1f }, Palette.zones, Modifier.padding(vertical = 12.dp))
                for (z in 1..5) {
                    ZoneLine(z, Palette.zones[z - 1], zoneName(hrZoneNames, z), if (z == 1) null else "${hrBoundPct(hr.lowerBound(z), max, rest)}%", hrRangeText(hr, z), null) { edit = ZoneEdit.Hr(z) }
                }
            }
        }, right = {
            Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Txt(stringResource(Res.string.zones_power), 18, weight = FontWeight.Bold)
                    Spacer1()
                    if (ftp.estimated) Badge(stringResource(Res.string.zones_ftp_estimated, powerLabel(ftp.value, LocalPowerDisplay.current.display)), bg = Palette.warn, fg = Palette.ink)
                }
                SegmentedControl(
                    listOf(stringResource(Res.string.zones_pct_ftp), stringResource(Res.string.zones_own)), if (customPower) 1 else 0,
                    { i -> onSave { it.copy(powerZoneBoundsPct = if (i == 1) (it.powerZoneBoundsPct ?: PowerZones.DEFAULT_PERCENTS) else null) } },
                    Modifier.padding(top = 10.dp),
                )
                PowerDisplayPicker(Modifier.padding(top = 12.dp))
                ZoneStrip(listOf(1.5f, 1f, 1f, 1f, 1f, 1f), Palette.zones6, Modifier.padding(vertical = 12.dp))
                val display = LocalPowerDisplay.current.display
                for (z in 1..6) {
                    val watts = powerRangeText(pw, z)
                    val split = splitRangeText(pw, z, { stringResource(Res.string.zone_and_slower, it) }, { stringResource(Res.string.zone_faster_than, it) })
                    // the unit that is chosen first and big, the other one under it
                    ZoneLine(
                        z, Palette.zones6[z - 1], zoneName(powerZoneNames, z), if (z == 1) null else "${pw.boundaryPercents[z - 2]}%",
                        if (display == PowerDisplay.SPLIT) split.replace("–", " – ") else watts, if (display == PowerDisplay.SPLIT) watts else split, // spaces around the dash: on a narrow screen the range wraps at the dash instead of inside a time
                    ) { edit = ZoneEdit.Power(z) }
                }
                Muted(stringResource(Res.string.zones_split_note), Modifier.padding(top = 6.dp), size = 11)
            }
        })
    }

    when (val e = edit) {
        null -> Unit
        is ZoneEdit.Hr -> {
            val bounds = hr.lowerBounds
            val lo = if (e.zone == 2) 1 else hrBoundPct(bounds[e.zone - 3], max, rest) + 1
            val hi = if (e.zone == 5) 99 else hrBoundPct(bounds[e.zone - 1], max, rest) - 1
            EditValueDialog(
                zoneName(hrZoneNames, e.zone), "${hrBoundPct(bounds[e.zone - 2], max, rest)}", { edit = null },
                { v ->
                    validHrPct(v, e.zone, bounds, max, rest)?.let { pct ->
                        val nb = bounds.toMutableList().also { it[e.zone - 2] = hrBoundFromPct(pct, max, rest) }
                        onSave { it.copy(hrZoneBounds = nb, hrZoneMethod = it.hrZoneMethod) }
                    }
                    edit = null
                },
                unit = if (rest > 0) "% reserve" else "% max.",
                validate = { v -> if (validHrPct(v, e.zone, bounds, max, rest) != null) null else stringResource(Res.string.err_between, lo, hi) },
            )
        }
        is ZoneEdit.Power -> {
            val p = pw.boundaryPercents
            val lo = if (e.zone == 2) 10 else p[e.zone - 3] + 1
            val hi = if (e.zone == 6) 300 else p[e.zone - 1] - 1
            EditValueDialog(
                zoneName(powerZoneNames, e.zone), "${p[e.zone - 2]}", { edit = null },
                { v -> ProfileInput.inRange(v, lo..hi)?.let { pct -> val np = p.toMutableList().also { it[e.zone - 2] = pct }; onSave { it.copy(powerZoneBoundsPct = np) } }; edit = null },
                unit = "% FTP",
                validate = { v -> if (ProfileInput.inRange(v, lo..hi) != null) null else stringResource(Res.string.err_between, lo, hi) },
            )
        }
    }
}

@Composable
private fun ZoneLine(zone: Int, color: androidx.compose.ui.graphics.Color, name: String, pct: String?, range: String, split: String?, onEdit: () -> Unit) {
    // the range and the split time are stacked on the right, so a narrow phone never cuts one of them off
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ZoneChip("Z$zone", color)
        // name, range and split time sit under each other; the editable percentage keeps its natural width on the right
        Column(Modifier.weight(1f)) {
            Txt(name, 14, Modifier, FontWeight.Bold, maxLines = 2)
            Txt(range, 13, color = Palette.subtle)
            if (split != null) Txt(split, 11, color = Palette.subtle)
        }
        if (pct != null) EditPill(pct, onEdit)
    }
}

@Composable private fun Spacer(m: Modifier) = androidx.compose.foundation.layout.Spacer(m)
