package nl.ergobuddy.ui.group

import nl.ergobuddy.ui.components.counted
import nl.ergobuddy.ui.components.ordinal
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.group.FinalResult
import nl.ergobuddy.core.group.FinalRow
import nl.ergobuddy.core.group.NoRank
import nl.ergobuddy.core.group.OwnBlock
import nl.ergobuddy.core.present.formatElapsed
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.ButtonStyle
import nl.ergobuddy.ui.components.Card
import nl.ergobuddy.ui.components.Muted
import nl.ergobuddy.ui.components.PillButton
import nl.ergobuddy.ui.components.Txt
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * The end of a group workout: the own place first, then everybody by the share of the time in their own target. Nobody's
 * watts or heart rate.
 *
 * @param result null while the last scores are still on their way
 */
@Composable
fun GroupResultScreen(
    result: FinalResult?, workoutName: String, durationMs: Long, blockNames: List<String>, ownName: String,
    onDone: () -> Unit, onOwnWorkout: () -> Unit,
    /** The question whether to keep this workout; draws nothing when there is nothing to ask. */
    keep: @Composable () -> Unit = {},
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.bg).windowInsetsPadding(nl.ergobuddy.ui.components.appInsets().safeDrawing)) {
        val landscape = maxWidth > maxHeight
        val me = result?.rows?.firstOrNull { it.you }
        val head: @Composable () -> Unit = {
            Head(result, me, stringResource(Res.string.grp_res_done_title, workoutName, formatElapsed(durationMs)), ownName, compact = landscape)
        }
        val list: @Composable () -> Unit = { result?.let { Everybody(it, compact = landscape) } }
        val blocks: @Composable () -> Unit = { result?.let { Blocks(it, blockNames, compact = landscape) } }
        val buttons: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(stringResource(Res.string.grp_res_done), onDone, Modifier.weight(1f), ButtonStyle.PRIMARY, height = if (landscape) 44.dp else 52.dp)
                PillButton(stringResource(Res.string.grp_res_own), onOwnWorkout, Modifier.weight(1f), ButtonStyle.OUTLINE, height = if (landscape) 44.dp else 52.dp)
            }
        }
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        head()
                        keep()
                        blocks()
                    }
                    buttons()
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { list() }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    head()
                    keep()
                    list()
                    blocks()
                }
                buttons()
            }
        }
    }
}

@Composable
private fun Head(result: FinalResult?, me: FinalRow?, title: String, ownName: String, compact: Boolean) {
    Card(Modifier.fillMaxWidth(), radius = 22.dp, padding = cardPadding(compact)) {
        Muted(title, size = 12)
        val rank = me?.rank
        val of = result?.rows?.count { it.rank != null } ?: 0
        // the last one, and somebody without a place, are not told a number in big letters
        val behind = rank == null || (of > 1 && rank == of)
        when {
            result == null -> Txt(stringResource(Res.string.grp_res_waiting), 24, Modifier.padding(top = 4.dp), weight = FontWeight.Bold)
            else -> {
                Txt(
                    if (behind) (if (ownName.isBlank()) stringResource(Res.string.grp_res_well_done) else stringResource(Res.string.grp_res_well_done_name, ownName.trim())) else stringResource(Res.string.grp_res_place, ordinal(rank!!), of),
                    if (compact) 22 else 30, Modifier.padding(top = 2.dp), weight = FontWeight.Bold,
                )
                Txt(
                    stringResource(if (behind) Res.string.grp_res_held_on else Res.string.grp_res_good), 17, weight = FontWeight.Bold,
                    color = Palette.good,
                )
                Row(Modifier.padding(top = if (compact) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    // lying down there is no room for the badge; the place is in the big line
                    if (rank != null && !compact) {
                        Box(Modifier.size(60.dp).clip(CircleShape).background(Palette.ink).border(4.dp, Palette.accent, CircleShape), contentAlignment = Alignment.Center) {
                            Txt(stringResource(Res.string.grp_res_badge, ordinal(rank)), 20, weight = FontWeight.Bold, color = Color.White)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        me?.percent?.let { Txt(stringResource(Res.string.grp_res_percent, it), 15, weight = FontWeight.Bold) }
                        Muted(
                            stringResource(
                                when (me?.noRank) {
                                    NoRank.NOT_ENOUGH_DATA -> Res.string.grp_res_no_data
                                    NoRank.JUST_JOINED -> Res.string.grp_res_too_late
                                    else -> Res.string.grp_res_watts
                                },
                            ),
                            size = 12,
                        )
                    }
                }
            }
        }
    }
}

private fun cardPadding(compact: Boolean) = if (compact) PaddingValues(horizontal = 14.dp, vertical = 10.dp) else PaddingValues(18.dp)

/** Up to this many work blocks each gets its own chip; with more (an interval series) only the strongest and the weakest are told. */
private const val CHIPS_UP_TO = 6

/** The own work blocks: the strongest one, or that every block went better than the one before. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Blocks(result: FinalResult, names: List<String>, compact: Boolean) {
    val own = result.ownBlocks
    if (own.isEmpty()) return
    // blocks with the same name ("Drempel", "Drempel") get a number, so that they can be told apart
    fun name(block: OwnBlock): String {
        val name = names.getOrNull(block.number - 1).orEmpty()
        val alike = own.filter { names.getOrNull(it.number - 1) == name }
        return if (alike.size > 1) "$name ${alike.indexOf(block) + 1}" else name
    }
    val won = own.count { it.won }
    val better = won == 0 && own.size >= 3 && own.zipWithNext().all { (a, b) -> b.percent >= a.percent } && own.last().percent > own.first().percent
    Card(Modifier.fillMaxWidth(), radius = 22.dp, padding = cardPadding(compact)) {
        val strongest = own.firstOrNull { it.number == result.strongestBlock }
        if (better) {
            Txt(stringResource(Res.string.grp_res_better), 16, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.grp_res_from_to, own.first().percent, name(own.first()), own.last().percent, name(own.last())), size = 12)
        } else if (strongest != null) {
            Txt(stringResource(Res.string.grp_res_strongest, name(strongest)) + if (strongest.won) " ★" else "", 16, weight = FontWeight.Bold)
            val text = if (won > 0) counted(own.size, Res.string.grp_res_strongest_text_one, Res.string.grp_res_strongest_text, strongest.percent, won, own.size)
            else stringResource(Res.string.grp_res_strongest_none, strongest.percent)
            Muted(text, size = 12)
        }
        if (own.size <= CHIPS_UP_TO) {
            FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (block in own) {
                    Box(Modifier.clip(CircleShape).background(Palette.bg).padding(horizontal = 10.dp, vertical = 3.dp)) {
                        Txt("${name(block)} ${block.percent}%", 12, weight = FontWeight.Bold)
                    }
                }
            }
        } else {
            val weakest = own.minBy { it.percent }
            Muted(stringResource(Res.string.grp_res_weakest, name(weakest), weakest.percent), size = 12)
        }
    }
}

/** With more people than this the list shows the top, you and your neighbours, so that the own row is always in sight. */
private const val ROWS_UP_TO = 8

/** The first three, you and your neighbours; [RestRow.Others] stands for the rest (as during a rest). */
internal fun <T> around(rows: List<T>, mine: Int): List<Any?> {
    if (rows.size <= ROWS_UP_TO) return rows
    val keep = buildSet {
        addAll(0..2)
        if (mine >= 0) addAll(mine - 1..mine + 1)
    }.filter { it in rows.indices }.sorted()
    val result = ArrayList<Any?>()
    var last = -1
    for (i in keep) {
        if (i - last > 1) result += i - last - 1
        result += rows[i]
        last = i
    }
    if (last < rows.lastIndex) result += rows.lastIndex - last
    return result
}

@Composable
private fun Everybody(result: FinalResult, compact: Boolean) {
    var all by remember { mutableStateOf(false) }
    val shown = around(result.rows, result.rows.indexOfFirst { it.you })
    Card(Modifier.fillMaxWidth(), radius = 22.dp, padding = cardPadding(compact)) {
        Txt(stringResource(Res.string.grp_res_everybody), 16, weight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted(stringResource(if (result.provisional) Res.string.grp_res_provisional else Res.string.grp_res_legend), Modifier.weight(1f), size = 12)
            if (shown.any { it is Int }) {
                Box(Modifier.clip(CircleShape).background(Palette.ink).clickable { all = true }.padding(horizontal = 12.dp, vertical = 4.dp)) {
                    Txt(stringResource(Res.string.grp_show_all, result.rows.size), 12, weight = FontWeight.Bold, color = Color.White, maxLines = 1)
                }
            }
        }
        People(shown, compact)
    }
    if (all) nl.ergobuddy.ui.settings.ModalCard({ all = false }) {
        Column {
            Txt(stringResource(Res.string.grp_res_everybody), 16, weight = FontWeight.Bold)
            People(result.rows, compact = true)
        }
    }
}

@Composable
private fun People(rows: List<Any?>, compact: Boolean) {
    BoxWithConstraints {
        // on a narrow phone the bar makes room for the names
        val bar = if (maxWidth < 360.dp) 36.dp else 72.dp
        Column(Modifier.padding(top = if (compact) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)) {
            for (row in rows) {
                if (row is FinalRow) Person(row, bar, compact)
                else Muted(counted(row as Int, Res.string.grp_others_one, Res.string.grp_others, row), Modifier.fillMaxWidth(), size = 11, align = TextAlign.Center)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Person(row: FinalRow, bar: Dp, compact: Boolean) {
    val shape = RoundedCornerShape(if (compact) 12.dp else 16.dp)
    val ink = if (row.you) Color.White else Palette.ink
    val base = Modifier.fillMaxWidth().clip(shape).background(if (row.you) Palette.ink else Palette.bg)
    val dot = if (compact) 24.dp else 32.dp
    // with very large letters the list may still not fit: then it opens at the own row
    val view = remember { BringIntoViewRequester() }
    if (row.you) LaunchedEffect(Unit) { view.bringIntoView() }
    Row(
        (if (row.you) base.border(2.dp, Palette.accent, shape) else base).bringIntoViewRequester(view).padding(horizontal = 10.dp, vertical = if (compact) 3.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Txt(row.rank?.toString() ?: "–", 15, Modifier.width(22.dp), weight = FontWeight.Bold, color = ink, maxLines = 1)
        if (row.you) {
            Box(Modifier.size(dot).border(2.dp, Palette.accent, CircleShape), contentAlignment = Alignment.Center) {
                Txt(stringResource(Res.string.grp_dot_you), if (compact) 9 else 11, weight = FontWeight.Bold, color = ink, maxLines = 1)
            }
        } else MemberDot(row.letters, row.colorIndex.takeIf { it >= 0 }, dot, if (compact) 11 else 13)
        Txt(if (row.you) stringResource(Res.string.grp_you_short) else row.name, 14, Modifier.weight(1f), weight = FontWeight.Bold, color = ink, maxLines = 1)
        Box(Modifier.width(bar).height(8.dp).clip(CircleShape).background(if (row.you) Color.White.copy(alpha = .25f) else Palette.neutralArc)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((row.percent ?: 0) / 100f).background(if (row.you) Palette.accent else Palette.good))
        }
        Txt(row.percent?.let { "$it%" } ?: "–", 14, Modifier.width(42.dp), weight = FontWeight.Bold, color = ink, maxLines = 1)
        // the same width for everybody, so that the bars line up
        Row(Modifier.width(44.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (row.wonBlocks.isNotEmpty()) {
                // more than three stars do not fit: then the number
                val stars = if (row.wonBlocks.size <= 3 && !row.late) "★".repeat(row.wonBlocks.size) else "★${row.wonBlocks.size}"
                Txt(stars, 11, weight = FontWeight.Bold, color = ink, maxLines = 1)
            }
            if (row.late) Txt(stringResource(Res.string.grp_res_late), 11, color = if (row.you) Color.White else Palette.mute, maxLines = 1)
        }
    }
}
