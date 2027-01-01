package nl.ergobuddy.ui.knockout

import nl.ergobuddy.ui.components.counted
import nl.ergobuddy.ui.components.ordinal
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import nl.ergobuddy.ui.game.WaterSprites
import nl.ergobuddy.core.knockout.KnockoutRules
import nl.ergobuddy.core.knockout.KnockoutRun
import nl.ergobuddy.core.knockout.KnockoutView
import nl.ergobuddy.core.knockout.Racer
import nl.ergobuddy.core.knockout.SoloKnockoutField
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.game.frame.GameBuild
import nl.ergobuddy.ui.game.frame.SceneInput
import nl.ergobuddy.ui.race.RaceBoatColours
import nl.ergobuddy.ui.race.RowerPainter
import nl.ergobuddy.ui.race.drawRower
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** What the Race page has picked for an Afvalrace; it stays for the next time. */
internal object KnockoutChoice {
    var on by mutableStateOf(false)
    var watts by mutableStateOf(false)
}

/** How a rower is shown in a lane. */
internal data class LaneWho(val name: String, val letters: String, val colour: Int, val you: Boolean)

/** Alone against the app; [ftp] is what the app's rowers are measured against when the race counts in watts. */
internal fun soloKnockoutBuild(ftp: Int): GameBuild = GameBuild(
    tile = { KnockoutTile(it, KnockoutChoice.watts) },
    create = { KnockoutRun(SoloKnockoutField { if (KnockoutChoice.watts) ftp else null }, KnockoutChoice.watts, solo = true) },
    intro = { KnockoutRules() },
    scene = { input ->
        // the names of the app's rowers: one list, to be agreed with the owner
        val names = stringResource(Res.string.ko_app_names).split(",")
        val you = stringResource(Res.string.race_you)
        KnockoutScene(input, KnockoutChoice.watts) { id ->
            if (id == "you") LaneWho(you, you, 0, true)
            else {
                val n = id.removePrefix("app").toInt()
                val name = names[n % names.size]
                LaneWho(name, name.take(2).uppercase(), n + 1, false)
            }
        }
    },
)

/** The third tile: what counts in this race, large; split and watts small. */
@Composable
internal fun KnockoutTile(input: SceneInput, watts: Boolean) {
    val run = input.run as KnockoutRun
    val s = input.s
    val ui = input.ui
    GameText(stringResource(Res.string.ko_effort), 13f, s, weight = FontWeight.Bold, color = Palette.mute)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
            GameText(run.view.ownValue.toString(), 44f, s, weight = FontWeight.Bold)
            val split = ui.splitSec?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" } ?: "–"
            // the unit that counts, with split (and watts) under it, small: side by side they do not fit
            Column(Modifier.padding(bottom = (6 * s).dp)) {
                GameText(if (watts) "W" else "% FTP", 14f, s, weight = FontWeight.Bold)
                GameText(if (watts) split else "$split · ${ui.watts ?: "–"} W", 11f, s, weight = FontWeight.Bold, color = Palette.mute)
            }
        }
    }
}

/** The two ways of counting, for the Race page. */
@Composable
internal fun KnockoutSetup() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Muted(stringResource(Res.string.ko_count_in), size = 12)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Measure(stringResource(Res.string.ko_ftp), stringResource(Res.string.ko_ftp_sub), !KnockoutChoice.watts, Modifier.weight(1f)) { KnockoutChoice.watts = false }
            Measure(stringResource(Res.string.ko_watt), stringResource(Res.string.ko_watt_sub), KnockoutChoice.watts, Modifier.weight(1f)) { KnockoutChoice.watts = true }
        }
        Card(radius = 22.dp) { KnockoutRules() }
    }
}

@Composable
private fun Measure(title: String, sub: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).border(if (selected) 2.dp else 1.dp, if (selected) Palette.ink else Palette.mute, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(12.dp),
    ) {
        Txt(title, 15, weight = FontWeight.Bold)
        Muted(sub, size = 12)
    }
}

@Composable
private fun KnockoutRules() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Txt(stringResource(Res.string.ko_how), 15, weight = FontWeight.Bold)
        Txt(stringResource(Res.string.ko_how_text), 14)
    }
}

/** Up to this many rowers everybody has a lane. */
private const val LANES = 7

/** How long somebody who just fell takes to go under. */
private const val SINK_MS = 6_000L

/** A row of the screen: a rower's lane, or how many are left out at that place. */
internal sealed interface LaneRow {
    data class Lane(val racer: Racer) : LaneRow
    data class Others(val count: Int) : LaneRow
}

/**
 * The rows: up to [LANES] rowers all of them, those still in from high to low, then who fell, latest first. With more: the leader, this rower with
 * the neighbours and the two at the bottom of who are still in, and between them how many are left out; who fell only when it is this rower or
 * [sinking] now. Everybody else is a dot under the lanes.
 */
internal fun laneRows(view: KnockoutView, own: (Racer) -> Boolean, sinking: Set<String>): List<LaneRow> {
    val fallen = view.falls.map { it.id }
    val byId = view.racers.associateBy { it.id }
    val alive = view.racers.filter { it.id !in fallen }.sortedWith(compareByDescending<Racer> { it.value }.thenBy { it.id })
    val gone = fallen.asReversed().mapNotNull { byId[it] }
    if (view.racers.size <= LANES) return (alive + gone).map { LaneRow.Lane(it) }
    val at = alive.indexOfFirst(own)
    val keep = (listOf(0, alive.size - 2, alive.size - 1) + if (at < 0) emptyList() else listOf(at - 1, at, at + 1))
        .filter { it in alive.indices }.distinct().sorted()
    val rows = ArrayList<LaneRow>()
    var last = -1
    for (i in keep) {
        if (i > last + 1) rows += LaneRow.Others(i - last - 1)
        rows += LaneRow.Lane(alive[i])
        last = i
    }
    rows += gone.filter { own(it) || it.id in sinking }.map { LaneRow.Lane(it) }
    return rows
}

/** Lanes with the little rower of the logo: further to the right with more effort, the line under which you fall, and the clock of the minute. */
@Composable
internal fun KnockoutScene(input: SceneInput, watts: Boolean, who: (String) -> LaneWho) {
    val run = input.run as KnockoutRun
    var frame by remember { mutableLongStateOf(0L) }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) androidx.compose.runtime.withFrameNanos { frame = it } }
    val time = frame
    val view = run.view
    val s = input.s
    val elapsed = input.elapsedMs()
    val fallen = view.falls.associateBy { it.id }
    fun sunkFor(fall: nl.ergobuddy.core.knockout.Fall) = elapsed - fall.minute * KnockoutRules.MINUTE_MS - KnockoutRules.SETTLE_MS
    val sinking = view.falls.filter { sunkFor(it) in 0 until SINK_MS }.map { it.id }.toSet()
    val rows = laneRows(view, { who(it.id).you }, sinking)
    val many = view.racers.size > LANES
    val alive = view.racers.filter { it.id !in fallen }
    val values = alive.map { it.value }
    val low = (values.minOrNull() ?: 0) - if (watts) 30 else 15
    val high = (values.maxOrNull() ?: 100) + if (watts) 30 else 15
    fun place(value: Int): Float = ((value - low).toFloat() / (high - low).coerceAtLeast(1)).coerceIn(0f, 1f)
    // the line lies between the lowest who stays and the highest who falls at the end of this minute
    val falling = KnockoutRules.fallsPerMinute(view.racers.size).getOrNull(view.minute - 1) ?: 1
    val sorted = values.sorted()
    val line = if (!view.finale && sorted.size > falling) place((sorted[falling - 1] + sorted[falling]) / 2) else null
    val painter = remember { RowerPainter() }
    val water = remember { WaterSprites() }
    val own = view.racers.firstOrNull { who(it.id).you }
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.bg).padding(input.insets)) {
        val width = maxWidth.value
        // the lanes start under the time left, which the frame draws top right
        val top = 96f * s
        val from = 130f * s
        val span = width - from - 70f * s
        val laneH = (if (many) 28f else 36f) * s
        val gapH = 18f * s
        val space = 3f * s
        Column(Modifier.offset((14 * s).dp, (6 * s).dp)) {
            GameText(stringResource(Res.string.ko_minute, view.minute), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
            val left = ((view.leftMs + 999) / 1000).toInt()
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                GameText(
                    stringResource(
                        when {
                            view.finale -> Res.string.ko_final
                            sinking.isNotEmpty() -> Res.string.ko_new_minute
                            falling == 2 -> Res.string.ko_until_two_fall
                            else -> Res.string.ko_until_fall
                        },
                    ), 16f, s, color = Palette.mute,
                )
            }
        }
        // with many rowers: where you stand, at the top right
        if (many && !view.over && view.place == null && own != null) Column(Modifier.align(Alignment.TopEnd).padding(top = (8 * s).dp, end = (14 * s).dp), horizontalAlignment = Alignment.End) {
            val at = alive.sortedByDescending { it.value }.indexOfFirst { it.id == own.id } + 1
            GameText(stringResource(Res.string.ko_where_stand, ordinal(at), alive.size), 14f, s, weight = FontWeight.Bold)
            if (!view.finale) GameText(if (falling == 1) stringResource(Res.string.ko_bottom_one_falls) else stringResource(Res.string.ko_bottom_fall, falling), 12f, s, weight = FontWeight.Bold, color = Color(0xFFB32D1A))
        }
        var y = top
        var lane = 0
        for (row in rows) when (row) {
            is LaneRow.Others -> {
                Box(Modifier.offset((14 * s).dp, y.dp).width((width - 28 * s).dp).height(gapH.dp), contentAlignment = Alignment.Center) {
                    GameText(counted(row.count, Res.string.ko_others_one, Res.string.ko_others, row.count), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
                }
                y += gapH + space
            }
            is LaneRow.Lane -> {
                val racer = row.racer
                val w = who(racer.id)
                val fall = fallen[racer.id]
                val lowest = fall == null && !view.finale && racer.id == view.lowest
                val tint = if (fall != null) Color(0xFFF2E8D6) else if (lowest) Color(0xFFFFE1DC) else Color(0xFFE2F0FF)
                val sunk = fall?.let { sunkFor(it) }
                val index = lane++
                Box(
                    Modifier.offset((14 * s).dp, y.dp).width((width - 28 * s).dp).height(laneH.dp).clip(RoundedCornerShape(50))
                        .background(tint).border((if (w.you) 2.5f * s else 0.5f).dp, if (w.you) Palette.ink else tint, RoundedCornerShape(50)),
                ) {
                    Row(Modifier.align(Alignment.CenterStart).padding(start = (6 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        Box(Modifier.size((22 * s).dp).clip(CircleShape).background(if (w.you) Palette.ink else RaceBoatColours[w.colour.mod(RaceBoatColours.size)]), contentAlignment = Alignment.Center) {
                            GameText(w.letters, 9f, s, weight = FontWeight.Bold, color = if (w.you) Color.White else Palette.ink)
                        }
                        GameText(w.name, 14f, s, weight = FontWeight.Bold)
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        val x = (from - 14 * s + place(racer.value) * span) * density
                        val rate = if (fall != null || racer.value <= 0) 0f else 24f
                        val phase = (time / 1_000_000_000.0 * rate / 60 + index * 0.17).mod(1.0).toFloat()
                        val figure = 52 * s * density
                        val going = sunk != null && sunk in 0 until SINK_MS
                        // whoever just fell goes under slowly, the duck beside them
                        val p = if (going) (sunk!!.toFloat() / SINK_MS).coerceIn(0f, 1f) else 0f
                        rotate(if (going && !input.reduced) 10f * p else 0f, Offset(x, size.height / 2)) {
                            translate(top = p * size.height * 0.3f) {
                                drawRower(painter, x, size.height / 2, figure, phase, rate, tint, RaceBoatColours[w.colour.mod(RaceBoatColours.size)], w.you, fall != null && !going)
                            }
                        }
                        if (going) {
                            val clock = if (input.reduced) 0L else time / 1_000_000
                            water.water(this, x - figure * .55f, size.height * .42f, figure * 1.1f, size.height * .5f, clock, rise = 0.35f + 0.65f * p, bubbles = !input.reduced)
                            water.duck(this, x + figure * .95f, size.height * .5f, 18 * s * density, clock)
                        }
                    }
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = (10 * s).dp)) {
                        if (fall != null) GameText(stringResource(Res.string.ko_out_in, fall.minute), 11f, s, color = Palette.mute)
                        else GameText(racer.value.toString() + if (watts) " W" else "%", 15f, s, weight = FontWeight.Bold)
                    }
                }
                y += laneH + space
            }
        }
        // who has no lane of their own stays in sight as a dot, at their place on the same scale
        val shown = rows.mapNotNull { (it as? LaneRow.Lane)?.racer?.id }.toSet()
        val hidden = view.racers.filter { it.id !in shown }
        val dotsTop = y
        if (hidden.isNotEmpty()) {
            Box(Modifier.offset((14 * s).dp, dotsTop.dp).width((width - 28 * s).dp).height((20 * s).dp).clip(RoundedCornerShape(50)).background(Color(0xFFE2F0FF)))
            Canvas(Modifier.offset(0.dp, dotsTop.dp).size(maxWidth, (20 * s).dp)) {
                var out = 0
                for (racer in hidden) {
                    val gone = racer.id in fallen
                    // who fell already lie together at the start of the lane
                    val x = (if (gone) (30f + 8f * out++) * s else from + place(racer.value) * span) * density
                    drawCircle(RaceBoatColours[who(racer.id).colour.mod(RaceBoatColours.size)].copy(alpha = if (gone) .35f else 1f), 4f * s * density, Offset(x, size.height / 2))
                }
            }
            Box(Modifier.offset((18 * s).dp, (dotsTop + 21 * s).dp)) { GameText(stringResource(Res.string.ko_others_as_dots), 10f, s, color = Palette.mute) }
        }
        if (line != null && !view.over) {
            val x = from + line * span
            Canvas(Modifier.offset(x.dp, (top - 4 * s).dp).size((3 * s).dp, (dotsTop - top + 4 * s).coerceAtLeast(0f).dp)) {
                drawLine(Color(0xFFE8472F), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 3 * s * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * s * density, 6 * s * density)))
            }
            Box(Modifier.offset((x - 60 * s).dp, (top - 15 * s).dp)) { GameText(stringResource(Res.string.ko_under_line), 10f, s, weight = FontWeight.Bold, color = Color(0xFFB32D1A)) }
        }
        // one message at the bottom, the most urgent
        val sunkLast = view.falls.lastOrNull { it.id in sinking }
        val message: Triple<String, Color, Color>? = when {
            view.over -> null
            view.place != null -> Triple(stringResource(Res.string.ko_you_out, ordinal(view.place!!)), Color(0xFFEFE6D5), Palette.ink)
            sunkLast != null -> Triple(stringResource(Res.string.ko_sinks, who(sunkLast.id).name, alive.size), Color(0xFFFFF0C2), Color(0xFF7A5A00))
            own != null && !view.finale && view.lowest == own.id -> Triple(stringResource(Res.string.ko_bottom), Color(0xFFFFE1DC), Color(0xFF8A1F10))
            view.finale -> Triple(stringResource(Res.string.ko_final_note), Color.Transparent, Palette.mute)
            else -> null
        }
        if (message != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (6 * s).dp).clip(RoundedCornerShape(50)).background(message.second).padding(horizontal = (24 * s).dp, vertical = (7 * s).dp)) {
            GameText(message.first, 15f, s, weight = FontWeight.Bold, color = message.third)
        }
    }
}
