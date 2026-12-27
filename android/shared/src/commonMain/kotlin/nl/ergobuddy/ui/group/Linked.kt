package nl.ergobuddy.ui.group

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import nl.ergobuddy.AppHost
import nl.ergobuddy.storage.AccountStatus

/** Whether the app is linked to an account, which making a group needs; the start pages show it on their "Start groep" button. */
@Composable
fun hostLinked(host: AppHost): Boolean {
    val account = host.account ?: return false
    LaunchedEffect(account) { account.refresh() }
    val state by account.state.collectAsState()
    return state.status?.state == AccountStatus.State.LINKED
}
