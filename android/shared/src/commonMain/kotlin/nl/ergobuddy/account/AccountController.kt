package nl.ergobuddy.account

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import nl.ergobuddy.core.session.SessionRecord
import nl.ergobuddy.core.session.SessionSink
import nl.ergobuddy.shared.resources.*
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.ui.plan.title
import org.jetbrains.compose.resources.getString
import nl.ergobuddy.storage.AppData
import nl.ergobuddy.storage.sync.DeviceInfo
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.storage.sync.SyncApi
import nl.ergobuddy.storage.sync.SyncResult

/** What the account screen shows. */
data class AccountUiState(
    val status: AccountStatus = AccountStatus(),
    val linking: Boolean = false,
    val syncing: Boolean = false,
    /** Why the last attempt to link did not work. */
    val linkProblem: LinkResult? = null,
    /** How the last sync ended, when the user should know (null after a good one). */
    val syncProblem: SyncResult? = null,
)

/**
 * The app's side of the optional account: linking, unlinking and when to synchronise. There is one per process (the engine only lets one sync run at
 * a time within itself) and its [scope] outlives the screens. Sync runs after a finished workout, on app start and when asked for; there is no
 * timer and no background service. Nothing goes over the network while the app is not linked, except linking itself.
 */
class AccountController(
    private val data: AppData,
    api: SyncApi,
    device: DeviceInfo,
    clock: () -> Long,
    private val scope: CoroutineScope,
    /** Schedules of the account (`-PschedulesEnabled`): received, run and sent. Off: the sync does not touch them. */
    val schedulesEnabled: Boolean = false,
    utcOffsetMinutes: (Long) -> Int = { 0 },
) {
    private val engine = data.syncEngine(api, device, clock, schedulesEnabled, utcOffsetMinutes, ::scheduleName)
    private val _state = MutableStateFlow(AccountUiState())
    val state: StateFlow<AccountUiState> = _state.asStateFlow()

    private val requests = SyncRequests()

    init {
        scope.launch { data.account.observeChanges().collect { refresh() } }
        scope.launch {
            while (true) runSync(requests.next())
        }
    }

    /** What the account lists a plan as: what the Schema tab shows under its title, for example "Sneller op 2000 m · 8 weken". */
    private suspend fun scheduleName(running: nl.ergobuddy.core.plan.RunningPlan): String {
        val weeks = running.plan.weeks.size
        val length = if (weeks == 1) getString(Res.string.plan_chip_week) else getString(Res.string.plan_chip_weeks, weeks)
        return getString(Res.string.plan_subtitle, getString(running.plan.request.goal.title()), length)
    }

    /** The answer to the question whether schedules may go to the account. */
    fun setSchedulesConsent(consent: Boolean, wipe: Boolean = false) {
        scope.launch {
            data.account.setSchedulesConsent(consent, wipe)
            refresh()
            // yes: what waited is sent; no with deleting: the account is told to delete
            if (consent || wipe) requestSync()
        }
    }

    suspend fun refresh() {
        engine.checkToken()
        val status = data.account.status()
        _state.update { it.copy(status = status) }
    }

    /** Synchronises soon if linked; [forced] does not wait out an earlier failure ("Nu synchroniseren"). */
    fun requestSync(forced: Boolean = false) = requests.request(forced)

    private suspend fun runSync(forced: Boolean) {
        if (data.account.status().state != AccountStatus.State.LINKED) {
            refresh()
            return
        }
        _state.update { it.copy(syncing = true) }
        val result = try {
            engine.sync(forced)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // a problem on the phone (storage); the next request tries again
            null
        }
        val problem = result.takeIf { it is SyncResult.Failed || it == SyncResult.UpgradeRequired || it is SyncResult.Waiting }
        refresh()
        _state.update { it.copy(syncing = false, syncProblem = problem) }
    }

    /** [input] is the typed code (or the content of the QR code). */
    fun link(input: String) {
        if (_state.value.linking) return
        _state.update { it.copy(linking = true, linkProblem = null, syncProblem = null) }
        scope.launch {
            val result = try {
                engine.link(input)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                LinkResult.Unavailable
            }
            refresh()
            _state.update { it.copy(linking = false, linkProblem = result.takeIf { r -> r !is LinkResult.Linked }) }
            if (result is LinkResult.Linked) requestSync()
        }
    }

    fun unlink() {
        scope.launch {
            engine.unlink()
            _state.update { it.copy(linkProblem = null, syncProblem = null) }
            refresh()
        }
    }

    /** The answer to the question about sessions from before the app recorded whether they were a demo. */
    fun decideOlderSessions(send: Boolean) {
        scope.launch {
            data.account.decideOlderSessions(send)
            refresh()
            if (send) requestSync()
        }
    }

    /** Stores a finished workout through [sink] and then synchronises. */
    fun syncingSink(sink: SessionSink): SessionSink = object : SessionSink {
        override suspend fun save(record: SessionRecord): Long = sink.save(record).also { requestSync() }
    }
}
