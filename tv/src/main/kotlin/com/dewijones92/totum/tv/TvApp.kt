package com.dewijones92.totum.tv

import android.app.Application
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.installAndroidLogSink
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.video.tallestPicture
import java.util.concurrent.Executors

class TvApp : Application() {
    internal val home: TvHome by lazy { TvHome(this) }

    override fun onCreate() {
        super.onCreate()
        installAndroidLogSink()
    }
}

internal class TvHome(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val desk = Executors.newSingleThreadExecutor { Thread(it, "tv-home") }
    private val memory = PrefsTvMemory(context.getSharedPreferences("totum-tv", Context.MODE_PRIVATE))
    private val facts by lazy { TvFacts(memory.tvId, tvName(), codecs(), panelHeight()) }

    @Volatile var visible = false

    var face: TvFace by mutableStateOf(TvFace.Waiting("", 0))
        private set

    var online by mutableStateOf(true)
        private set

    val player = ExoTvPlayer(context, TvVolume(context), onScreen = { visible })

    val receiver = TvReceiver(
        memory = memory,
        facts = { facts },
        player = player,
        onScreen = { visible },
        onInvited = { main.post(::comeToTheFront) },
        onFace = { next -> main.post { face = next } },
    )

    private val announcer = TvAnnouncer(context) { online = it }
    private var open = false

    private val ticking = object : Runnable {
        override fun run() {
            receiver.tick()
            main.postDelayed(this, TICK_MS)
        }
    }

    fun open() {
        if (open) return
        open = true
        main.post(ticking)
        desk.execute {
            val port = receiver.start()
            main.post { if (open) announcer.start(facts.id, facts.name, port) }
        }
    }

    fun close() {
        if (!open) return
        open = false
        Diag.log(TAG, "dewidebug Totum TV was left, so phones cannot find it until it is opened again")
        main.removeCallbacks(ticking)
        announcer.stop()
        desk.execute(receiver::stop)
    }

    private fun comeToTheFront() {
        if (visible) return
        Diag.log(TAG, "dewidebug a phone calls while Totum TV is not on the screen; waking the TV and opening it")
        @Suppress("DEPRECATION")
        val wakes = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
        runCatching {
            context.getSystemService(PowerManager::class.java).newWakeLock(wakes, "totum:tv").acquire(WAKE_MS)
            context.startActivity(
                Intent(context, TvActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }.onFailure { Diag.warn(TAG, "dewidebug Totum TV could not come to the front", it) }
    }

    private fun tvName(): String {
        val given = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        } else {
            null
        }
        return given?.trim()?.ifEmpty { null } ?: Build.MODEL
    }

    private fun codecs(): String {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        return VideoCodecFamily.entries
            .mapNotNull { family -> decoders.tallestPicture(family)?.let { "${family.name}:$it" } }
            .joinToString("+")
            .also { Diag.log(TAG, "dewidebug this TV can decode $it") }
    }

    private fun panelHeight(): Int? = context.getSystemService(DisplayManager::class.java)
        .getDisplay(Display.DEFAULT_DISPLAY)?.mode?.let { minOf(it.physicalHeight, it.physicalWidth) }

    private companion object {
        const val TAG = "tv-receiver"
        const val TICK_MS = 1_000L
        const val WAKE_MS = 10_000L
    }
}
