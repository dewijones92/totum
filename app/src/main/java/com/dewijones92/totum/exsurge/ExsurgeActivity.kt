package com.dewijones92.totum.exsurge

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.parts.PartOnScreen
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.settings.ExsurgeSettingsScreen

class ExsurgeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val exsurge = (application as TotumApplication).container.exsurge
        val from = intent.getStringExtra(EXTRA_FROM) ?: intent.action ?: "unknown"
        Diag.log(ExsurgeController.TAG, "dewidebug exsurge screen opened from=$from")
        onBackPressedDispatcher.addCallback(this) { leaveToTotum(via = "system back") }
        setContent {
            TotumTheme {
                PartOnScreen(TotumPart.EXSURGE) {
                    ExsurgeSettingsScreen(
                        exsurge,
                        onBack = { leaveToTotum(via = "screen back") },
                        modifier = Modifier.safeDrawingPadding(),
                    )
                }
            }
        }
    }

    private fun leaveToTotum(via: String) {
        if (!intent.getBooleanExtra(EXTRA_BACK_TO_TOTUM, true)) {
            Diag.log(ExsurgeController.TAG, "dewidebug exsurge back ($via) -> where it was opened from")
            return finish()
        }
        val loaded = (application as TotumApplication).container.playbackController.state.value
        val destination = loaded?.let { "the player, ${it.itemId} loaded" } ?: "Totum's main screen, nothing loaded"
        Diag.log(ExsurgeController.TAG, "dewidebug exsurge back ($via) -> $destination")
        startActivity(MainActivity.intent(this, openPlayer = loaded != null))
        finish()
    }

    companion object {
        private const val EXTRA_FROM = "exsurge.from"
        private const val EXTRA_BACK_TO_TOTUM = "exsurge.backToTotum"

        fun intent(context: Context, from: String, backToTotum: Boolean = true): Intent =
            Intent(context, ExsurgeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_FROM, from)
                .putExtra(EXTRA_BACK_TO_TOTUM, backToTotum)
    }
}
