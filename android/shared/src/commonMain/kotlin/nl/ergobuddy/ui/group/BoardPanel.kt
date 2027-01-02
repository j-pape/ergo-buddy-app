package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.counted
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.group.BoardRower
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.game.GameText
import nl.ergobuddy.ui.race.RaceBoatColours
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** One line of the standing of a live game: the place, the rower and what the game shows after the name ([valueText]). */
internal class BoardLine(val place: Int, val rower: BoardRower, val valueText: String)

/** A line of the shown standing: a rower, or [hidden] rowers that are left out ("· · · 4 anderen"). */
internal class BoardShown(val line: BoardLine?, val hidden: Int = 0)

/** Places by [better] first (a lower [key] is better), the same key the same place; the own line always goes with it. */
internal fun boardLines(rowers: List<BoardRower>, key: (BoardRower) -> Long, valueText: (BoardRower) -> String): List<BoardLine> {
    val sorted = rowers.filter { !it.gone || it.you }.sortedWith(compareBy<BoardRower> { key(it) }.thenBy { it.name })
    val out = ArrayList<BoardLine>(sorted.size)
    var place = 0
    var previous: Long? = null
    for ((i, r) in sorted.withIndex()) {
        val k = key(r)
        if (previous == null || k != previous) place = i + 1
        previous = k
        out += BoardLine(place, r, valueText(r))
    }
    return out
}

/** With more than [all] rowers: the top three, the own place with its neighbours and a line for the others (as in the design of 20 rowers). */
internal fun shownBoard(lines: List<BoardLine>, all: Int = 6): List<BoardShown> {
    if (lines.size <= all) return lines.map { BoardShown(it) }
    val mine = lines.indexOfFirst { it.rower.you }.coerceAtLeast(0)
    val keep = (listOf(0, 1, 2) + listOf(mine - 1, mine, mine + 1)).filter { it in lines.indices }.distinct().sorted()
    val out = ArrayList<BoardShown>()
    var last = -1
    for (i in keep) {
        if (i > last + 1) out += BoardShown(null, i - last - 1)
        out += BoardShown(lines[i])
        last = i
    }
    if (last < lines.lastIndex) out += BoardShown(null, lines.lastIndex - last)
    return out
}

internal fun colourOf(rower: BoardRower): Color = RaceBoatColours[(rower.colour ?: 0).mod(RaceBoatColours.size)]

/** The rows of a standing: place, coloured initials, name, the value; the own row in yellow, rowers who are out pale. */
@Composable
internal fun BoardRows(shown: List<BoardShown>, s: Float, gap: Float = 3f) {
    Column(verticalArrangement = Arrangement.spacedBy((gap * s).dp)) {
        for (item in shown) {
            val line = item.line
            if (line == null) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { GameText(counted(item.hidden, Res.string.board_others_one, Res.string.board_others, item.hidden), 12f, s, color = Palette.mute) }
                continue
            }
            val r = line.rower
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape((12 * s).dp)).background(if (r.you) Palette.accent else Color(0xFFFBF6EE)).padding(horizontal = (6 * s).dp, vertical = (2 * s).dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp),
            ) {
                Box(Modifier.width((16 * s).dp)) { GameText("${line.place}", 13f, s, weight = FontWeight.Bold) }
                Box(Modifier.size((22 * s).dp).clip(CircleShape).background(if (r.you) Palette.ink else colourOf(r)), contentAlignment = Alignment.Center) {
                    GameText(if (r.you) stringResource(Res.string.race_you) else r.letters.orEmpty(), 9f, s, weight = FontWeight.Bold, color = if (r.you) Color.White else Palette.ink)
                }
                Box(Modifier.weight(1f)) { GameText(if (r.you) stringResource(Res.string.race_you) else r.name, 15f, s, weight = FontWeight.Bold, color = if (r.out) Palette.mute else Palette.ink) }
                GameText(line.valueText, 15f, s, weight = FontWeight.Bold, color = if (r.out) Palette.mute else Palette.ink)
            }
        }
    }
}
