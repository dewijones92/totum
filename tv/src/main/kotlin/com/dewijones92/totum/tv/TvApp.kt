package com.dewijones92.totum.tv

import android.app.Application
import android.content.Context
import android.hardware.display.DisplayManager
import android.net.wifi.WifiManager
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
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFacts
import com.dewijones92.totum.playback.cast.tv.TvReceiver
import com.dewijones92.totum.playback.cast.tv.dlna.TvRenderer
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
    val tvId: String get() = memory.tvId
    private val facts by lazy { TvFacts(memory.tvId, tvName(), codecs(), panelHeight()) }

    var face: TvFace by mutableStateOf(TvFace.Waiting("", 0))
        private set

    var network by mutableStateOf(TvNetwork.THERE)
        private set

    val others: TvOthers = TvOthers(prefs) { why ->
        main.post {
            settleRenderer()
            ready.settle(why)
        }
    }
    val notes = TvNotes(context)
    val front = TvFront(context, notes)
    val ready: TvReady = TvReady(context, prefs, memory, others)
    private val plays = WhatThisTvPlays(context)
    val player = ExoTvPlayer(context, TvVolume(context), plays::now, show = front::show)

    val receiver = TvReceiver(
        memory = memory,
        facts = { facts },
        player = player,
        onScreen = { front.visible },
        senders = others,
        onFace = { next ->
            main.post {
                val asking = (next as? TvFace.Asking)?.sender
                if (asking != (face as? TvFace.Asking)?.sender) notes.asks(asking?.takeUnless { front.visible })
                face = next
                front.follow(next)
            }
        },
    )

    private val renderer by lazy {
        TvRenderer(receiver.others, memory.tvId, { announcedName(facts.name) }, decoders = plays::kinds)
    }
    private val announcer = TvAnnouncer(context, onBack = { renderer.networkIsBack() }) { network = it }
    private val hearsSearches by lazy {
        context.applicationContext.getSystemService(WifiManager::class.java)?.createMulticastLock("totum:tv")
            ?.apply { setReferenceCounted(false) }
    }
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
        settleRenderer()
    }

    fun mayUseTheNetwork() = renderer.networkIsBack()

    private fun settleRenderer() {
        val runs = openFor.isNotEmpty() && others.wanted
        desk.execute {
            if (runs) {
                hearsSearches?.acquire()
                renderer.start()
            } else {
                renderer.stop()
                hearsSearches?.release()
            }
        }
    }

    fun close(why: For) {
        if (!openFor.remove(why)) return
        if (why == For.THE_SCREEN) receiver.leave()
        if (openFor.isNotEmpty()) return
        Diag.log(TAG, "dewidebug Totum TV was left, so phones cannot find it until it is opened again")
        main.removeCallbacks(ticking)
        announcer.stop()
        settleRenderer()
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
        val decoders = pictureDecodersOfThisTv()
        return picturesPlayedWell(decoders)
            .also { Diag.log(TAG, "dewidebug this TV plays $it well, out of: ${describe(decoders)}") }
    }

    private fun panelHeight(): Int? = context.getSystemService(DisplayManager::class.java)
        .getDisplay(Display.DEFAULT_DISPLAY)?.mode?.let { minOf(it.physicalHeight, it.physicalWidth) }

    private companion object {
        const val TAG = "tv-receiver"
        const val TICK_MS = 1_000L
    }
}
