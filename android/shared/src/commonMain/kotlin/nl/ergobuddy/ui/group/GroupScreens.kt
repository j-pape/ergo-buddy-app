package nl.ergobuddy.ui.group

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.core.group.GroupCode
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.group.ConnectionState
import nl.ergobuddy.group.GroupOver
import nl.ergobuddy.group.GroupStep
import nl.ergobuddy.group.GroupTrouble
import nl.ergobuddy.group.GroupUiState
import nl.ergobuddy.group.GroupWorkoutRef
import nl.ergobuddy.group.Lobby
import nl.ergobuddy.group.LobbyMember
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.plan.DatePickDialog
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** A workout that can be rowed as a group; [minutes] without warm-up and cool-down. */
data class GroupChoice(val id: String, val name: String, val minutes: Int, val ref: GroupWorkoutRef)

/**
 * Why the group page was opened: to join with a code ("Code invullen", or a link), or to make a group for what was chosen on a workout or game page
 * ("Start groep"), which shows that choice and nothing else to pick.
 */
sealed interface GroupEntry {
    data object Join : GroupEntry
    data class Make(val choiceId: String) : GroupEntry
}

/** What the group screens need to know besides the group itself. */
data class GroupContext(
    /** The first name from the profile, offered as nickname. */
    val name: String,
    /** Whether the app is linked to an account, which making a group needs. */
    val linked: Boolean,
    val choices: List<GroupChoice>,
    val nowMs: Long,
    /** The time at the moment of a tap; [nowMs] is from when the screen was drawn. */
    val clock: () -> Long = { nowMs },
    /** What a game adds to the lobby (the teams of Touwtrekken). */
    val lobbyExtra: (@Composable () -> Unit)? = null,
    val utcOffsetMinutes: (Long) -> Int,
)

data class GroupActions(
    val onLookup: (String) -> Unit = {},
    val onJoin: (String) -> Unit = {},
    val onCreate: (name: String, choice: GroupChoice, plannedAtMs: Long?) -> Unit = { _, _, _ -> },
    val onLeave: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onCancelStart: () -> Unit = {},
    val onRemove: (String) -> Unit = {},
    val onDismiss: () -> Unit = {},
    /** False when nothing on the phone can share. */
    val onShare: (String) -> Boolean = { false },
    val onAccount: () -> Unit = {},
    /** "Heb je al een code?" on the page for an app without an account: to the page to enter it. */
    val onEnterCode: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onResume: () -> Unit = {},
    val onForget: () -> Unit = {},
)

private const val DAY_MS = 86_400_000L
private const val MAX_DAYS_AHEAD = 14

@Composable
fun GroupPage(state: GroupUiState, context: GroupContext, actions: GroupActions, landscape: Boolean, entry: GroupEntry = GroupEntry.Join) {
    val step = state.step
    // the lobby of a phone that already lies on the rowing machine fits on one screen; everything else scrolls
    if (step is GroupStep.InLobby) return LobbyScreen(step.lobby, state.trouble, context, actions, landscape)
    PageBody {
        // the page of "Start groep" (make) and the page of "Code invullen" (join) are two pages, each with only its own part
        if (step is GroupStep.Start && entry is GroupEntry.Make) PageHeader(stringResource(Res.string.grp_make_page_title), null, landscape, stringResource(Res.string.nav_workouts), actions.onBack)
        else if (step is GroupStep.Start) PageHeader(stringResource(Res.string.grp_join_title), stringResource(Res.string.grp_join_intro), landscape, stringResource(Res.string.nav_workouts), actions.onBack)
        else PageHeader(stringResource(Res.string.grp_title), null, landscape, stringResource(Res.string.nav_workouts), actions.onBack)
        state.trouble?.let { Trouble(it) }
        when (step) {
            GroupStep.Start -> {
                state.resume?.let { Resume(groupWorkoutName(it, state.resumeLibraryId, state.resumeGame), state.busy, actions) }
                Start(state.busy, context, actions, landscape, entry)
            }
            is GroupStep.Invited -> Invited(step, state.busy, context, actions)
            is GroupStep.Over -> Over(step.why, actions)
            is GroupStep.InLobby -> Unit
        }
    }
}

@Composable
internal fun Trouble(trouble: GroupTrouble) {
    Card(radius = 22.dp, color = Palette.softHigh) { Txt(troubleText(trouble), 14) }
}

/** The app was closed while this phone was in a group. */
@Composable
private fun Resume(workoutName: String, busy: Boolean, actions: GroupActions) {
    Card(radius = 22.dp, color = Palette.softIn) {
        Txt(stringResource(Res.string.grp_resume_title), 17, weight = FontWeight.Bold)
        Muted(workoutName, Modifier.padding(top = 4.dp, bottom = 12.dp), size = 14)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(Res.string.grp_resume), actions.onResume, Modifier.weight(1f), ButtonStyle.PRIMARY, enabled = !busy, busy = busy)
            PillButton(stringResource(Res.string.grp_resume_no), actions.onForget, Modifier.weight(1f), ButtonStyle.OUTLINE, enabled = !busy)
        }
    }
}

@Composable
private fun Start(busy: Boolean, context: GroupContext, actions: GroupActions, landscape: Boolean, entry: GroupEntry) {
    var name by rememberSaveable { mutableStateOf(context.name) }
    // above TwoPane: that builds its two cards in another layout when the phone is turned, which would empty the code
    var code by rememberSaveable { mutableStateOf("") }
    // codes are digits; a code that is still in use from before has letters: the keyboard can be switched, and pasting works in both
    var letters by rememberSaveable { mutableStateOf(false) }
    if (entry is GroupEntry.Make) {
        Card(radius = 22.dp) {
            if (context.linked) {
                Make(name, { name = it }, busy, context, actions, preset = entry.choiceId)
            } else {
                Muted(stringResource(Res.string.grp_make_account), Modifier.padding(bottom = 12.dp), size = 13)
                PillButton(stringResource(Res.string.grp_to_account), actions.onAccount, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY)
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Muted(stringResource(Res.string.grp_have_code), size = 13)
                    Txt(
                        stringResource(Res.string.enter_code), 13, weight = FontWeight.Bold, decoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = actions.onEnterCode).heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 14.dp),
                    )
                }
            }
        }
        return
    }
    val join: @Composable () -> Unit = {
        Card(radius = 22.dp) {
            Field(stringResource(Res.string.grp_code), code, { code = it.take(MAX_INPUT) }, Modifier.padding(top = 10.dp), keyboardType = codeKeyboard(letters))
            Txt(
                stringResource(if (letters) Res.string.grp_code_digits else Res.string.grp_code_letters), 13, color = Palette.mute, decoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { letters = !letters }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 14.dp),
            )
            PillButton(
                stringResource(Res.string.grp_look), { actions.onLookup(code) }, Modifier.fillMaxWidth().padding(top = 12.dp), ButtonStyle.PRIMARY,
                enabled = code.isNotBlank() && !busy, busy = busy,
            )
            Muted(stringResource(Res.string.grp_join_no_account), Modifier.padding(top = 10.dp), size = 12)
        }
    }
    join()
}

@Composable
private fun Make(name: String, onName: (String) -> Unit, busy: Boolean, context: GroupContext, actions: GroupActions, preset: String? = null) {
    var chosenId by rememberSaveable { mutableStateOf(preset) }
    val chosen = context.choices.firstOrNull { it.id == chosenId }
    var picking by remember { mutableStateOf(false) }
    var planned by rememberSaveable { mutableStateOf(false) }
    fun localDay(ms: Long) = (ms + context.utcOffsetMinutes(ms) * 60_000L).floorDiv(DAY_MS)
    val today = localDay(context.nowMs)
    var day by rememberSaveable { mutableStateOf(today + 1) }
    var hour by rememberSaveable { mutableStateOf("19") }
    var minute by rememberSaveable { mutableStateOf("00") }
    var pickingDay by remember { mutableStateOf(false) }

    Muted(stringResource(Res.string.grp_workout), Modifier.padding(top = 10.dp, bottom = 4.dp))
    if (preset != null) {
        // chosen on the page of the workout or game: shown, not to be picked again
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(chosen?.let { choiceText(it) } ?: stringResource(Res.string.grp_choice_missing), 16, Modifier.weight(1f), FontWeight.Bold)
            Txt(
                stringResource(Res.string.grp_other_workout), 13, weight = FontWeight.Bold, decoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { picking = true }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 14.dp),
            )
        }
    } else PillButton(
        chosen?.let { choiceText(it) } ?: stringResource(Res.string.grp_pick),
        { picking = true }, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE,
    )
    Field(stringResource(Res.string.grp_name), name, { onName(it.take(MAX_NAME)) }, Modifier.padding(top = 10.dp))
    SegmentedControl(
        listOf(stringResource(Res.string.grp_now), stringResource(Res.string.grp_plan)), if (planned) 1 else 0, { planned = it == 1 },
        Modifier.padding(top = 12.dp),
    )
    var plannedAt: Long? = null
    if (planned) {
        val d = civilDateOf(day * DAY_MS)
        PillButton(dateLong(d, withYear = false), { pickingDay = true }, Modifier.fillMaxWidth().padding(top = 10.dp), ButtonStyle.OUTLINE)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(stringResource(Res.string.grp_hour), hour, { hour = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), numeric = true, selectAllOnFocus = true)
            Field(stringResource(Res.string.grp_minute), minute, { minute = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), numeric = true, selectAllOnFocus = true)
        }
        val h = hour.toIntOrNull()?.takeIf { it in 0..23 }
        val m = minute.toIntOrNull()?.takeIf { it in 0..59 }
        if (h != null && m != null) {
            val local = day * DAY_MS + h * 3_600_000L + m * 60_000L
            plannedAt = (local - context.utcOffsetMinutes(local) * 60_000L).takeIf { it > context.nowMs && it < context.nowMs + MAX_DAYS_AHEAD * DAY_MS }
        }
        if (plannedAt == null) Txt(stringResource(Res.string.grp_plan_invalid), 12, Modifier.padding(top = 6.dp), color = Palette.high)
    }
    // what the others see: of the game that is chosen (every game says it before anybody joins), else the note of a workout
    val chosenGame = (chosen?.ref as? GroupWorkoutRef.Game)?.let { nl.ergobuddy.core.group.Game.of(it.type, it.course, it.level, it.route, it.measure) }
    Muted(if (chosenGame != null) gameTexts(chosenGame).shared else stringResource(Res.string.grp_name_note), Modifier.padding(top = 10.dp), size = 12)
    Muted(stringResource(Res.string.grp_keep_starter), Modifier.padding(top = 4.dp), size = 12)
    PillButton(
        stringResource(Res.string.grp_make), { chosen?.let { actions.onCreate(name, it, plannedAt) } }, Modifier.fillMaxWidth().padding(top = 12.dp),
        ButtonStyle.PRIMARY, enabled = chosen != null && name.isNotBlank() && (!planned || plannedAt != null) && !busy, busy = busy,
    )
    if (picking) ModalCard({ picking = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Title(stringResource(Res.string.grp_pick), size = 20)
            for (choice in context.choices) {
                PillButton(
                    choiceText(choice), { chosenId = choice.id; picking = false },
                    Modifier.fillMaxWidth(), if (choice.id == chosenId) ButtonStyle.DARK else ButtonStyle.OUTLINE,
                )
            }
        }
    }
    if (pickingDay) DatePickDialog(
        stringResource(Res.string.grp_plan), day, today..(today + MAX_DAYS_AHEAD - 1), landscape = false, { pickingDay = false },
    ) { day = it; pickingDay = false }
}

@Composable
private fun choiceText(choice: GroupChoice): String {
    // the choice itself keeps the canonical name: that is what the group is made with
    val game = (choice.ref as? GroupWorkoutRef.Game)?.let { nl.ergobuddy.core.group.Game.of(it.type, it.course, it.level, it.route, it.measure) }
    val name = groupWorkoutName(choice.name, (choice.ref as? GroupWorkoutRef.Library)?.id, game)
    return if (choice.minutes > 0) "$name · ${stringResource(Res.string.grp_minutes, choice.minutes)}" else name
}

@Composable
private fun Invited(step: GroupStep.Invited, busy: Boolean, context: GroupContext, actions: GroupActions) {
    var name by rememberSaveable { mutableStateOf(context.name) }
    val invitation = step.invitation
    Card(radius = 22.dp) {
        Title(stringResource(Res.string.grp_invites, invitation.starterName), size = 22)
        Txt(groupWorkoutName(invitation.workoutName, step.preview?.libraryId, step.preview?.game), 17, Modifier.padding(top = 10.dp), weight = FontWeight.Bold)
        val game = step.preview?.game
        if (game == null) {
            Txt(stringResource(Res.string.grp_minutes, (invitation.seconds + 30) / 60), 14)
            step.preview?.let { WorkoutPreview(it, Modifier.padding(top = 10.dp).height(130.dp)) }
        } else {
            val texts = gameTexts(game)
            if (texts.winner.isNotEmpty()) Txt(texts.winner, 15, color = Palette.good)
            Txt(texts.rules, 14)
        }
        Muted(beginText(invitation.plannedAtMs, invitation.starterName, context), Modifier.padding(top = 4.dp), size = 13)
        Muted(stringResource(Res.string.grp_warm_up), size = 13)
        Field(stringResource(Res.string.grp_name), name, { name = it.take(MAX_NAME) }, Modifier.padding(top = 12.dp))
        Muted(if (game != null) gameTexts(game).shared else stringResource(Res.string.grp_name_note), Modifier.padding(top = 8.dp), size = 12)
        PillButton(
            stringResource(Res.string.grp_join), { actions.onJoin(name) }, Modifier.fillMaxWidth().padding(top = 12.dp), ButtonStyle.PRIMARY,
            enabled = name.isNotBlank() && !busy, busy = busy,
        )
        PillButton(stringResource(Res.string.grp_other), actions.onDismiss, Modifier.fillMaxWidth().padding(top = 8.dp), ButtonStyle.GHOST)
    }
}

@Composable
private fun beginText(plannedAtMs: Long?, starter: String, context: GroupContext): String {
    if (plannedAtMs == null) return stringResource(Res.string.grp_begin_starter, starter)
    val offset = context.utcOffsetMinutes(plannedAtMs)
    return stringResource(Res.string.grp_begin, dateLong(civilDateOf(plannedAtMs, offset)), clock(plannedAtMs, offset))
}

@Composable
internal fun Member(member: LobbyMember, canRemove: Boolean, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MemberDot(member.letters, member.colour)
        Txt(if (member.self) stringResource(Res.string.grp_you, member.name) else member.name, 15, Modifier.weight(1f), weight = FontWeight.Bold)
        if (member.starter) Badge(stringResource(Res.string.grp_starter))
        when {
            member.left -> Badge(stringResource(Res.string.grp_left))
            member.away -> Badge(stringResource(Res.string.grp_away))
            member.rowerConnected -> Badge(stringResource(Res.string.grp_erg_ok), bg = Palette.good, fg = Color.White)
            else -> Badge(stringResource(Res.string.grp_erg_search))
        }
        if (canRemove) {
            val label = stringResource(Res.string.grp_remove_member, member.name)
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.CLOSE, 16.dp, Palette.subtle) }
        }
    }
}

@Composable
internal fun Confirm(text: String, action: String, onDismiss: () -> Unit, style: ButtonStyle = ButtonStyle.DANGER, onConfirm: () -> Unit) {
    ModalCard(onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(text, 16, weight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                PillButton(stringResource(Res.string.cancel), onDismiss, style = ButtonStyle.OUTLINE, height = 40.dp)
                PillButton(action, onConfirm, style = style, height = 48.dp)
            }
        }
    }
}

@Composable
private fun Over(why: GroupOver, actions: GroupActions) {
    Card(radius = 22.dp) {
        Title(stringResource(Res.string.grp_over_title), size = 20)
        Txt(
            stringResource(
                when (why) {
                    GroupOver.FULL -> Res.string.grp_over_full
                    GroupOver.REMOVED -> Res.string.grp_over_removed
                    GroupOver.EXPIRED -> Res.string.grp_over_expired
                    GroupOver.REPLACED -> Res.string.grp_over_replaced
                    GroupOver.LOST -> Res.string.grp_over_lost
                },
            ),
            14, Modifier.padding(top = 6.dp, bottom = 12.dp),
        )
        PillButton(stringResource(Res.string.grp_close_message), actions.onDismiss, Modifier.fillMaxWidth(), ButtonStyle.DARK)
    }
}

@Composable
private fun troubleText(trouble: GroupTrouble): String = stringResource(
    when (trouble) {
        GroupTrouble.OFF -> Res.string.grp_err_off
        GroupTrouble.UNKNOWN_CODE -> Res.string.grp_err_code
        GroupTrouble.CLOSED -> Res.string.grp_err_closed
        GroupTrouble.NOT_LINKED -> Res.string.grp_err_linked
        GroupTrouble.FORBIDDEN -> Res.string.grp_err_forbidden
        GroupTrouble.BAD_NAME -> Res.string.grp_err_name
        GroupTrouble.REFUSED -> Res.string.grp_err_refused
        GroupTrouble.TOO_MANY -> Res.string.grp_err_many
        GroupTrouble.APP_TOO_OLD -> Res.string.grp_err_old
        GroupTrouble.OFFLINE -> Res.string.grp_err_offline
        GroupTrouble.SERVER -> Res.string.grp_err_server
    },
)

/** `Gepland: vrijdag 25 december om 20:00`. */
@Composable
internal fun plannedText(plannedAtMs: Long, context: GroupContext): String {
    val offset = context.utcOffsetMinutes(plannedAtMs)
    return stringResource(Res.string.grp_planned, dateLong(civilDateOf(plannedAtMs, offset)), clock(plannedAtMs, offset))
}

/** `19:30` in local time. */
internal fun clock(epochMs: Long, utcOffsetMinutes: Int): String {
    val minutes = ((epochMs / 60_000 + utcOffsetMinutes) % 1440 + 1440) % 1440
    return "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"
}

private const val MAX_INPUT = 100

/** The keyboard of the code field: numbers, or the normal one for a code with letters. */
internal fun codeKeyboard(letters: Boolean): androidx.compose.ui.text.input.KeyboardType =
    if (letters) androidx.compose.ui.text.input.KeyboardType.Text else androidx.compose.ui.text.input.KeyboardType.Number
private const val MAX_NAME = 20
