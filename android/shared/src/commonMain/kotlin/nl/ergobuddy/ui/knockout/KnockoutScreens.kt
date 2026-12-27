package nl.ergobuddy.ui.knockout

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
    create = { KnockoutRun(SoloKnockoutField { if (KnockoutChoice.watts) ftp else null }, KnockoutChoice.watts, solo = true) },
    intro = { KnockoutRules() },
    scene = { input ->
        KnockoutScene(input, KnockoutChoice.watts) { id ->
            if (id == "you") LaneWho("JIJ", "JIJ", 0, true)
            else { val n = id.removePrefix("app").toInt() + 1; LaneWho("App $n", "A$n", n, false) }
        }
    },
)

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

/** At most this many lanes; with more rowers the leader, this rower with the neighbours and the two at the bottom. */
private const val LANES = 7

/** The racers that get a lane, in the order of the screen: those still in from high to low, then those who fell, latest first. */
internal fun laneOrder(view: KnockoutView, own: (Racer) -> Boolean): List<Racer> {
    val fallen = view.falls.map { it.id }
    val byId = view.racers.associateBy { it.id }
    val alive = view.racers.filter { it.id !in fallen }.sortedWith(compareByDescending<Racer> { it.value }.thenBy { it.id })
    val all = alive + fallen.asReversed().mapNotNull { byId[it] }
    if (all.size <= LANES) return all
    val at = all.indexOfFirst(own).coerceAtLeast(0)
    val keep = listOf(0, at - 1, at, at + 1, alive.size - 2, alive.size - 1).filter { it in all.indices }.distinct().sorted()
    return keep.map { all[it] }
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
    val lanes = laneOrder(view) { who(it.id).you }
    val fallen = view.falls.associateBy { it.id }
    val alive = view.racers.filter { it.id !in fallen }
    val values = alive.map { it.value }
    val low = (values.minOrNull() ?: 0) - if (watts) 30 else 15
    val high = (values.maxOrNull() ?: 100) + if (watts) 30 else 15
    fun place(value: Int): Float = ((value - low).toFloat() / (high - low).coerceAtLeast(1)).coerceIn(0f, 1f)
    // the line lies between the lowest who stays and the highest who falls at the end of this minute
    val falling = KnockoutRules.fallsPerMinute(view.racers.size).getOrNull(view.minute - 1) ?: 1
    val sorted = values.sorted()
    val line = if (sorted.size > falling) place((sorted[falling - 1] + sorted[falling]) / 2) else null
    val painter = remember { RowerPainter() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.bg).padding(input.insets)) {
        val width = maxWidth.value
        val laneH = 36f * s
        val top = 76f * s
        val from = 130f * s
        val span = width - from - 70f * s
        Column(Modifier.offset((14 * s).dp, (6 * s).dp)) {
            GameText(stringResource(Res.string.ko_minute, view.minute), 12f, s, weight = FontWeight.Bold, color = Palette.mute)
            val left = ((view.leftMs + 999) / 1000).toInt()
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                GameText("${left / 60}:${(left % 60).toString().padStart(2, '0')}", 32f, s, weight = FontWeight.Bold, color = if (left <= 10) Palette.high else Palette.ink)
                GameText(stringResource(if (view.finale) Res.string.ko_final else Res.string.ko_until_fall), 16f, s, color = Palette.mute)
            }
        }
        for ((i, racer) in lanes.withIndex()) {
            val w = who(racer.id)
            val fall = fallen[racer.id]
            val lowest = fall == null && racer.id == view.lowest
            val water = if (fall != null) Color(0xFFF2E8D6) else if (lowest) Color(0xFFFFE1DC) else Color(0xFFE2F0FF)
            Box(
                Modifier.offset((14 * s).dp, (top + i * (laneH + 3 * s)).dp).width((width - 28 * s).dp).height(laneH.dp).clip(RoundedCornerShape(50))
                    .background(water).border((if (w.you) 2.5f * s else 0.5f).dp, if (w.you) Palette.ink else water, RoundedCornerShape(50)),
            ) {
                Row(Modifier.align(Alignment.CenterStart).padding(start = (6 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    Box(Modifier.size((24 * s).dp).clip(CircleShape).background(if (w.you) Palette.ink else RaceBoatColours[w.colour.mod(RaceBoatColours.size)]), contentAlignment = Alignment.Center) {
                        GameText(w.letters, 9f, s, weight = FontWeight.Bold, color = if (w.you) Color.White else Palette.ink)
                    }
                    GameText(w.name, 14f, s, weight = FontWeight.Bold)
                }
                Canvas(Modifier.fillMaxSize()) {
                    val x = (from - 14 * s + place(racer.value) * span) * density
                    val rate = if (fall != null || racer.value <= 0) 0f else 24f
                    val phase = (time / 1_000_000_000.0 * rate / 60 + i * 0.17).mod(1.0).toFloat()
                    drawRower(painter, x, size.height / 2, 52 * s * density, phase, rate, water, RaceBoatColours[w.colour.mod(RaceBoatColours.size)], w.you, fall != null)
                }
                Box(Modifier.align(Alignment.CenterEnd).padding(end = (10 * s).dp)) {
                    if (fall != null) GameText(stringResource(Res.string.ko_out_in, fall.minute), 11f, s, color = Palette.mute)
                    else GameText(racer.value.toString() + if (watts) " W" else "%", 15f, s, weight = FontWeight.Bold)
                }
            }
        }
        if (line != null && !view.over) {
            val x = from + line * span
            Canvas(Modifier.offset(x.dp, (top - 4 * s).dp).size((3 * s).dp, (lanes.size * (laneH + 3 * s)).dp)) {
                drawLine(Color(0xFFE8472F), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 3 * s * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * s * density, 6 * s * density)))
            }
            Box(Modifier.offset((x - 60 * s).dp, (top - 15 * s).dp)) { GameText(stringResource(Res.string.ko_under_line), 10f, s, weight = FontWeight.Bold, color = Color(0xFFB32D1A)) }
        }
        // who has no lane of their own stays in sight as a dot, at their place on the same scale
        val hidden = view.racers.filter { racer -> lanes.none { it.id == racer.id } }
        if (hidden.isNotEmpty()) Canvas(Modifier.offset(0.dp, (top + lanes.size * (laneH + 3 * s)).dp).size(maxWidth, (10 * s).dp)) {
            for (racer in hidden) {
                val out = racer.id in fallen
                val x = (from + (if (out) 0f else place(racer.value)) * span) * density
                drawCircle(if (out) Palette.mute.copy(alpha = .35f) else RaceBoatColours[who(racer.id).colour.mod(RaceBoatColours.size)], 3.5f * s * density, Offset(x, size.height / 2))
            }
        }
        // one message at the bottom, the most urgent
        val own = view.racers.firstOrNull { who(it.id).you }
        val last = view.falls.lastOrNull()
        val message = when {
            view.over -> null
            view.place != null -> stringResource(Res.string.ko_you_out, view.place!!)
            own != null && view.lowest == own.id -> stringResource(Res.string.ko_bottom)
            last != null && view.leftMs > KnockoutRules.MINUTE_MS - 8_000 -> stringResource(Res.string.ko_sinks, who(last.id).name, alive.size)
            view.racers.size > LANES && own != null -> {
                val at = alive.sortedByDescending { it.value }.indexOfFirst { it.id == own.id } + 1
                if (falling == 1) stringResource(Res.string.ko_where_one, at, alive.size) else stringResource(Res.string.ko_where, at, alive.size, falling)
            }
            else -> null
        }
        if (message != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (6 * s).dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFE1DC)).padding(horizontal = (24 * s).dp, vertical = (8 * s).dp)) {
            GameText(message, 16f, s, weight = FontWeight.Bold, color = Color(0xFF8A1F10))
        }
    }
}
