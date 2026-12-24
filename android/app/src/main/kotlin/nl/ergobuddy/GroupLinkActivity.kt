package nl.ergobuddy

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Takes a join link of a group workout, hands the code to the group and shows the app: the running one is brought to the front as it is, so a workout
 * in progress is not disturbed. Draws nothing itself.
 */
class GroupLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent?.dataString
        val groups = AppGraph.get(this).groups
        if (link != null && groups != null) {
            groups.openLink(link)
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
