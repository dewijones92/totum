package com.dewijones92.totum.tv

import android.app.Application
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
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
    enum class For { THE_SCREEN, THE_SERVICE }

    private val main = Handler(Looper.getMainLooper())
    private val desk = Executors.newSingleThreadExecutor { Thread(it, "tv-home") }
    private val prefs = context.getSharedPreferences("totum-tv", Context.MODE_PRIVATE)
    private val memory = PrefsTvMemory(prefs) { main.post { ready.settle("the paired phones changed") } }
    private val facts by lazy { TvFacts(memory.tvId, tvName(), codecs(), panelHeight()) }

    var face: TvFace by mutableStateOf(TvFace.Waiting("", 0))
        private set

    var online by mutableStateOf(true)
        private set

    val notes = TvNotes(context)
    val front = TvFront(context, notes)
    val ready: TvReady = TvReady(context, prefs, memory)
    val player = ExoTvPlayer(context, TvVolume(context), front::show)

    val receiver = TvReceiver(
        memory = memory,
        facts = { facts },
        player = player,
        onScreen = { front.visible },
        onFace = { next ->
            main.post {
                face = next
                front.follow(next)
            }
        },
    )

    private val announcer = TvAnnouncer(context) { online = it }
    private val openFor = mutableSetOf<For>()

    private val ticking = object : Runnable {
        override fun run() {
            receiver.tick()
            main.postDelayed(this, TICK_MS)
        }
    }

    fun open(why: For) {
        val first = openFor.isEmpty()
        openFor += why
        if (!first) return
        main.post(ticking)
        desk.execute {
            val port = receiver.start()
            main.post { if (openFor.isNotEmpty()) announcer.start(facts.id, facts.name, port) }
        }
    }

    fun close(why: For) {
        if (!openFor.remove(why)) return
        if (why == For.THE_SCREEN) receiver.leave()
        if (openFor.isNotEmpty()) return
        Diag.log(TAG, "dewidebug Totum TV was left, so phones cannot find it until it is opened again")
        main.removeCallbacks(ticking)
        announcer.stop()
        desk.execute(receiver::stop)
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
    }
}
