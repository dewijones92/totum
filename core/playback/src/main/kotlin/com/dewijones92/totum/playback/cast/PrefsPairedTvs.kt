package com.dewijones92.totum.playback.cast

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.PairedTvs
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
        prefs.edit { remove(TV + tvId) }
        Diag.log(TAG, "dewidebug this phone forgot the TV $tvId")
    }

    private companion object {
        const val PREFS_NAME = "totum_paired_tvs"
        const val PHONE_ID = "phone_id"
        const val TV = "tv_"
        const val TAG = "tv-receiver"
    }
}
