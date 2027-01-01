package nl.ergobuddy.ui.group

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import kotlinx.coroutines.delay
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.group.GroupCode
import nl.ergobuddy.group.ConnectionState
import nl.ergobuddy.group.GroupTrouble
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.LobbyMember
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** More than this and the people are shown as a grid of letters instead of one row each. */
private const val ROWS_UP_TO = 8

/** This much before the planned time the starter is asked whether they really mean now. */
private const val EARLY_MS = 10 * 60_000L

private val LobbyMember.ready get() = rowerConnected && !away

/** Who the starter is still waiting for. */
private fun Lobby.notReady() = members.filter { !it.left && !it.ready }

/**
 * Waiting for each other, and the countdown. Made for a phone that already lies on the rowing machine in landscape, where nothing scrolls but the
 * people; in portrait the same parts stand under each other.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun LobbyScreen(lobby: Lobby, trouble: GroupTrouble?, context: GroupContext, actions: GroupActions, landscape: Boolean) {
    var askLeave by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf<LobbyMember?>(null) }
    /** The question before a start that may leave people behind; null = none. */
    var askStart by remember { mutableStateOf<String?>(null) }
    var shareFailed by remember { mutableStateOf(false) }
    var shareApp by remember { mutableStateOf(false) }
    // back does not slip out of a group that stays connected: it asks first
    BackHandler { askLeave = true }
    val text = stringResource(Res.string.grp_share_text, lobby.joinUrl)
    val share = { shareFailed = !actions.onShare(text) }
    // a planned start stays the starter's button; well before the time others may simply not be there yet
    val plannedClock = lobby.plannedAtMs?.let { clock(it, context.utcOffsetMinutes(it)) }
    val earlyText = plannedClock?.let { stringResource(Res.string.grp_start_early, it) }
    val names = lobby.notReady().joinToString { it.name }
    val notReadyText = stringResource(Res.string.grp_start_anyway, names)
    val start = {
        val early = lobby.plannedAtMs != null && lobby.plannedAtMs - context.clock() > EARLY_MS
        val question = listOfNotNull(earlyText?.takeIf { early }, notReadyText.takeIf { names.isNotEmpty() })
        if (question.isEmpty()) actions.onStart() else askStart = question.joinToString("\n\n")
    }
    val starts = lobby.startsInSec
    when {
        starts != null -> Countdown(lobby, starts, actions, landscape) { askLeave = true }
        landscape -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.weight(1f).fillMaxSize(), radius = 22.dp) {
                WorkoutHead(lobby, context)
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.BottomCenter) {
                    lobby.preview?.takeIf { it.game == null }?.let { WorkoutPreview(it) }
                }
                trouble?.let { Trouble(it) }
                StartPart(lobby, start)
            }
            context.lobbyExtra?.let { extra ->
                Card(Modifier.weight(1f).fillMaxSize(), radius = 22.dp) { Column(Modifier.verticalScroll(rememberScrollState())) { extra() } }
            }
            Card(Modifier.weight(1f).fillMaxSize(), radius = 22.dp, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                RoomHead(lobby) { askLeave = true }
                Invite(lobby, share, portrait = false) { shareApp = true }
                if (shareFailed) Txt(stringResource(if (nl.ergobuddy.ui.app.LocalAppPlatform.current == nl.ergobuddy.ui.app.AppPlatform.IOS) Res.string.grp_share_failed_ios else Res.string.grp_share_failed), 12, color = Palette.high)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (lobby.members.size <= ROWS_UP_TO) LazyColumn(Modifier.fillMaxSize()) {
                        items(lobby.members, key = { it.id }) { Member(it, canRemove(lobby, it)) { askRemove = it } }
                    } else People(lobby) { askRemove = it }
                }
            }
        }
        else -> PageBody {
            Title(stringResource(Res.string.grp_title))
            trouble?.let { Trouble(it) }
            Card(Modifier.fillMaxWidth(), radius = 22.dp) {
                WorkoutHead(lobby, context)
                lobby.preview?.takeIf { it.game == null }?.let { WorkoutPreview(it, Modifier.padding(top = 12.dp).height(if (it.blocks.size == 1) 68.dp else 130.dp)) }
                Box(Modifier.padding(top = 12.dp)) { Column { StartPart(lobby, start) } }
            }
            Card(Modifier.fillMaxWidth(), radius = 22.dp) {
                RoomHead(lobby) { askLeave = true }
                Invite(lobby, share, portrait = true) { shareApp = true }
                if (shareFailed) Txt(stringResource(if (nl.ergobuddy.ui.app.LocalAppPlatform.current == nl.ergobuddy.ui.app.AppPlatform.IOS) Res.string.grp_share_failed_ios else Res.string.grp_share_failed), 12, color = Palette.high)
                for (member in lobby.members) Member(member, canRemove(lobby, member)) { askRemove = member }
            }
            context.lobbyExtra?.let { extra -> Card(Modifier.fillMaxWidth(), radius = 22.dp) { extra() } }
        }
    }
    if (shareApp) nl.ergobuddy.ui.share.ShareAppDialog(landscape, actions.onShare) { shareApp = false }
    if (askLeave) Confirm(
        stringResource(if (lobby.starter) Res.string.grp_stop_ask else Res.string.grp_leave_ask),
        stringResource(if (lobby.starter) Res.string.grp_stop else Res.string.grp_leave),
        { askLeave = false },
    ) { askLeave = false; actions.onLeave() }
    askRemove?.let { member ->
        Confirm(stringResource(Res.string.grp_remove_ask, member.name), stringResource(Res.string.grp_remove), { askRemove = null }) {
            askRemove = null
            actions.onRemove(member.id)
        }
    }
    askStart?.let { question ->
        Confirm(question, stringResource(Res.string.grp_start), { askStart = null }, ButtonStyle.PRIMARY) {
            askStart = null
            actions.onStart()
        }
    }
}

/** The starter only, and never the starter themself or somebody who is gone already. */
private fun canRemove(lobby: Lobby, member: LobbyMember) = lobby.starter && !member.self && !member.starter && !member.left

@Composable
private fun WorkoutHead(lobby: Lobby, context: GroupContext) {
    Txt(groupWorkoutName(lobby.workoutName, lobby.preview?.libraryId, lobby.preview?.game), 22, weight = FontWeight.Bold, maxLines = 2)
    val game = lobby.preview?.game
    if (game != null) {
        val texts = gameTexts(game)
        if (texts.winner.isNotEmpty()) Txt(texts.winner, 15, color = Palette.good)
        Txt(texts.rules, 14, maxLines = 3)
        Muted(stringResource(Res.string.grace_machines), size = 13)
    } else {
        Txt("${stringResource(Res.string.grp_minutes, (lobby.seconds + 30) / 60)} · ${stringResource(Res.string.grp_own_target)}", 15, color = Palette.good)
    }
    if (lobby.plannedAtMs != null) Txt(plannedText(lobby.plannedAtMs, context), 17, weight = FontWeight.Bold)
    Muted(stringResource(Res.string.grp_warm_up), size = 13)
}

/** The start button of the starter with who is not ready, or what the others wait for. */
@Composable
private fun StartPart(lobby: Lobby, onStart: () -> Unit) {
    val waiting = lobby.notReady()
    if (waiting.isNotEmpty()) {
        Txt(stringResource(Res.string.grp_not_ready, waiting.joinToString { it.letters ?: it.name }), 17, Modifier.padding(bottom = 8.dp), maxLines = 2)
    }
    if (lobby.otherVersion) Txt(stringResource(Res.string.grp_other_version), 14, Modifier.padding(bottom = 8.dp), color = Palette.high)
    if (lobby.starter) {
        PillButton(
            stringResource(Res.string.grp_start), onStart, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, icon = Glyph.PLAY,
            enabled = lobby.connection == ConnectionState.Online, height = 72.dp,
        )
    } else {
        val starter = lobby.members.firstOrNull { it.starter }
        Txt(
            when {
                starter?.left == true -> stringResource(Res.string.grp_starter_gone)
                starter == null -> stringResource(Res.string.grp_waiting)
                else -> stringResource(Res.string.grp_waiting_for, starter.name)
            },
            22, Modifier.fillMaxWidth().padding(vertical = 12.dp), weight = FontWeight.Bold, align = TextAlign.Center, maxLines = 3,
        )
    }
}

/** Who is here, with the way out. */
@Composable
private fun RoomHead(lobby: Lobby, onLeave: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(stringResource(Res.string.grp_room, lobby.members.count { !it.left }), 17, Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 1)
        // a word, not a cross: the small crosses next to the names remove a person
        PillButton(stringResource(if (lobby.starter) Res.string.grp_stop_short else Res.string.grp_leave_short), onLeave, style = ButtonStyle.DANGER_OUTLINE, height = 48.dp)
    }
    when (lobby.connection) {
        ConnectionState.Connecting -> Muted(stringResource(Res.string.grp_connecting), size = 13)
        ConnectionState.Reconnecting -> Txt(stringResource(Res.string.grp_reconnecting), 14, weight = FontWeight.Bold)
        else -> Unit
    }
}

/** With more people than this the code takes less room: then most of them are in already. */
private const val FEW_PEOPLE = 6

/** How long "Code gekopieerd" stands. */
private const val COPIED_MS = 2_000L

/**
 * The code large enough for somebody else to read it off this screen and type it, a tap copies it, and the button that shares the link. Guests see it
 * too, so that they can pass it on.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Invite(lobby: Lobby, onShare: () -> Unit, portrait: Boolean, onNoApp: () -> Unit) {
    val few = lobby.members.count { !it.left } <= FEW_PEOPLE
    val spaced = GroupCode.spaced(lobby.code)
    val label = stringResource(Res.string.grp_code_value, spaced)
    var copied by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION") // the newer clipboard has no common way to make its entry
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MS)
            copied = false
        }
    }
    val code: @Composable () -> Unit = {
        Column(
            Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) {
                clipboard.setText(AnnotatedString(lobby.code))
                copied = true
            }.semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 6.dp),
            horizontalAlignment = if (portrait) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            Txt(spaced, if (!few) 26 else if (portrait) 44 else 34, weight = FontWeight.Bold, maxLines = 1)
            Muted(stringResource(if (copied) Res.string.grp_code_copied else Res.string.grp_code_tap), size = 12)
        }
    }
    val share = stringResource(Res.string.grp_share)
    if (portrait) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            code()
            PillButton(share, onShare, Modifier.fillMaxWidth(), ButtonStyle.DARK, height = 52.dp)
            NoAppYet(onNoApp)
        }
    } else {
        // next to each other where it fits, else under each other
        FlowRow(
            Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            code()
            // the way to the app of somebody else stands next to the button, so that the people keep their height; at large text it moves under it
            val roomy = LocalDensity.current.fontScale < 1.5f
            if (roomy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PillButton(share, onShare, style = ButtonStyle.DARK, height = 48.dp)
                NoAppYet(onNoApp, Modifier.weight(1f, fill = false), maxLines = 2)
            } else Column {
                PillButton(share, onShare, style = ButtonStyle.DARK, height = 48.dp)
                NoAppYet(onNoApp)
            }
        }
    }
}

/** Small: the way to the QR code and the link of the app itself, for somebody who has not installed it. */
@Composable
private fun NoAppYet(onClick: () -> Unit, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
        Txt(
            stringResource(Res.string.share_app_ask), 13, color = Palette.mute, maxLines = maxLines, decoration = androidx.compose.ui.text.style.TextDecoration.Underline,
        )
    }
}

/** A full boat: everybody as their letters with a mark for how ready they are. The starter taps somebody to remove them. */
@Composable
private fun People(lobby: Lobby, onRemove: (LobbyMember) -> Unit) {
    LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.fillMaxSize()) {
        items(lobby.members, key = { it.id }) { member ->
            val state = stringResource(
                when {
                    member.left -> Res.string.grp_left
                    member.away -> Res.string.grp_away
                    member.rowerConnected -> Res.string.grp_erg_ok
                    else -> Res.string.grp_erg_search
                },
            )
            val label = "${member.name}, $state"
            val base = Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { contentDescription = label }
            Column(if (canRemove(lobby, member)) base.clickable { onRemove(member) } else base, horizontalAlignment = Alignment.CenterHorizontally) {
                // the mark sits outside the corner of the dot, so that both letters stay whole
                Box(Modifier.size(width = 60.dp, height = 52.dp)) {
                    Box(Modifier.align(Alignment.TopCenter)) { MemberDot(member.letters, member.colour, 44.dp, 16) }
                    // a shape, not only a colour: a tick for ready, a clock or a cross for not
                    val mark = when {
                        member.left -> Glyph.CLOSE
                        member.ready -> Glyph.CHECK
                        else -> Glyph.TIMER
                    }
                    Box(Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).backgroundWhite(), contentAlignment = Alignment.Center) {
                        GlyphIcon(mark, 13.dp, if (member.ready) Palette.good else Palette.ink)
                    }
                }
                Txt(if (member.self) stringResource(Res.string.grp_me) else member.name, 12, maxLines = 1)
            }
        }
    }
}

/** The last seconds, readable from the seat; after that, until the workout screen is there, that it has begun. */
@Composable
private fun Countdown(lobby: Lobby, seconds: Int, actions: GroupActions, landscape: Boolean, onLeave: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // as large as the screen allows, whatever the font setting
        val number = with(LocalDensity.current) { (if (landscape) maxHeight * 0.75f else maxWidth * 0.8f).toSp() }.value.toInt()
        val words: @Composable () -> Unit = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(groupWorkoutName(lobby.workoutName, lobby.preview?.libraryId, lobby.preview?.game), 24, weight = FontWeight.Bold, align = TextAlign.Center, maxLines = 3)
                Txt(stringResource(Res.string.grp_starting), 22, maxLines = 1)
                if (!landscape) Txt(stringResource(Res.string.grp_turn_phone), 17, align = TextAlign.Center)
                if (lobby.starter) PillButton(stringResource(Res.string.grp_cancel_start), actions.onCancelStart, style = ButtonStyle.OUTLINE, height = 64.dp)
            }
        }
        when {
            seconds <= 0 -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Txt(stringResource(Res.string.grp_started), 28, Modifier.padding(16.dp), weight = FontWeight.Bold, align = TextAlign.Center)
                PillButton(stringResource(if (lobby.starter) Res.string.grp_stop else Res.string.grp_leave), onLeave, style = ButtonStyle.DANGER_OUTLINE, height = 56.dp)
            }
            landscape -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1.3f), contentAlignment = Alignment.Center) { Txt(seconds.toString(), number, weight = FontWeight.Bold, maxLines = 1) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { words() }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                words()
                Txt(seconds.toString(), number, weight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}
