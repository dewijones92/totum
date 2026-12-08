package com.dewijones92.totum.targets

import android.content.Context
import androidx.core.content.edit
import com.dewijones92.totum.data.targets.PlayCursor
import com.dewijones92.totum.data.targets.PlayCursorStore

class PrefsPlayCursor(context: Context, private val home: String) : PlayCursorStore {
    private val prefs = context.getSharedPreferences("totum_pi_play_cursor", Context.MODE_PRIVATE)

    override fun load(): PlayCursor? {
        val epoch = prefs.getString("$EPOCH:$home", null) ?: return null
        if (!prefs.contains("$SEQ:$home")) return null
        return PlayCursor(epoch, prefs.getLong("$SEQ:$home", 0))
    }

    override fun save(cursor: PlayCursor) {
        prefs.edit {
            putString("$EPOCH:$home", cursor.epoch)
            putLong("$SEQ:$home", cursor.seq)
        }
    }

    private companion object {
        const val EPOCH = "epoch"
        const val SEQ = "seq"
    }
}
