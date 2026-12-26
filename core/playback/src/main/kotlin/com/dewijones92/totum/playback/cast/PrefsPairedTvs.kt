package com.dewijones92.totum.playback.cast

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.RememberedTv
import java.util.UUID

public class PrefsPairedTvs(private val context: Context, prefsName: String = PREFS_NAME) : PairedTvs {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override val phoneId: String
        get() = synchronized(PrefsPairedTvs) {
            prefs.getString(PHONE_ID, null)
                ?: UUID.randomUUID().toString().also { prefs.edit { putString(PHONE_ID, it) } }
        }

    override val phoneName: String
        get() = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    override fun secretFor(tvId: String): String? = prefs.getString(TV + tvId, null)

    override fun keep(tvId: String, secret: String) {
        prefs.edit { putString(TV + tvId, secret) }
        Diag.log(TAG, "dewidebug this phone is paired with the TV $tvId now")
    }

    override fun forget(tvId: String) {
        prefs.edit {
            remove(TV + tvId)
            remove(PLACE + tvId)
        }
        Diag.log(TAG, "dewidebug this phone forgot the TV $tvId")
    }

    override fun remembered(): List<RememberedTv> = prefs.all.keys.filter { it.startsWith(PLACE) }.mapNotNull { key ->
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
        const val PLACE_PARTS = 3
        const val TAG = "tv-receiver"
    }
}
