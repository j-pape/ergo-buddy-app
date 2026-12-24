package nl.ergobuddy.ui

import androidx.compose.ui.ExperimentalComposeUiApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import nl.ergobuddy.account.AccountUiState
import nl.ergobuddy.storage.AccountStatus
import nl.ergobuddy.testing.ViewModelTestBase
import nl.ergobuddy.ui.account.AccountActions
import nl.ergobuddy.ui.account.AccountPage

/** "Account verwijderen" stands where the linked account is shown, and only there; it opens the website. */
@OptIn(ExperimentalComposeUiApi::class)
class AccountDeleteRowTest : ViewModelTestBase() {
    @Test
    fun theRowOpensTheWebsiteForALinkedAccount() {
        for ((link, shown) in listOf(AccountStatus.State.LINKED to true, AccountStatus.State.NOT_LINKED to false)) {
            var opened = 0
            val state = AccountUiState(status = AccountStatus(state = link, accountName = "Sanne"))
            val ui = UiHarness { AccountPage(state, AccountActions({}, {}, {}, {}, onDeleteAccount = { opened++; true }), false, { 60 }, {}) }
            try {
                ui.frames()
                val row = ui.findText("Account verwijderen")
                if (shown) {
                    ui.click(assertNotNull(row))
                    assertEquals(1, opened)
                } else assertNull(row)
            } finally {
                ui.close()
            }
        }
        assertEquals("https://ergo-buddy.nl/account-verwijderen", ACCOUNT_DELETE_URL)
    }
}
