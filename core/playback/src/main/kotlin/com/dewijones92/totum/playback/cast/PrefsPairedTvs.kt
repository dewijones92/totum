package com.dewijones92.totum.playback.cast

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.PairedTv
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.RememberedTv
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TvNote
import com.dewijones92.totum.playback.cast.tv.TvNotes
import com.dewijones92.totum.playback.cast.tv.TvStay
import java.util.UUID

public class PrefsPairedTvs(
    private val context: Context,
    prefsName: String = PREFS_NAME,
    clock: () -> Long = System::currentTimeMillis,
) : PairedTvs(clock) {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override val notes: TvNotes = PrefsTvNotes(prefs)

    override val phoneId: String
        get() = synchronized(PrefsPairedTvs) {
            prefs.getString(PHONE_ID, null)
                ?: UUID.randomUUID().toString().also { prefs.edit { putString(PHONE_ID, it) } }
        }

    override val phoneName: String
        get() = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    override fun read(tvId: String): PairedTv? {
        val secret = prefs.getString(TV + tvId, null) ?: return null
        val stay = prefs.getString(STAY + tvId, null)
            ?.let { if (it == MINE) TvStay.Mine else TvStay.Visit(it.toLongOrNull() ?: 0L) }
        val said = prefs.getString(SAID + tvId, null)
        return PairedTv(secret, stay, StayChoice.entries.firstOrNull { it.name == said })
    }

    override fun write(tvId: String, tv: PairedTv): Unit = prefs.edit {
        putString(TV + tvId, tv.secret)
        when (val stay = tv.stay) {
            null -> remove(STAY + tvId)
            TvStay.Mine -> putString(STAY + tvId, MINE)
            is TvStay.Visit -> putString(STAY + tvId, stay.untilMs.toString())
        }
        putString(SAID + tvId, tv.said?.name)
    }

    override fun erase(tvId: String) {
        prefs.edit {
            remove(TV + tvId)
            remove(PLACE + tvId)
            remove(STAY + tvId)
            remove(SAID + tvId)
        }
        Diag.log(TAG, "dewidebug this phone forgot the TV $tvId")
    }

    override fun places(): List<RememberedTv> = prefs.all.keys.filter { it.startsWith(PLACE) }.mapNotNull { key ->
        val said = prefs.getString(key, null).orEmpty().split('\n', limit = PLACE_PARTS)
        val port = said.getOrNull(1)?.toIntOrNull()?.takeIf { said.size == PLACE_PARTS }
        port?.let { RememberedTv(key.removePrefix(PLACE), name = said[2], host = said[0], port = it) }
    }

    override fun remember(tv: RememberedTv) {
        val said = listOf(tv.host, tv.port, tv.name).joinToString("\n")
        if (secretFor(tv.id) == null || prefs.getString(PLACE + tv.id, null) == said) return
        prefs.edit { putString(PLACE + tv.id, said) }
        Diag.log(TAG, "dewidebug the TV \"${tv.name}\" was last at ${tv.host}:${tv.port}")
    }

    private companion object {
        const val PREFS_NAME = "totum_paired_tvs"
        const val PHONE_ID = "phone_id"
        const val TV = "tv_"
        const val PLACE = "place_"
        const val STAY = "stay_"
        const val SAID = "said_"
        const val MINE = "mine"
        const val PLACE_PARTS = 3
        const val TAG = "tv-receiver"
    }
}

private class PrefsTvNotes(private val prefs: SharedPreferences) : TvNotes() {
    override fun note(what: TvNote, tvId: String, said: String?): Unit = prefs.edit {
        if (said == null) remove(what.key + tvId) else putString(what.key + tvId, said)
    }

    override fun noted(what: TvNote): Map<String, String> = prefs.all.filterKeys { it.startsWith(what.key) }
        .entries.associate { (key, said) -> key.removePrefix(what.key) to said.toString() }

    private val TvNote.key: String
        get() = when (this) {
            TvNote.LET_IN -> "let_in_"
            TvNote.OWED -> "owed_"
            TvNote.LAST_WAY -> "last_way_"
        }
}
