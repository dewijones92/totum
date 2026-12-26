package com.dewijones92.totum.downloads.home

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.tell.Message
import kotlinx.coroutines.launch

class SendHomeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT)
        if (savedInstanceState == null) send(text) else Diag.log("home", "send home replayed after a restore; ignored")
        finish()
    }

    private fun send(text: String?) {
        val app = application as TotumApplication
        val container = app.container
        val sender = container.sendHome()
        container.teller.wentWell(app.getString(R.string.send_home_sending), "home")
        container.applicationScope.launch {
            val sent = sender.send(text)
            val words = when (sent) {
                is Sent.Video -> app.getString(R.string.send_home_asked, sent.title)
                is Sent.Torrent -> app.resources.getQuantityString(
                    R.plurals.send_home_torrent,
                    sent.files,
                    sent.files,
                    sent.name
                )
                is Sent.Waiting -> app.getString(
                    if (sent.becauseOffline) R.string.send_home_waiting_offline else R.string.send_home_waiting,
                    sent.title,
                )
                is Sent.Refused -> app.getString(R.string.send_home_refused, sent.why.words)
            }
            val refused = sent is Sent.Refused
            container.teller.tell(if (refused) Message.Failure(words, "home") else Message.Plain(words, "home"))
        }
    }
}
