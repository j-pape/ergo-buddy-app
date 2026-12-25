package nl.ergobuddy.ui.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.account.AccountController
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.core.profile.civilDateOf
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.storage.sync.SyncResult
import nl.ergobuddy.ui.ACCOUNT_DELETE_URL
import nl.ergobuddy.ui.app.LocalSchedulesEnabled
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.settings.PageBody
import nl.ergobuddy.ui.settings.PageHeader
import nl.ergobuddy.ui.settings.PrivacyStatementLink
import nl.ergobuddy.ui.settings.TwoPane
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/** The actions of the account page. */
data class AccountActions(
    val onLink: (String) -> Unit,
    val onUnlink: () -> Unit,
    val onSync: () -> Unit,
    val onOlderSessions: (send: Boolean) -> Unit,
    /** Opens the website's privacy statement; false when there is no browser. */
    val onStatement: () -> Boolean = { false },
    /** Opens the website's page on deleting the account; false when there is no browser. */
    val onDeleteAccount: () -> Boolean = { false },
    /** Schedules of the account are switched on in this build. */
    val schedulesEnabled: Boolean = false,
    val onSchedulesConsent: (consent: Boolean, wipe: Boolean) -> Unit = { _, _ -> },
)

/** Settings > Account. [controller] null = this platform cannot link. */
@Composable
fun AccountRoute(
    controller: AccountController?, landscape: Boolean, utcOffsetMinutes: (Long) -> Int, onBack: () -> Unit, onStatement: () -> Boolean = { false },
    onDeleteAccount: () -> Boolean = { false },
) {
    if (controller == null) {
        PageBody {
            PageHeader(stringResource(Res.string.set_account), null, landscape, stringResource(Res.string.nav_settings), onBack)
            Card(radius = 22.dp) { Muted(stringResource(Res.string.acc_unavailable), size = 14) }
        }
        return
    }
    val state by controller.state.collectAsState()
    LaunchedEffect(controller) { controller.refresh() }
    val actions = AccountActions(
        controller::link, controller::unlink, { controller.requestSync(forced = true) }, controller::decideOlderSessions, onStatement, onDeleteAccount,
        controller.schedulesEnabled, controller::setSchedulesConsent,
    )
    AccountPage(state, actions, landscape, utcOffsetMinutes, onBack)
}

/** Key of the link code that is kept while the phone is turned (see HeldState); it is removed when the code has been used or the page is left. */
const val ACCOUNT_CODE_KEY = "account.code"

@Composable
fun AccountPage(state: AccountUiState, actions: AccountActions, landscape: Boolean, utcOffsetMinutes: (Long) -> Int, onBack: () -> Unit) {
    // a used code must not come back: once the account is linked it is removed from what is kept
    val held = nl.ergobuddy.ui.components.LocalHeldState.current
    androidx.compose.runtime.LaunchedEffect(state.status.state) { if (state.status.state == AccountStatus.State.LINKED) held?.values?.remove(ACCOUNT_CODE_KEY) }
    PageBody {
        PageHeader(stringResource(Res.string.set_account), stringResource(Res.string.set_account_sub), landscape, stringResource(Res.string.nav_settings), onBack)
        if (state.status.state == AccountStatus.State.LINKED) Linked(state, actions, landscape, utcOffsetMinutes) else NotLinked(state, actions, landscape)
    }
}

@Composable
private fun NotLinked(state: AccountUiState, actions: AccountActions, landscape: Boolean) {
    if (state.status.state == AccountStatus.State.REVOKED) Card(radius = 22.dp, color = Palette.softHigh) { Txt(stringResource(Res.string.acc_revoked), 14) }
    var code by nl.ergobuddy.ui.components.rememberHeld(ACCOUNT_CODE_KEY)
    TwoPane(landscape, 1f, 1f, left = {
        Card(radius = 22.dp) {
            Txt(stringResource(Res.string.acc_link_title), 16, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.acc_link_help), Modifier.padding(top = 2.dp, bottom = 12.dp), size = 12)
            Field(stringResource(Res.string.acc_code_label), code, { code = it.take(MAX_INPUT) }, numeric = true, error = state.linkProblem != null)
            if (code.isEmpty()) Muted(stringResource(Res.string.acc_code_hint), size = 11)
            state.linkProblem?.let { Txt(linkProblemText(it), 12, Modifier.padding(top = 8.dp), color = Palette.high) }
            PillButton(
                stringResource(if (state.linking) Res.string.acc_linking else Res.string.acc_link), { actions.onLink(code) },
                Modifier.fillMaxWidth().padding(top = 12.dp), ButtonStyle.PRIMARY, enabled = code.isNotBlank() && !state.linking, busy = state.linking,
            )
        }
    }, right = { Explanation(actions.onStatement) })
}

/** What goes where, before the user links. */
@Composable
private fun Explanation(onStatement: () -> Boolean) {
    Card(radius = 22.dp) {
        Txt(stringResource(Res.string.acc_intro_title), 16, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.acc_intro), Modifier.padding(top = 2.dp, bottom = 10.dp), size = 12)
        Muted(stringResource(Res.string.acc_sent_title), size = 11)
        val schedules = LocalSchedulesEnabled.current
        val sent = listOf(Res.string.acc_sent_sessions, Res.string.acc_sent_profile, Res.string.acc_sent_changes) +
            (if (schedules) listOf(Res.string.acc_sent_schedules) else emptyList()) + listOf(Res.string.acc_sent_heart, Res.string.acc_sent_phone)
        for (line in sent) Line(stringResource(line))
        Muted(stringResource(Res.string.acc_received_title), Modifier.padding(top = 8.dp), size = 11)
        Line(stringResource(if (schedules) Res.string.acc_received_schedules else Res.string.acc_received))
        Muted(stringResource(if (schedules) Res.string.acc_never_schedules else Res.string.acc_never), Modifier.padding(top = 8.dp), size = 12)
        PrivacyStatementLink(onStatement, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Line(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlyphIcon(Glyph.CHECK, 14.dp, Palette.good)
        Txt(text, 13, Modifier.weight(1f))
    }
}

@Composable
private fun Linked(state: AccountUiState, actions: AccountActions, landscape: Boolean, utcOffsetMinutes: (Long) -> Int) {
    var askUnlink by remember { mutableStateOf(false) }
    val status = state.status
    if (status.undecidedSessions > 0) Card(radius = 22.dp, color = Palette.chip) {
        Txt(stringResource(Res.string.acc_older_title), 16, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.acc_older_text, status.undecidedSessions), Modifier.padding(top = 2.dp, bottom = 12.dp), size = 12)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(Res.string.acc_older_send), { actions.onOlderSessions(true) }, height = 40.dp)
            PillButton(stringResource(Res.string.acc_older_skip), { actions.onOlderSessions(false) }, style = ButtonStyle.OUTLINE, height = 40.dp)
        }
    }
    if (actions.schedulesEnabled) SchedulesConsent(status, actions)
    TwoPane(landscape, 1f, 1f, left = {
        Card(radius = 22.dp) {
            Txt(stringResource(Res.string.acc_linked_to, status.accountName.orEmpty()), 16, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.acc_linked_check), Modifier.padding(top = 2.dp, bottom = 12.dp), size = 12)
            PillButton(stringResource(Res.string.acc_unlink), { askUnlink = true }, Modifier.fillMaxWidth(), ButtonStyle.DANGER_OUTLINE)
            DeleteAccountRow(actions.onDeleteAccount)
            PrivacyStatementLink(actions.onStatement, Modifier.padding(top = 8.dp))
        }
    }, right = {
        Card(radius = 22.dp) {
            Txt(stringResource(Res.string.acc_sync_title), 16, weight = FontWeight.Bold)
            val last = status.lastSyncAt
            Muted(
                if (last == null) stringResource(Res.string.acc_sync_never)
                else stringResource(Res.string.acc_sync_last, dateLong(civilDateOf(last, utcOffsetMinutes(last))), timeOfDay(last, utcOffsetMinutes(last))),
                Modifier.padding(top = 2.dp), size = 12,
            )
            if (status.pending > 0) Muted(stringResource(Res.string.acc_sync_pending, status.pending), size = 12)
            if (status.rejected > 0) Txt(stringResource(Res.string.acc_sync_rejected, status.rejected), 12, color = Palette.high)
            if (!status.heartRateConsent) Muted(stringResource(Res.string.acc_no_heart), Modifier.padding(top = 4.dp), size = 12)
            state.syncProblem?.let { Txt(syncProblemText(it), 12, Modifier.padding(top = 6.dp), color = Palette.high) }
            PillButton(
                stringResource(if (state.syncing) Res.string.acc_syncing else Res.string.acc_sync_now), actions.onSync,
                Modifier.fillMaxWidth().padding(top = 12.dp), ButtonStyle.DARK, icon = Glyph.REFRESH, enabled = !state.syncing, busy = state.syncing,
            )
            Muted(stringResource(Res.string.acc_sync_auto), Modifier.padding(top = 6.dp), size = 11)
        }
    })
    if (askUnlink) ModalCard({ askUnlink = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt(stringResource(Res.string.acc_unlink_title), 19, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.acc_unlink_text), size = 13)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                PillButton(stringResource(Res.string.cancel), { askUnlink = false }, style = ButtonStyle.OUTLINE, height = 40.dp)
                PillButton(stringResource(Res.string.acc_unlink), { askUnlink = false; actions.onUnlink() }, style = ButtonStyle.DANGER, height = 40.dp)
            }
        }
    }
}

/** Deleting the account is done on the website; this only opens that page. */
@Composable
private fun DeleteAccountRow(onDelete: () -> Boolean) {
    var failed by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 40.dp).clickable(role = Role.Button) { failed = !onDelete() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(stringResource(Res.string.acc_delete), 14, Modifier.weight(1f))
        GlyphIcon(Glyph.EXTERNAL, 14.dp, Palette.mute)
    }
    if (failed) Muted(ACCOUNT_DELETE_URL, size = 12)
}

/** Whether schedules go to the account: a switch. Switching off asks whether what the account holds must be deleted too. */
@Composable
private fun SchedulesConsent(status: AccountStatus, actions: AccountActions) {
    val off = rememberHeld("account-schedules-off")
    Card(radius = 22.dp) {
        Txt(stringResource(Res.string.acc_schedules_title), 16, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.acc_schedules_question_text), Modifier.padding(top = 2.dp, bottom = 10.dp), size = 12)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Txt(stringResource(Res.string.acc_schedules_switch), 14, Modifier.weight(1f))
            Toggle(status.schedulesConsent, { if (it) actions.onSchedulesConsent(true, false) else off.value = "1" })
        }
        if (status.schedulesLimited) Txt(stringResource(Res.string.acc_schedules_limit), 12, Modifier.padding(top = 8.dp), color = Palette.high)
    }
    if (off.value == "1") ModalCard({ off.clear() }) {
        SchedulesOffQuestion({ off.clear(); actions.onSchedulesConsent(false, true) }, { off.clear(); actions.onSchedulesConsent(false, false) }, { off.clear() })
    }
}

/** The question when schedules are switched off: delete what the account holds of them too, or leave it. */
@Composable
fun SchedulesOffQuestion(onWipe: () -> Unit, onKeep: () -> Unit, onCancel: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt(stringResource(Res.string.acc_schedules_off_title), 19, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.acc_schedules_off_text), size = 13)
        PillButton(stringResource(Res.string.acc_schedules_off_wipe), onWipe, Modifier.fillMaxWidth(), ButtonStyle.DANGER, height = 44.dp)
        PillButton(stringResource(Res.string.acc_schedules_off_keep), onKeep, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 44.dp)
        PillButton(stringResource(Res.string.cancel), onCancel, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 40.dp)
    }
}

/** "Schema's meesturen?", asked after linking (and once for a phone that was linked already): Ja sends schedules, Nee never asks again. */
@Composable
fun SchedulesQuestion(onAnswer: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt(stringResource(Res.string.acc_schedules_question_title), 19, weight = FontWeight.Bold)
        Muted(stringResource(Res.string.acc_schedules_question_text), size = 13)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
            PillButton(stringResource(Res.string.acc_schedules_no), { onAnswer(false) }, style = ButtonStyle.OUTLINE, height = 44.dp)
            PillButton(stringResource(Res.string.acc_schedules_yes), { onAnswer(true) }, style = ButtonStyle.PRIMARY, height = 44.dp)
        }
    }
}

@Composable
private fun linkProblemText(problem: LinkResult): String = stringResource(
    when (problem) {
        LinkResult.InvalidCode -> Res.string.acc_err_invalid
        LinkResult.CodeRejected -> Res.string.acc_err_rejected
        is LinkResult.TooManyAttempts -> Res.string.acc_err_attempts
        LinkResult.UpgradeRequired -> Res.string.acc_err_update
        LinkResult.Unavailable, is LinkResult.Linked -> Res.string.acc_err_unavailable
    },
)

@Composable
internal fun syncProblemText(problem: SyncResult): String = stringResource(
    when (problem) {
        is SyncResult.Waiting -> Res.string.acc_sync_waiting
        SyncResult.UpgradeRequired -> Res.string.acc_sync_update
        else -> Res.string.acc_sync_failed
    },
)

/** Room for a pasted code with a dash, or the address in the QR code. */
private const val MAX_INPUT = 60

/** `09:12` in local time. */
private fun timeOfDay(epochMs: Long, utcOffsetMinutes: Int): String {
    val minutes = ((epochMs / 60_000 + utcOffsetMinutes) % 1440 + 1440) % 1440
    return "${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"
}
