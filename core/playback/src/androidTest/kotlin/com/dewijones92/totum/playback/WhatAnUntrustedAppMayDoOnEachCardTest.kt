package com.dewijones92.totum.playback

import android.content.Context
import android.os.Bundle
import android.os.Process
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * What another app may do on the phone's card and on the selected device's card (ADR 188).
 *
 * A trusted one (the system, or an app the user gave media control) may play and pause on both. For an untrusted one
 * the two cards differ since Media3 1.11: [ControllerAccess] writes out its own answer for the phone's, and the
 * device's takes Media3's default, which became read-only. The test named `aKnownDifference...` pins that until it is
 * decided.
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class WhatAnUntrustedAppMayDoOnEachCardTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession

    private fun onMain(run: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(run)

    @Before
    fun openASession() = onMain {
        player = ExoPlayer.Builder(context).build()
        session = MediaSession.Builder(context, player).setId("untrusted-app-test").build()
    }

    @After
    fun closeIt() = onMain {
        session.release()
        player.release()
    }

    private fun anotherApp(trusted: Boolean): ControllerInfo = ControllerInfo.createTestOnlyControllerInfo(
        "com.example.other",
        Process.myPid(),
        Process.myUid() + 1,
        LIBRARY_VERSION,
        INTERFACE_VERSION,
        trusted,
        Bundle.EMPTY,
        true,
    )

    private fun onThePhonesCard(app: ControllerInfo): Player.Commands {
        lateinit var given: Player.Commands
        onMain { given = ControllerAccess().connect(session, app).availablePlayerCommands }
        return given
    }

    private fun onTheDevicesCard(app: ControllerInfo): Player.Commands {
        lateinit var given: Player.Commands
        onMain {
            given = RemoteSessionController.RemoteSessionCallback().onConnectAsync(session, app)
                .get(WAIT_S, TimeUnit.SECONDS).availablePlayerCommands
        }
        return given
    }

    @Test
    fun aTrustedAppMayPlayAndPauseOnBothCards() {
        val app = anotherApp(trusted = true)

        assertTrue(onThePhonesCard(app).contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(onTheDevicesCard(app).contains(Player.COMMAND_PLAY_PAUSE))
    }

    @Test
    fun aKnownDifferenceAnUntrustedAppMayPauseThePhoneButOnlyLookAtTheDevice() {
        val app = anotherApp(trusted = false)

        assertTrue("the phone's card", onThePhonesCard(app).contains(Player.COMMAND_PLAY_PAUSE))
        val device = onTheDevicesCard(app)
        assertFalse("the device's card, not yet decided to be so", device.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue("it may still see what plays", device.contains(Player.COMMAND_GET_CURRENT_MEDIA_ITEM))
    }

    @Test
    fun theDevicesCardLeavesTheAnswerToMedia3() {
        val own = RemoteSessionController.RemoteSessionCallback::class.java.declaredMethods.map { it.name }

        assertEquals(
            "Media3 asks `onConnect` before `onConnectAsync`, so with one of our own the test above asks the wrong one",
            emptyList<String>(),
            own.filter { it.startsWith("onConnect") },
        )
    }

    private companion object {
        const val LIBRARY_VERSION = 1_011_001_300
        const val INTERFACE_VERSION = 9
        const val WAIT_S = 10L
    }
}
