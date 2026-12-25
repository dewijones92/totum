package com.dewijones92.totum.playback

import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.os.Process
import androidx.core.os.bundleOf
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.SessionCommand
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.Listening
import com.dewijones92.totum.playback.cast.CastStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import android.media.session.MediaController as PlatformController

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ControllersOutsideTheAppGetTheirButtonsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val access = ControllerAccess()
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession

    @Before
    fun openASession() = onMain {
        player = ExoPlayer.Builder(context).build()
        session = MediaSession.Builder(context, player)
            .setId("controller-access-test")
            .setCallback(
                object : MediaSession.Callback {
                    override fun onConnect(session: MediaSession, controller: ControllerInfo): ConnectionResult =
                        access.connect(session, controller)
                },
            )
            .build()
    }

    @After
    fun closeIt() = onMain {
        session.release()
        player.release()
    }

    private fun onMain(run: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(run)

    private fun controller(uid: Int, packageName: String = context.packageName): ControllerInfo =
        ControllerInfo.createTestOnlyControllerInfo(
            packageName,
            Process.myPid(),
            uid,
            LIBRARY_VERSION,
            INTERFACE_VERSION,
            false,
            Bundle.EMPTY,
            true,
        )

    private val theApp get() = controller(Process.myUid())
    private val outside get() = controller(Process.myUid() + 1, "com.example.watch")

    private fun connect(controller: ControllerInfo): ConnectionResult {
        var result: ConnectionResult? = null
        onMain { result = access.connect(session, controller) }
        return checkNotNull(result)
    }

    private fun ConnectionResult.offers(action: String) =
        availableSessionCommands.contains(SessionCommand(action, Bundle.EMPTY))

    @Test
    fun aControllerOutsideTheAppGetsEveryButtonAndNoneOfTheAppsCommands() {
        val given = connect(outside)

        assertEquals(emptyList<String>(), SessionCommandAccess.buttons.filterNot { given.offers(it) })
        assertEquals(emptyList<String>(), SessionCommandAccess.appOnly.filter { given.offers(it) })
        assertTrue(given.availablePlayerCommands.contains(Player.COMMAND_PLAY_PAUSE))
        assertFalse(given.availablePlayerCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
    }

    @Test
    fun theAppGetsThemAll() {
        val given = connect(theApp)

        assertEquals(
            emptyList<String>(),
            SessionCommandAccess.commandsFor(isTheApp = true).filterNot { given.offers(it) },
        )
        assertTrue(given.availablePlayerCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
    }

    @Test
    fun onlyTheAppChoosesTheItemsAndHasThePicture() {
        val forTheApp = connect(theApp).availablePlayerCommands
        val forOthers = connect(outside).availablePlayerCommands

        SessionCommandAccess.screensOwn.forEach { command ->
            assertTrue("$command", forTheApp.contains(command))
            assertFalse("$command", forOthers.contains(command))
        }
        assertFalse(access.refusesItems(session, theApp))
        assertTrue(access.refusesItems(session, outside))
    }

    @Test
    fun aControllerOutsideTheAppKeepsPlaySeekStopAndSpeed() {
        val given = connect(outside).availablePlayerCommands

        val kept = listOf(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_STOP,
        )
        assertEquals(emptyList<Int>(), kept.filterNot { given.contains(it) })
    }

    @Test
    fun whatTheAppIsToldOnConnectingIsForTheAppAlone() {
        onMain { access.tellTheApp(session, bundleOf(CastStatus.EXTRA_CAST_DEVICE to "Kitchen")) }

        assertEquals("Kitchen", connect(theApp).sessionExtras?.getString(CastStatus.EXTRA_CAST_DEVICE))
        assertNull(connect(outside).sessionExtras)
    }

    @Test
    fun whatTheAppIsToldLaterReachesItAndStaysOutOfTheSession() {
        val told = LinkedBlockingQueue<String>()
        val listener = object : MediaController.Listener {
            override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                extras.getString(CastStatus.EXTRA_CAST_DEVICE)?.let(told::add)
            }
        }
        val screen = MediaController.Builder(context, session.token)
            .setApplicationLooper(Looper.getMainLooper())
            .setListener(listener)
            .buildAsync()
            .get(WAIT_S, TimeUnit.SECONDS)
        try {
            onMain { access.tellTheApp(session, bundleOf(CastStatus.EXTRA_CAST_DEVICE to "Kitchen")) }

            assertEquals("Kitchen", told.poll(WAIT_S, TimeUnit.SECONDS))
            onMain { assertFalse(session.sessionExtras.containsKey(CastStatus.EXTRA_CAST_DEVICE)) }
            val platform = PlatformController(context, session.platformToken)
            assertFalse(platform.extras?.containsKey(CastStatus.EXTRA_CAST_DEVICE) == true)
        } finally {
            onMain { screen.release() }
        }
    }

    @Test
    fun theAppIsKnownByItsUidNotByItsName() {
        val given = connect(controller(Process.myUid() + 1))

        assertEquals(emptyList<String>(), SessionCommandAccess.appOnly.filter { given.offers(it) })
    }

    @Test
    fun everyButtonTheServiceShowsIsOneAControllerOutsideTheAppMayPress() {
        val skip = QueueSkipButtons(context)
        val actions = ItemActionButtons(context)
        val shown = ListeningSwitchButton(context, skip::buttons, actions::buttons).preferences(Listening.MUSIC)
        val given = connect(outside)

        assertEquals(SessionCommandAccess.buttons.size, shown.size)
        assertEquals(
            emptyList<String>(),
            shown.mapNotNull { it.sessionCommand?.customAction }.filterNot { given.offers(it) },
        )
    }

    @Test
    fun aCommandForTheAppIsRefusedAgainWhenItArrives() {
        SessionCommandAccess.appOnly.forEach { action ->
            assertTrue(action, access.refuses(session, outside, action))
            assertFalse(action, access.refuses(session, theApp, action))
        }
        SessionCommandAccess.buttons.forEach { action ->
            assertFalse(action, access.refuses(session, outside, action))
        }
    }

    private companion object {
        const val LIBRARY_VERSION = 1_010_001_300
        const val INTERFACE_VERSION = 9
        const val WAIT_S = 10L
    }
}
