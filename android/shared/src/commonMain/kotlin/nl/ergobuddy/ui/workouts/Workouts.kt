package nl.ergobuddy.ui.workouts

import nl.ergobuddy.ui.components.LocalPowerDisplay
import nl.ergobuddy.core.present.powerLabel
import nl.ergobuddy.core.present.targetUnit
import nl.ergobuddy.core.present.PowerDisplay
import nl.ergobuddy.ui.components.noIndicationClick
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.BoxWithConstraints
import nl.ergobuddy.core.workout.library.DurationFilter
import nl.ergobuddy.core.present.formatMeters
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.present.formatClock
import nl.ergobuddy.core.present.formatRange
import nl.ergobuddy.core.present.unit
import nl.ergobuddy.core.profile.Pace
import nl.ergobuddy.core.profile.UserProfile
import nl.ergobuddy.core.profile.FtpTest
import nl.ergobuddy.core.workout.Block
import nl.ergobuddy.core.workout.BlockKind
import nl.ergobuddy.core.workout.exchange.ExchangeResult
import nl.ergobuddy.core.workout.Target
import nl.ergobuddy.core.workout.library.PrimaryTarget
import nl.ergobuddy.core.workout.library.WorkoutCategory
import nl.ergobuddy.core.workout.library.WorkoutLibrary
import nl.ergobuddy.device.ChipLabel
import nl.ergobuddy.device.DeviceChip
import nl.ergobuddy.shared.resources.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import nl.ergobuddy.ui.game.GamePicture
import nl.ergobuddy.ui.game.GameTile
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.app.WorkoutsSide
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * Workout library (09): a category row and a duration row that stay on screen while the list scrolls, the number of results and a lazy list of cards
 * with their block profile.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun WorkoutsScreen(
    views: List<WorkoutView>,
    filter: WorkoutCategory?,
    onFilter: (WorkoutCategory?) -> Unit,
    duration: DurationFilter,
    onDuration: (DurationFilter) -> Unit,
    onReset: () -> Unit,
    landscape: Boolean,
    onOpen: (String) -> Unit,
    extras: LibraryExtras = LibraryExtras(),
) {
    // "Eigen" and "Gedeeld" are only there while there is something to show under them
    val source = extras.source?.takeIf { it == LibrarySource.FAVORITES || (it == LibrarySource.OWN && extras.showOwn) || (it == LibrarySource.SHARED && extras.showShared) }
    val shown = remember(views, filter, duration, source, extras.favorites) {
        views.filter { v ->
            (filter == null || v.category == filter) && duration.accepts(v.totalSec) && when (source) {
                null -> true
                LibrarySource.FAVORITES -> v.template.id in extras.favorites
                LibrarySource.OWN -> v.own?.shared == false
                LibrarySource.SHARED -> v.own?.shared == true
            }
        }
    }
    // a workout that cannot be read has no duration or category: it shows where its origin is shown
    val unusable = if (filter != null || duration != DurationFilter.ALL) emptyList() else extras.unusable.filter {
        source == null || source == (if (it.shared) LibrarySource.SHARED else LibrarySource.OWN)
    }
    val sources = buildList {
        add(LibrarySource.FAVORITES)
        if (extras.showOwn) add(LibrarySource.OWN)
        if (extras.showShared) add(LibrarySource.SHARED)
    }
    val hasGames = extras.onRace != null || extras.onSlingshot != null || extras.onBingo != null || extras.newGames.isNotEmpty()
    // without games there is only the workouts side, whatever was chosen before
    val side = if (hasGames) extras.side else WorkoutsSide.WORKOUTS
    // a new choice starts at the top of the results
    val list = rememberSaveable(filter, duration, source, saver = LazyListState.Saver) { LazyListState() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // next to the rail a phone in landscape has room for two cards, not three: their names would be cut off
    val columns = if (landscape) (maxWidth / 220.dp).toInt().coerceIn(1, 3) else 1
    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "header") {
            val code: (@Composable () -> Unit)? = extras.onEnterCode?.let { open -> { PillButton(stringResource(Res.string.enter_code), open, style = ButtonStyle.OUTLINE, icon = null, height = 48.dp) } }
            if (landscape && hasGames) {
                // landscape: the title, the switch and "Code invullen" on one row
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Title(stringResource(Res.string.nav_workouts), size = 28)
                    SideSwitch(side, extras.onSide, Modifier.widthIn(max = 260.dp).weight(1f, fill = false))
                    Spacer(Modifier.weight(1f))
                    code?.invoke()
                }
            } else {
                PageHeader(stringResource(Res.string.nav_workouts), null, landscape, action = code)
            }
        }
        // a group this phone was in when the app was closed: the way back, as before on the group page
        extras.resume?.let { r ->
            item(key = "resume") {
                Card(Modifier.fillMaxWidth(), color = Palette.softIn, radius = 22.dp) {
                    Txt(stringResource(Res.string.grp_resume_title), 17, weight = FontWeight.Bold)
                    Muted(r.workoutName, Modifier.padding(top = 4.dp, bottom = 12.dp), size = 14)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton(stringResource(Res.string.grp_resume), r.onResume, Modifier.weight(1f), ButtonStyle.PRIMARY)
                        PillButton(stringResource(Res.string.grp_resume_no), r.onForget, Modifier.weight(1f), ButtonStyle.OUTLINE)
                    }
                }
            }
        }
        // the two sides, each with only its own content: the workouts (with their filters) and the games
        if (hasGames && !landscape) item(key = "side") { SideSwitch(side, extras.onSide, Modifier.fillMaxWidth()) }
        if (side == WorkoutsSide.GAMES) {
            // one card per game, each in its own tint; side by side in landscape; below them a quiet dashed card that more come
            val cards = buildList<@Composable (Modifier, Boolean) -> Unit> {
                extras.onRace?.let { open ->
                    add { m, tall ->
                        GameCard(
                            Color(0xFFFFF3D1), GamePicture.RACE, stringResource(Res.string.race_title), stringResource(Res.string.games_race_text),
                            extras.bests.race?.let { best ->
                                stringResource(Res.string.games_best_race, extras.bests.raceCourse?.let { c -> stringResource(nl.ergobuddy.ui.race.raceNameRes(c)) } ?: "", best)
                            }, open, m, tall,
                        )
                    }
                }
                extras.onSlingshot?.let { open ->
                    add { m, tall ->
                        GameCard(
                            Color(0xFFE3EEFF), GamePicture.SLINGSHOT, stringResource(Res.string.slingshot_title), stringResource(Res.string.games_slingshot_text),
                            extras.bests.slingshot?.let { stringResource(Res.string.games_best_slingshot, it) }, open, m, tall,
                        )
                    }
                }
                extras.onBingo?.let { open ->
                    add { m, tall ->
                        GameCard(
                            Color(0xFFFFE7D6), GamePicture.BINGO, stringResource(Res.string.bingo_title), stringResource(Res.string.games_bingo_text),
                            extras.bests.bingo?.let { stringResource(Res.string.games_best_bingo, it) }, open, m, tall,
                        )
                    }
                }
                // the games of the shared frame (0.7.0): one card each, in the order of the registry
                for (g in extras.newGames) add { m, tall ->
                    GameCard(
                        g.def.tint, g.def.picture, stringResource(g.def.title), stringResource(g.def.cardText),
                        g.best?.let { stringResource(Res.string.games_best_generic, it) }, g.onOpen, m, tall,
                    )
                }
            }
            if (landscape) cards.chunked(3).forEachIndexed { row, group ->
                item(key = "games-row-$row") {
                    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (card in group) card(Modifier.weight(1f).fillMaxHeight(), true)
                        // a last row with fewer cards keeps the width of the others
                        repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else cards.forEachIndexed { i, card -> item(key = "game-$i") { card(Modifier.fillMaxWidth(), false) } }
            item(key = "games-more") {
                val dash = Palette.mute.copy(alpha = 0.5f)
                Box(
                    Modifier.fillMaxWidth().drawBehind {
                        drawRoundRect(
                            dash, cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14.dp.toPx(), 10.dp.toPx()))),
                        )
                    }.padding(18.dp),
                    contentAlignment = Alignment.Center,
                ) { Muted(stringResource(Res.string.games_more_soon), size = 14) }
            }
        }
        if (side == WorkoutsSide.WORKOUTS) stickyHeader(key = "filters") {
            Column(Modifier.fillMaxWidth().background(Palette.bg).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val chosen = when {
                    source != null -> 1 + sources.indexOf(source).coerceAtLeast(0)
                    filter != null -> 1 + sources.size + filter.ordinal
                    else -> 0
                }
                ChipRow(chosen) {
                    item { FilterChip(stringResource(Res.string.filter_all), filter == null && source == null) { onFilter(null) } }
                    items(sources) { s -> FilterChip(s.label(), source == s, if (s == LibrarySource.FAVORITES) Glyph.STAR else null) { extras.onSource(s) } }
                    items(WorkoutCategory.entries) { c -> FilterChip(c.localized(), filter == c) { onFilter(c) } }
                }
                ChipRow(duration.ordinal) {
                    items(DurationFilter.entries) { d -> FilterChip(d.label(), duration == d) { onDuration(d) } }
                }
                val count = shown.size + unusable.size
                Muted(if (count == 1) stringResource(Res.string.wk_result_one) else stringResource(Res.string.wk_results, count), size = 12)
            }
        }
        if (side == WorkoutsSide.WORKOUTS && shown.isEmpty() && unusable.isEmpty()) {
            item(key = "empty") {
                // nothing at all of this kind yet, or nothing that passes the other filters
                val noFavorites = source == LibrarySource.FAVORITES && views.none { it.template.id in extras.favorites }
                Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
                    val (title, text) = if (noFavorites) Res.string.fav_empty_title to Res.string.fav_empty_text
                    else Res.string.wk_empty_title to Res.string.wk_empty_text
                    Txt(stringResource(title), 17, weight = FontWeight.Bold)
                    Muted(stringResource(text), Modifier.padding(top = 4.dp, bottom = 12.dp), size = 13)
                    PillButton(stringResource(Res.string.wk_empty_reset), onReset, style = ButtonStyle.DARK)
                }
            }
        }
        items(if (side == WorkoutsSide.WORKOUTS) shown.chunked(columns) else emptyList(), key = { it.first().template.id }) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (v in row) Box(Modifier.weight(1f)) {
                    val id = v.template.id
                    WorkoutCard(v, favorite = id in extras.favorites, onFavorite = { extras.onFavorite(id) }) { onOpen(id) }
                }
                repeat(columns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        items(if (side == WorkoutsSide.WORKOUTS) unusable else emptyList(), key = { "unusable-" + it.id }) { UnusableCard(it) }
    }
    }
}

/** A row of filter chips that scrolls sideways; when it appears, the chosen chip is in view (with the one before it, to show there is more). */
@Composable
private fun ChipRow(selected: Int, chips: LazyListScope.() -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceAtLeast(0))
    LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp), content = chips)
}

@Composable
private fun DurationFilter.label(): String = stringResource(
    when (this) {
        DurationFilter.ALL -> Res.string.filter_duration_all
        DurationFilter.UP_TO_30 -> Res.string.filter_duration_30
        DurationFilter.FROM_30_TO_45 -> Res.string.filter_duration_30_45
        DurationFilter.FROM_45_TO_60 -> Res.string.filter_duration_45_60
        DurationFilter.OVER_60 -> Res.string.filter_duration_over_60
    },
)

/** `38 min`, or `± 38 min` when the time depends on how fast you row. */
@Composable
fun minutesText(v: WorkoutView): String = stringResource(if (v.estimated) Res.string.wk_about_minutes else Res.string.wk_minutes, v.minutes)

@Composable
private fun FilterChip(text: String, selected: Boolean, icon: Glyph? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (selected) Palette.dark else Color.White).noIndicationClick(onClick).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val color = if (selected) Color.White else Palette.ink
        if (icon != null) GlyphIcon(icon, 14.dp, color)
        Txt(text, 14, weight = FontWeight.Medium, color = color, maxLines = 1)
    }
}

/** The group this phone was in: its workout, and the two ways out of the card. */
class GroupResume(val workoutName: String, val onResume: () -> Unit, val onForget: () -> Unit)

/** The own best of each game, as the text of the badge on its card (null = not played yet). */
data class GameBests(
    /** The best race: the course (the 2 km when there is a time on it, else the first of the others that has one) and its time. */
    val raceCourse: nl.ergobuddy.core.race.RaceCourse? = null,
    val race: String? = null,
    val slingshot: String? = null,
    val bingo: String? = null,
)

/** A game of the shared frame on the Games side: its registration, the text of its best (null = not played yet) and what opens its start page. */
class NewGameEntry(val def: nl.ergobuddy.ui.game.frame.SoloGameDef, val best: String?, val onOpen: () -> Unit)

@Composable
private fun SideSwitch(side: WorkoutsSide, onSide: (WorkoutsSide) -> Unit, modifier: Modifier) {
    SegmentedControl(
        listOf(stringResource(Res.string.nav_workouts), stringResource(Res.string.games_title)), if (side == WorkoutsSide.GAMES) 1 else 0,
        { onSide(if (it == 1) WorkoutsSide.GAMES else WorkoutsSide.WORKOUTS) }, modifier,
    )
}

/**
 * One game on the Games side: tinted card with its picture tile, name, one line, and the badges with the own best and that it can be played alone or in a
 * group. [tall] = one of three side by side (landscape): the text under the name and the badges at the bottom, under each other; else a row with a chevron.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun GameCard(tint: Color, picture: GamePicture, name: String, text: String, best: String?, onOpen: () -> Unit, modifier: Modifier, tall: Boolean) {
    val shape = RoundedCornerShape(22.dp)
    val badges: @Composable () -> Unit = {
        Badge(best ?: stringResource(Res.string.games_not_played), bg = Color.White, fg = Palette.ink)
        Badge(stringResource(Res.string.games_solo_or_group), bg = Color.White, fg = Palette.subtle)
    }
    Column(
        modifier.clip(shape).background(tint).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onOpen).semantics { contentDescription = name }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (tall) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GameTile(picture)
                Txt(name, 18, Modifier.weight(1f), FontWeight.Bold)
            }
            Muted(text, size = 14)
            Spacer(Modifier.weight(1f))
            // under each other: three cards side by side have no room for two badges in a row
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.Start) { badges() }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GameTile(picture)
                Column(Modifier.weight(1f)) {
                    Txt(name, 22, weight = FontWeight.Bold)
                    Muted(text, size = 14)
                }
                GlyphIcon(Glyph.CHEVRON_RIGHT, 18.dp, Palette.mute)
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { badges() }
        }
    }
}

/** What the library shows beyond its own workouts. */
data class LibraryExtras(
    val source: LibrarySource? = null,
    val onSource: (LibrarySource) -> Unit = {},
    val showOwn: Boolean = false,
    val showShared: Boolean = false,
    /** The ids of the favourites. They work without an account; only their synchronisation needs the link. */
    val favorites: Set<String> = emptySet(),
    val onFavorite: (String) -> Unit = {},
    /** Which side of the page is shown, and the switch between the two. */
    val bests: GameBests = GameBests(),
    val resume: GroupResume? = null,
    val side: WorkoutsSide = WorkoutsSide.WORKOUTS,
    val onSide: (WorkoutsSide) -> Unit = {},
    /** "Code invullen": the page to join a group with a code; null where groups are not built in. */
    val onEnterCode: (() -> Unit)? = null,
    /** Opens the Race game; null where it is not built in (off in a release build until it is switched on). */
    val onRace: (() -> Unit)? = null,
    /** Opens the Slingshot game; null where the games are not built in. */
    val onSlingshot: (() -> Unit)? = null,
    /** Opens the Bingo game; null where the games are not built in. */
    val onBingo: (() -> Unit)? = null,
    /** The games of the shared frame that can be played (Bergop and the others of 0.7.0); empty where the games are not built in. */
    val newGames: List<NewGameEntry> = emptyList(),
    /** Own and shared workouts that this app cannot read. */
    val unusable: List<OwnWorkout> = emptyList(),
)

@Composable
private fun LibrarySource.label(): String = stringResource(
    when (this) {
        LibrarySource.FAVORITES -> Res.string.filter_favorites
        LibrarySource.OWN -> Res.string.filter_own
        LibrarySource.SHARED -> Res.string.filter_shared
    },
)

/** The star that marks a favourite: a target of 44 dp. */
@Composable
private fun FavoriteStar(on: Boolean, onToggle: () -> Unit) {
    val label = stringResource(if (on) Res.string.fav_remove else Res.string.fav_add)
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(if (on) Palette.warn else Palette.field)
            .border(1.5.dp, if (on) STAR_GOLD else Palette.fieldBorder, CircleShape).noIndicationClick(onToggle).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { GlyphIcon(if (on) Glyph.STAR_FILLED else Glyph.STAR, 20.dp, if (on) STAR_GOLD else Palette.mute) }
}

private val STAR_GOLD = Color(0xFF8A6200)

/** An own or shared workout this app cannot use: it is kept, and says why. */
@Composable
private fun UnusableCard(w: OwnWorkout) {
    val newer = w.content == ExchangeResult.NeedsUpdate
    Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        Badge(stringResource(if (w.shared) Res.string.filter_shared else Res.string.filter_own), bg = Palette.warn, fg = Color(0xFF7A5A00))
        Txt(w.name, 18, Modifier.padding(top = 8.dp), FontWeight.Bold, maxLines = 2)
        Txt(stringResource(if (newer) Res.string.own_update_title else Res.string.own_unreadable_title), 14, Modifier.padding(top = 6.dp), FontWeight.Bold, Palette.high)
        Muted(stringResource(if (newer) Res.string.own_update_text else Res.string.own_unreadable_text), size = 12)
    }
}

@Composable
private fun WorkoutCard(v: WorkoutView, favorite: Boolean, onFavorite: () -> Unit, onClick: () -> Unit) {
    val category = v.category
    val isTest = category == WorkoutCategory.TEST
    Card(radius = 22.dp, onClick = onClick, border = if (FtpTest.isTest(v.template.id)) BorderStroke(3.dp, Palette.accent) else null, padding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        // the star stands beside the badges and the name, so a narrow card keeps room for both
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    v.own?.let { Badge(stringResource(if (it.shared) Res.string.filter_shared else Res.string.filter_own), bg = Palette.warn, fg = Color(0xFF7A5A00)) }
                    if (category != null) Badge(category.localized(), bg = if (isTest) Palette.warn else Palette.chip, fg = if (isTest) Color(0xFF7A5A00) else Palette.subtle)
                    Spacer1()
                    // two badges leave no room for the time on a narrow card: an own workout shows it below
                    if (v.own == null) Muted(minutesText(v), size = 12)
                }
                v.own?.sharedBy?.takeIf { v.own.shared }?.let { Muted(stringResource(Res.string.own_from, it), size = 11) }
                Txt(contentNames().workoutName(v.template.id, v.template.name), 20, Modifier.padding(top = 8.dp), FontWeight.Bold, maxLines = 2)
                // who an FTP test suits best, prominent on the card
                nl.ergobuddy.ui.components.FtpAudienceBadge(v.template.id, Modifier.padding(top = 6.dp))
            }
            FavoriteStar(favorite, onFavorite)
        }
        BlockChart(blockBars(v.workout.blocks, v.ctx.ftp.value), Modifier.padding(top = 10.dp, bottom = 8.dp), height = 44.dp)
        Row(Modifier.fillMaxWidth()) {
            Txt(stringResource(Res.string.wk_goal), 13, color = Palette.mute)
            Txt(" " + primaryLabel(v.template.primaryTarget, LocalPowerDisplay.current.display), 13, weight = FontWeight.Bold)
            Spacer1()
            if (FtpTest.isTest(v.template.id)) Txt(stringResource(Res.string.wk_sets_ftp), 13, weight = FontWeight.Bold, color = Color(0xFF8A6200))
            if (v.own != null) Muted(minutesText(v), size = 13)
        }
    }
}

@Composable
private fun primaryLabel(p: PrimaryTarget, display: PowerDisplay): String = stringResource(when (p) { PrimaryTarget.POWER -> if (display == PowerDisplay.SPLIT) Res.string.pt_split else Res.string.pt_watt; PrimaryTarget.HEART_RATE -> Res.string.pt_hr; PrimaryTarget.SPLIT -> if (display == PowerDisplay.WATT) Res.string.pt_watt else Res.string.pt_split; PrimaryTarget.STROKE_RATE -> Res.string.pt_spm; PrimaryTarget.OPEN -> Res.string.pt_open })

/** Workout detail (10): block profile, block table resolved for the user, totals and Start. "Doelen aanpassen" waits for the builder (hidden). */
/** Whether this test is planned, and the button that changes that. */
class TestPlanning(val planned: Boolean, val toggle: () -> Unit)

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun WorkoutDetailScreen(
    v: WorkoutView, chips: List<DeviceChip>, landscape: Boolean, onBack: () -> Unit, onStart: () -> Unit,
    /** "Start groep": null = no group button (groups are not built in); without a linked account it stays tappable and the group page explains. */
    onGroup: (() -> Unit)? = null,
    groupLinked: Boolean = true,
    /** Only for the FTP tests. */
    planning: TestPlanning? = null,
    favorite: Boolean = false,
    onFavorite: () -> Unit = {},
) {
    val t = v.template
    PageBody(bottom = { StartButtons(onStart, onGroup, groupLinked = groupLinked, landscape = landscape) }) {
        val origin = v.own?.let { stringResource(if (it.shared) Res.string.filter_shared else Res.string.filter_own) }
        val kind = listOfNotNull(origin, v.category?.localized()).joinToString(" · ")
        PageHeader(
            contentNames().workoutName(t.id, t.name), "$kind · ${stringResource(if (v.estimated) Res.string.wk_about_minutes_long else Res.string.wk_minutes_long, v.minutes)} · ${if (t.primaryTarget == PrimaryTarget.OPEN) stringResource(Res.string.wk_goal_open) else stringResource(Res.string.wk_goal_in) + " " + primaryLabel(t.primaryTarget, LocalPowerDisplay.current.display).lowercase()}", landscape,
            stringResource(Res.string.wk_all), onBack,
            action = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FavoriteStar(favorite, onFavorite)
                    if (landscape) BackLink(stringResource(Res.string.wk_all), onBack)
                }
            },
        )
        v.own?.sharedBy?.takeIf { v.own.shared }?.let { Muted(stringResource(Res.string.own_from, it), size = 12) }
        nl.ergobuddy.ui.components.FtpAudienceNote(t.id)
        if (t.description.isNotBlank()) Muted(contentNames().description(t.id, t.description), size = 13)
        if (t.openEnded) Muted(stringResource(Res.string.ramp_tip), size = 13)
        if (t.openEnded && chips.any { it.label == ChipLabel.DEMO }) Muted(stringResource(Res.string.ramp_demo_hint), size = 12)
        TwoPane(landscape, 1.7f, 1f, left = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(radius = 22.dp) { BlockChart(blockBars(v.workout.blocks, v.ctx.ftp.value), height = 56.dp) }
                Card(radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 12.dp)) { BlockTable(v.workout.blocks, t.id) }
            }
        }, right = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(color = Palette.dark, radius = 24.dp, padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
                    Txt(stringResource(Res.string.wk_total), 12, color = Palette.darkMute)
                    if (v.estimated) {
                        // the card is narrow in landscape: the number big, the unit small, on one line
                        Row(verticalAlignment = Alignment.Bottom) {
                            Txt("± ${v.minutes}", 40, weight = FontWeight.Bold, color = Color.White, maxLines = 1)
                            Txt(stringResource(Res.string.wk_unit_min), 14, Modifier.padding(start = 4.dp, bottom = 8.dp), color = Color.White, maxLines = 1)
                        }
                    } else Txt(formatClock(v.totalSec), 44, weight = FontWeight.Bold, color = Color.White)
                    val avg = v.averagePowerTarget?.let { " · ${stringResource(Res.string.wk_avg_goal)} ${powerLabel(it, LocalPowerDisplay.current.display)}" } ?: ""
                    val count = v.workout.blocks.size
                    Txt("${if (count == 1) stringResource(Res.string.own_one_block) else stringResource(Res.string.wk_blocks, count)}$avg", 13, color = Palette.darkMute)
                    androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in chips) {
                            val name = stringResource(when (c.label) { ChipLabel.DEMO -> Res.string.dev_demo_name; ChipLabel.FTMS -> Res.string.wk_device_rower; ChipLabel.PM5 -> Res.string.wk_device_pm5; ChipLabel.WATERROWER -> Res.string.wk_device_waterrower; ChipLabel.RP3 -> Res.string.wk_device_rp3; ChipLabel.STRAP -> Res.string.wk_device_hr })
                            if (c.connected) Badge("● $name", bg = Palette.softIn, fg = Palette.good)
                            else Badge("○ " + stringResource(Res.string.dev_chip_searching, name), bg = Palette.warn, fg = Palette.ink)
                        }
                        if (v.ctx.ftp.estimated && t.primaryTarget != PrimaryTarget.HEART_RATE) Badge(stringResource(Res.string.ftp_estimated_badge_w, powerLabel(v.ctx.ftp.value, LocalPowerDisplay.current.display)), bg = Palette.warn, fg = Palette.ink)
                    }
                    // "Niet meer plannen" is too long for a pill in the narrow landscape card, so it is a text that may wrap
                    if (planning?.planned == false) PillButton(stringResource(Res.string.fit_plan), planning.toggle, Modifier.fillMaxWidth().padding(top = 8.dp), ButtonStyle.OUTLINE, height = 48.dp)
                    if (planning?.planned == true) Txt(
                        stringResource(Res.string.fit_unplan), 14, Modifier.fillMaxWidth().noIndicationClick(planning.toggle).padding(top = 14.dp, bottom = 6.dp),
                        FontWeight.Bold, Palette.darkMute, align = TextAlign.Center,
                    )
                }
            }
        })
        nl.ergobuddy.ui.components.GroupLockHint(onGroup, groupLinked, landscape)
    }
}

@Composable
internal fun BlockTable(blocks: List<Block>, workoutId: String?) {
    // a narrow table (a phone) shows two lines per block instead of five squeezed columns
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 440.dp) CompactBlockTable(blocks, workoutId) else WideBlockTable(blocks, workoutId)
    }
}

@Composable
private fun CompactBlockTable(blocks: List<Block>, workoutId: String?) {
    val names = contentNames()
    Column(Modifier.fillMaxWidth()) {
        blocks.forEachIndexed { i, b ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Muted("${i + 1}", Modifier.width(22.dp), size = 13)
                    Txt(names.blockName(workoutId, b.name), 14, Modifier.weight(1f), FontWeight.Bold, maxLines = 2)
                    Txt(blockLength(b), 13)
                }
                val display = LocalPowerDisplay.current.display
                val goal = goalText(b, display)
                val split = otherText(b, display)
                Row(Modifier.fillMaxWidth().padding(start = 32.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(goal, 13, Modifier.weight(1f, fill = false), FontWeight.Bold)
                    if (split != "–") Txt(split, 13, color = Palette.subtle)
                }
            }
        }
    }
}

@Composable
private fun blockLength(b: Block): String = b.distanceM?.let(::formatMeters)
    ?: if (b.durationSec % 60 == 0) stringResource(Res.string.wk_minutes, b.durationSec / 60) else formatClock(b.durationSec)

@Composable
private fun WideBlockTable(blocks: List<Block>, workoutId: String?) {
    val names = contentNames()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Muted("#", Modifier.width(28.dp), size = 12)
            Muted(stringResource(Res.string.wk_col_block), Modifier.weight(1.4f), size = 12)
            Muted(stringResource(Res.string.wk_col_duration), Modifier.weight(0.8f), size = 12)
            Muted(stringResource(Res.string.wk_col_goal), Modifier.weight(1.4f), size = 12)
            Muted(stringResource(if (LocalPowerDisplay.current.display == PowerDisplay.SPLIT) Res.string.wk_tile_power else Res.string.ob_col_split), Modifier.weight(1.2f), size = 12)
        }
        blocks.forEachIndexed { i, b ->
            Row(Modifier.fillMaxWidth().heightIn(min = 31.dp).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Muted("${i + 1}", Modifier.width(28.dp), size = 13)
                Txt(names.blockName(workoutId, b.name), 14, Modifier.weight(1.4f), FontWeight.Bold, maxLines = 2)
                val length = b.distanceM?.let(::formatMeters)
                    ?: if (b.durationSec % 60 == 0) stringResource(Res.string.wk_minutes, b.durationSec / 60) else formatClock(b.durationSec)
                Txt(length, 13, Modifier.weight(0.8f), maxLines = 1)
                val display = LocalPowerDisplay.current.display
                Txt(goalText(b, display), 13, Modifier.weight(1.4f), FontWeight.Bold, maxLines = 2)
                Txt(otherText(b, display), 13, Modifier.weight(1.2f), color = Palette.subtle, maxLines = 1)
            }
        }
    }
}

@Composable
private fun goalText(b: Block, display: PowerDisplay): String = when {
    b.target != null -> "${formatRange(b.target!!, display)} ${targetUnit(b.target!!, display).label}".replace(" /500m", "")
    b.kind == BlockKind.TEST -> stringResource(Res.string.target_open)
    else -> "–"
}

/** The same goal in the other unit (beside the one that is chosen): the split for watts, the watts for a split; nothing for heart rate and stroke rate. */
private fun otherText(b: Block, display: PowerDisplay): String = b.target?.takeIf { it is Target.Power || it is Target.Split }?.let { formatRange(it, display.other()) } ?: "–"
