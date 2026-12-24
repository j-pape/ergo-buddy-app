package nl.ergobuddy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.storage.importing.ImportKind
import nl.ergobuddy.storage.importing.ImportReport
import nl.ergobuddy.storage.importing.SkipReason
import nl.ergobuddy.storage.importing.Skipped
import nl.ergobuddy.storage.sync.LinkResult
import nl.ergobuddy.ui.account.AccountActions
import nl.ergobuddy.ui.account.AccountPage
import nl.ergobuddy.ui.account.ImportActions
import nl.ergobuddy.ui.account.ImportPage
import nl.ergobuddy.ui.account.ImportUiState
import nl.ergobuddy.ui.app.LocalAccountAvailable
import nl.ergobuddy.ui.app.NavItem
import nl.ergobuddy.ui.app.NavShell
import nl.ergobuddy.ui.app.SettingsPage
import nl.ergobuddy.ui.settings.SettingsChips
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** The account and import screens inside the shell at the size of the reference phone, in both orientations, to look at. */
class AccountPagesScreenshotTest {
    private val dir = File(System.getProperty("ergobuddy.screenshotDir") ?: "build/screenshots", "account")

    private val account = AccountActions({}, {}, {}, {})
    private val import = ImportActions({}, {}, {}, {})

    private fun shot(name: String, content: @Composable (landscape: Boolean) -> Unit) {
        for (landscape in listOf(true, false)) {
            ReferencePhone.shot(dir, name, landscape) {
                CompositionLocalProvider(LocalAccountAvailable provides true) {
                    NavShell(NavItem.SETTINGS, {}) { l ->
                        if (l) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SettingsChips(SettingsPage.ACCOUNT, {})
                                content(true)
                            }
                        } else {
                            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) { content(false) }
                        }
                    }
                }
            }
            assertTrue(File(dir, "$name${if (landscape) "" else "-staand"}.png").length() > 5_000)
        }
    }

    @Test fun notLinked() = shot("account-koppelen") { AccountPage(AccountUiState(), account, it, { 60 }, {}) }

    @Test fun wrongCode() = shot("account-code-fout") { AccountPage(AccountUiState(linkProblem = LinkResult.CodeRejected), account, it, { 60 }, {}) }

    @Test fun linkedWithTheQuestion() = shot("account-gekoppeld") {
        val status = AccountStatus(AccountStatus.State.LINKED, "Sanne de Vries", false, 1_797_845_400_000, null, pending = 2, undecidedSessions = 4)
        AccountPage(AccountUiState(status), account, it, { 60 }, {})
    }

    @Test fun importPreview() = shot("import-voorbeeld") {
        val report = ImportReport.Imported(
            2, mapOf(ImportKind.SESSION to 12, ImportKind.FAVORITE to 3), emptyMap(),
            listOf(Skipped(ImportKind.PROFILE, "Sanne", SkipReason.LOCAL_KEPT), Skipped(ImportKind.DEVICE, "S4", SkipReason.ALREADY_PRESENT)),
        )
        ImportPage(ImportUiState.Preview("ergo-buddy-2026-12-22.json", report, false, true), import, it, {})
    }
}
