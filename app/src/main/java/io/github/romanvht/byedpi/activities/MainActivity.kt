package io.github.romanvht.byedpi.activities

import android.app.Activity
import android.os.Bundle
import io.github.romanvht.byedpi.utility.dashboardIntent

/** Compatibility for explicit pending intents retained by Android after an update. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(dashboardIntent(this))
        finish()
    }
}
