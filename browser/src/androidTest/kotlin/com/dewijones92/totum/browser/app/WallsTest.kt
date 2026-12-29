package com.dewijones92.totum.browser.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import com.dewijones92.totum.browser.TabKind
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
internal class WallsTest(private val withUBlock: Boolean) : BrowserTest(withUBlock) {
    private val stopped = setOf(R.string.note_home, R.string.note_this_device)
    private val inside get() = "http://127.0.0.1:${home.port}"

    override fun answer(path: String): MockResponse = when (path.substringBefore('?')) {
        "/quiet" -> FakeWeb.page("quiet", "<h1>Made-up news</h1>")
        "/asks-inside" -> FakeWeb.page(
            "asking",
            """<h1>Made-up news</h1><iframe src="$inside/frame"></iframe><script>
            const image = new Promise(done => {
                const i = new Image(); i.onload = i.onerror = done; i.src = '$inside/image.gif';
            });
            const socket = new Promise(done => {
                const s = new WebSocket('${inside.replace("http", "ws")}/socket'); s.onopen = s.onerror = done;
            });
            const asks = ['no-cors', 'cors'].map(mode => fetch('$inside/' + mode, { mode }));
            Promise.allSettled([image, socket, ...asks]).then(() => { document.title = 'asked'; });
            </script>""",
        )
        "/goes" -> FakeWeb.page(
            "going",
            "<h1>Made-up news</h1><script>location.href = decodeURIComponent(location.search.slice(1));</script>",
        )
        "/opens" -> FakeWeb.page(
            "opening",
            """<h1>Made-up news</h1><script>
            window.open(decodeURIComponent(location.search.slice(1)), '_blank', 'noopener');
            </script>""",
        )
        "/sends" -> FakeWeb.goesTo("$inside/sent")
        "/sends-by-name" -> FakeWeb.goesTo(home.at("/sent", FakeWeb.HIDDEN_HOME))
        "/moved" -> FakeWeb.goesTo(news.at("/quiet", FakeWeb.ADS))
        "/wants" -> FakeWeb.page(
            "wanting",
            """<h1>Made-up news</h1><script>
            const no = ask => ask.then(() => 'yes', () => 'no');
            const place = new Promise((yes, not) => navigator.geolocation.getCurrentPosition(yes, not));
            Promise.all([
                no(navigator.mediaDevices.getUserMedia({ video: true })),
                no(navigator.mediaDevices.getUserMedia({ audio: true })),
                no(place),
                Notification.requestPermission().then(answer => answer === 'granted' ? 'yes' : 'no'),
            ]).then(all => { document.title = all.join(' '); });
            </script>""",
        )
        else -> FakeWeb.nothing()
    }

    private fun wasStopped() = page.note in stopped || page.trouble == Trouble.HOME

    @Test
    fun aPageReachesNothingInsideTheHome() {
        open(news.at("/asks-inside"))
        titleIs("asked")
        assertEquals(emptyList<String>(), home.paths())
        shot("a-page-reaches-nothing-inside-the-home-ublock-$withUBlock")
    }

    @Test
    fun aPageLeadsNobodyIntoTheHome() {
        val hiddenBehindAName = home.at("/", FakeWeb.HIDDEN_HOME)
        listOf("/goes?$inside/", "/sends", "/goes?$hiddenBehindAName").forEach { way ->
            open(news.at(way))
            until("it was stopped: $way", isSo = ::wasStopped)
            onMain { browser.again() }
            Thread.sleep(SETTLES_MS)
            assertEquals(way, emptyList<String>(), home.paths())
        }
    }

    @Test
    fun anotherAppLeadsNobodyIntoTheHomeByAName() {
        listOf(home.at("/", FakeWeb.HIDDEN_HOME), news.at("/sends-by-name")).forEach { address ->
            val asks = Intent(Intent.ACTION_VIEW, Uri.parse(address)).setClass(app, BrowserActivity::class.java)
            screen.close()
            screen = ActivityScenario.launch(asks)
            until("the tab is there") { browser.shelf.current?.lastAsked != null }
            until("it was stopped or got there") { wasStopped() || home.paths().isNotEmpty() }
            onMain { browser.again() }
            Thread.sleep(SETTLES_MS)
            assertEquals(address, emptyList<String>(), home.paths())
            onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
        }
    }

    @Test
    fun aNewWindowLeadsNobodyIntoTheHomeByAName() {
        TabKind.entries.forEach { kind ->
            open(news.at("/opens?" + home.at("/", FakeWeb.HIDDEN_HOME)), kind)
            until("the window is there") { browser.shelf.tabs.all.size == 2 && page.lastAsked != null }
            until("it was stopped or got there") { wasStopped() || home.paths().isNotEmpty() }
            Thread.sleep(SETTLES_MS)
            assertEquals(kind.name, emptyList<String>(), home.paths())
            onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
        }
    }

    @Test
    fun aSiteThatThePersonTypedMaySendThemToAnotherSiteAndNotIntoTheHome() {
        val failedBefore = BrowserLog.count(Happened.PAGE_FAILED)
        assertTrue(onMain { browser.open(news.at("/moved")) })
        titleIs("quiet")
        assertEquals("an error on the way", failedBefore, BrowserLog.count(Happened.PAGE_FAILED))
        assertEquals(null, onMain { page.trouble })
        assertEquals(FakeWeb.ADS, onMain { page.address?.host })
        assertTrue(onMain { browser.open(news.at("/sends-by-name")) })
        until("it was stopped", isSo = ::wasStopped)
        Thread.sleep(SETTLES_MS)
        assertEquals(emptyList<String>(), home.paths())
    }

    @Test
    fun backLeavesAPageThatCouldNotBeOpened() {
        open(news.at("/quiet"))
        titleIs("quiet")
        assertTrue(onMain { browser.open("http://nobody.invalid/") })
        until("it could not be opened") { page.trouble != null }
        assertTrue(onMain { page.mayGoBack })
        onMain { browser.back() }
        assertEquals(null, onMain { page.trouble })
        assertEquals("/quiet", onMain { page.address?.whole }?.substringAfter(news.port.toString()))
        assertTrue(onMain { !page.isEmpty })
    }

    @Test
    fun thePersonMayTypeAnAddressInsideTheHome() {
        listOf("127.0.0.1:${home.port}", home.at("/", FakeWeb.HIDDEN_HOME)).forEach { typed ->
            assertTrue(onMain { browser.open(typed) })
            until("it is open") { title == "inside the home" && page.address?.whole.orEmpty().contains(typed) }
            onMain { TabKind.entries.forEach(browser.shelf::closeAll) }
        }
    }

    @Test
    fun noPageOpensAnotherAppOrTheInsideOfThisOne() {
        val ways = mapOf(
            "intent://made-up%23Intent;scheme=https;end" to R.string.note_another_app,
            "market://details" to R.string.note_another_app,
            "tel:123" to R.string.note_another_app,
        )
        ways.forEach { (address, note) ->
            open(news.at("/goes?$address"))
            until("it was stopped: $address") { page.note == note }
        }
        listOf("file:///system/build.prop", "about:config", "content://settings/system").forEach { address ->
            assertTrue(onMain { !browser.open(address) })
            open(news.at("/goes?$address"))
            titleIs("going")
            assertEquals(FakeWeb.NEWS, onMain { page.address?.host })
        }
        assertEquals(Lifecycle.State.RESUMED, screen.state)
    }

    @Test
    fun nothingThatWatchesOrFindsThePersonIsGiven() {
        open(news.at("/wants"))
        titleIs("no no no no")
        shot("nothing-that-watches-is-given-ublock-$withUBlock")
    }

    @Test
    fun theAppItselfHasFewPermissions() {
        val asks = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()
        val mayHave = setOf(
            Manifest.permission.INTERNET,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.WAKE_LOCK,
            Manifest.permission.MODIFY_AUDIO_SETTINGS,
            "com.dewijones92.totum.permission.SISTER_APP",
            "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        assertEquals(emptySet<String>(), asks - mayHave)
    }

    companion object {
        private const val SETTLES_MS = 1_500L

        @JvmStatic
        @Parameterized.Parameters(name = "with uBlock {0}")
        fun ways() = listOf(true, false)
    }
}
