package nl.ergobuddy.ui.plan

import nl.ergobuddy.core.language.Language
import nl.ergobuddy.ui.components.LocalLanguage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.storage.PlanEntity
import nl.ergobuddy.ui.account.syncProblemText
import nl.ergobuddy.ui.components.*
import nl.ergobuddy.ui.components.rememberHeld
import nl.ergobuddy.ui.settings.ModalCard
import nl.ergobuddy.ui.theme.Palette
import org.jetbrains.compose.resources.stringResource

/**
 * The schedules of the account that can be started: made on the website, or on another phone. [replacing]: a plan is running, which stops when one of
 * these starts. [today] and [nextMonday] are the two days the start dialog offers.
 */
@Composable
fun ScheduleOffers(offers: List<ScheduleOffer>, replacing: Boolean, actions: PlanActions) {
    if (offers.isEmpty()) return
    // kept over the turn of the phone: the portrait and landscape pages are built apart
    val held = rememberHeld("plan-offer-asking")
    val asking = offers.firstOrNull { it.remoteId == held.value }
    Card(Modifier.fillMaxWidth(), radius = 22.dp) {
        Column(Modifier.fillMaxWidth()) {
        Txt(stringResource(Res.string.plan_offers_title), 18, weight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            for (offer in offers) OfferRow(offer) { held.value = offer.remoteId }
        }
        }
    }
    asking?.let { offer ->
        ModalCard({ held.clear() }) {
            ScheduleStartQuestion(
                offer, replacing, onCancel = { held.clear() },
                onStart = { monday -> held.clear(); actions.startSchedule(offer.remoteId, monday) },
            )
        }
    }
}

/** What starting a schedule of the account asks: from today or from next Monday (or take it over from the other phone). */
@Composable
fun ScheduleStartQuestion(offer: ScheduleOffer, replacing: Boolean, onCancel: () -> Unit, onStart: (nextMonday: Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt(stringResource(Res.string.plan_offer_dialog_title), 19, weight = FontWeight.Bold)
        Txt(offer.name, 15, weight = FontWeight.Bold)
        Muted(offerMeta(offer.weeks, offer.trainings), size = 13)
        if (replacing) Txt(stringResource(Res.string.plan_offer_replace), 13, color = Palette.high)
        if (offer.elsewhere) {
            Muted(stringResource(Res.string.plan_offer_elsewhere), size = 13)
            PillButton(stringResource(Res.string.plan_offer_takeover), { onStart(false) }, Modifier.fillMaxWidth().padding(top = 4.dp), ButtonStyle.PRIMARY, height = 48.dp)
        } else {
            Muted(stringResource(Res.string.plan_offer_race_note), size = 12)
            PillButton(stringResource(Res.string.plan_offer_today), { onStart(false) }, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, height = 48.dp)
            PillButton(stringResource(Res.string.plan_offer_monday), { onStart(true) }, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 48.dp)
        }
        PillButton(stringResource(Res.string.cancel), onCancel, Modifier.fillMaxWidth(), ButtonStyle.OUTLINE, height = 40.dp)
    }
}

@Composable
private fun OfferRow(offer: ScheduleOffer, onStart: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Txt(offer.name, 15, weight = FontWeight.Bold)
        Muted(offerMeta(offer.weeks, offer.trainings), size = 13)
        when {
            !offer.readable -> Muted(stringResource(Res.string.plan_offer_unreadable), size = 12)
            offer.runningHere -> Muted(stringResource(Res.string.plan_offer_running), size = 12)
            else -> {
                if (offer.elsewhere) Muted(stringResource(Res.string.plan_offer_elsewhere), size = 12)
                PillButton(
                    stringResource(if (offer.elsewhere) Res.string.plan_offer_takeover else Res.string.plan_offer_start), onStart,
                    Modifier.padding(top = 6.dp), ButtonStyle.OUTLINE, height = 40.dp,
                )
            }
        }
    }
}

/** What waits for the user's choice at the account: another phone runs the schedule, or the account has a newer version of it. */
@Composable
fun ScheduleRemoteCard(plan: ActivePlan, actions: PlanActions, syncProblem: nl.ergobuddy.storage.sync.SyncResult? = null) {
    when (plan.remoteState) {
        PlanEntity.REMOTE_OTHER_PHONE -> Card(radius = 20.dp, color = Palette.chip) {
            Txt(stringResource(Res.string.plan_elsewhere_title), 15, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.plan_elsewhere_text), Modifier.padding(top = 2.dp, bottom = 8.dp), 13)
            PillButton(stringResource(Res.string.plan_elsewhere_button), actions.takeOver, style = ButtonStyle.PRIMARY, height = 44.dp)
        }
        PlanEntity.REMOTE_CONFLICT, PlanEntity.REMOTE_TAKE_ACCOUNT -> Card(radius = 20.dp, color = Palette.chip) {
            val waiting = plan.remoteState == PlanEntity.REMOTE_TAKE_ACCOUNT
            Txt(stringResource(Res.string.plan_conflict_title), 15, weight = FontWeight.Bold)
            Muted(stringResource(Res.string.plan_conflict_text), Modifier.padding(top = 2.dp, bottom = 8.dp), 13)
            // "Mijn schema houden" is possible while the other choice waits: it replaces it
            PillButton(stringResource(Res.string.plan_conflict_keep), actions.keepMine, Modifier.fillMaxWidth(), ButtonStyle.PRIMARY, height = 44.dp)
            PillButton(
                stringResource(if (waiting) Res.string.acc_syncing else Res.string.plan_conflict_take), actions.takeAccountVersion,
                Modifier.fillMaxWidth().padding(top = 8.dp), ButtonStyle.OUTLINE, height = 44.dp, enabled = !waiting, busy = waiting,
            )
            // a sync that failed gives up the choice; the same message as on the account page
            if (!waiting && syncProblem != null) Txt(syncProblemText(syncProblem), 12, Modifier.padding(top = 6.dp), color = Palette.high)
        }
        else -> Unit
    }
}

@Composable
private fun offerMeta(weeks: Int, sessions: Int): String {
    val english = LocalLanguage.current == Language.ENGLISH
    val res = when {
        english && weeks == 1 && sessions == 1 -> Res.string.plan_offer_meta_one_each
        english && weeks == 1 -> Res.string.plan_offer_meta_one_week
        english && sessions == 1 -> Res.string.plan_offer_meta_one_session
        else -> Res.string.plan_offer_meta
    }
    return stringResource(res, weeks, sessions)
}
