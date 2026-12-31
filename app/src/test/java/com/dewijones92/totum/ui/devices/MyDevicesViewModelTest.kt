package com.dewijones92.totum.ui.devices

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.DeviceTeller
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.di.fake.FakeDeviceBook
import com.dewijones92.totum.di.fake.FakeSignedInDevices
import com.dewijones92.totum.diagnostics.reportRedactorFor
import com.dewijones92.totum.homeserver.DeviceLabelStore
import com.dewijones92.totum.homeserver.InMemorySeenSignIns
import com.dewijones92.totum.homeserver.MyDevices
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.Facts
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.UiState
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.Why
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyDevicesViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val preferences = InMemoryAppPreferences()
    private val operations = Operations()

    private val phone = SignedInDevice("a1", "Example Phone (a3f9)", isThisOne = true)
    private val tablet = SignedInDevice("b2", "Acme Tab 5 (77c1)", lastUsedMs = 2_000)
    private val twin = SignedInDevice("c3", "Acme Tab 5 (12ab)", lastUsedMs = 1_000)
    private val devices = FakeSignedInDevices(listOf(tablet, phone, twin))

    private val book = FakeDeviceBook { 5_000 }
    private var facts = DeviceFacts(kind = DeviceFacts.PHONE, model = "Example Phone", homeAddress = "192.0.2.7")
    private val seen = InMemorySeenSignIns()
    private val labels = DeviceLabelStore()
    private val mine = MyDevices(
        devices,
        book,
        DeviceTeller(devices, book, { preferences.settings.value.homeServerToken }, { "own-a" }, { facts }),
        seen,
        labels,
        signOutTvLater = { id -> "$id is told later".also { toldLater += id } },
    )
    private val toldLater = mutableListOf<String>()

    private val viewModel by lazy {
        MyDevicesViewModel(mine, preferences, operations, MyDevicesViewModel.Words("Looking", "Ending"))
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher) { body() }

    private fun signedIn(base: String = "home.example", token: String = "t-1") {
        preferences.setHomeServer(base, "")
        preferences.setHomeServerToken(token)
    }

    private fun TestScope.opened(): UiState {
        viewModel.refresh()
        advanceUntilIdle()
        return viewModel.state.value
    }

    private val listed get() = viewModel.state.value as UiState.Listed

    @Test
    fun `this device stands apart and the others keep the server's order`() = test {
        signedIn()

        assertEquals(UiState.Listed(phone, listOf(tablet, twin)), opened())
    }

    @Test
    fun `each reason for having no list has its own line`() = test {
        data class Case(val base: String, val token: String, val answer: HomeAnswer.No?, val why: Why)

        val off = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
        val cases = listOf(
            Case("", "", null, Why.NO_SERVER_SET_UP),
            Case("home.example", "", null, Why.NOT_SIGNED_IN),
            Case("home.example", "t-1", off, Why.NO_ANSWER),
            Case("home.example", "t-1", HomeAnswer.No("x", 401), Why.SIGNED_OUT_THERE),
            Case("home.example", "t-1", HomeAnswer.No("x", 404), Why.SERVER_TOO_OLD),
            Case("home.example", "t-1", HomeAnswer.No("x", 502), Why.SOMETHING_ELSE),
            Case("home.example", "t-1", HomeAnswer.No(HomePiCall.MADE_NO_SENSE), Why.SOMETHING_ELSE),
        )
        cases.forEach { case ->
            signedIn(case.base, case.token)
            devices.instead = case.answer

            assertEquals("$case", UiState.NoList(case.why, case.answer?.reason), opened())
        }
    }

    @Test
    fun `a list comes back once the server answers again`() = test {
        signedIn()
        devices.instead = HomeAnswer.No("x", unreachable = true)
        opened()
        devices.instead = null

        assertEquals(UiState.Listed(phone, listOf(tablet, twin)), opened())
    }

    private fun TestScope.cancelledInTheStrip() {
        operations.cancel(operations.running.value.single().id)
        advanceUntilIdle()
    }

    @Test
    fun `Cancel in the strip leaves a page that says so and can ask again`() = test {
        signedIn()
        devices.beforeListing = { awaitCancellation() }
        assertEquals(UiState.Asking, opened())

        cancelledInTheStrip()
        assertEquals(UiState.NoList(Why.STOPPED), viewModel.state.value)

        devices.beforeListing = {}
        assertEquals(UiState.Listed(phone, listOf(tablet, twin)), opened())
    }

    @Test
    fun `Cancel while the facts are asked for keeps the list, and nothing says that it is still asking`() = test {
        signedIn()
        book.beforeAnswering = { awaitCancellation() }
        opened()
        assertEquals(Facts.ASKING, about.facts)

        cancelledInTheStrip()

        assertEquals(UiState.Listed(phone, listOf(tablet, twin)), listed)
        assertEquals(Facts.NOT_NOW, about.facts)
    }

    /** As a command to the server is: once it is on its way, a cancel does not cut it off. */
    private suspend fun TestScope.seenThrough() =
        withContext(NonCancellable + StandardTestDispatcher(testScheduler)) { delay(20_000) }

    @Test
    fun `Cancel does not wait for what the server is still being told`() = test {
        signedIn()
        book.beforeAnswering = { seenThrough() }
        viewModel.refresh()
        runCurrent()
        assertEquals(Facts.ASKING, about.facts)

        operations.cancel(operations.running.value.single().id)
        runCurrent()

        assertEquals(Facts.NOT_NOW, about.facts)
        assertEquals(emptyList<Any>(), operations.running.value)
        advanceUntilIdle()
        assertEquals("the late answer says nothing any more", Facts.NOT_NOW, about.facts)
    }

    @Test
    fun `a look that ends for a newer one does not say that it was stopped`() = test {
        signedIn()
        devices.beforeListing = { awaitCancellation() }
        opened()

        assertEquals(UiState.Asking, opened())
        assertEquals(Facts.ASKING, about.facts)
    }

    @Test
    fun `a look that breaks does not leave the page asking`() = test {
        signedIn()
        devices.beforeListing = { error("broken") }

        assertEquals(UiState.NoList(Why.SOMETHING_ELSE, "broken"), opened())
    }

    @Test
    fun `a device leaves the list after the server has said yes, never before`() = test {
        signedIn()
        opened()
        var whileAsked: UiState? = null
        devices.beforeAnswering = { whileAsked = viewModel.state.value }

        val why = viewModel.signOut(listOf("b2"))
        advanceUntilIdle()

        assertNull(why)
        assertEquals(UiState.Listed(phone, listOf(tablet, twin), ending = setOf("b2")), whileAsked)
        assertEquals(UiState.Listed(phone, listOf(twin)), listed)
        assertEquals(emptyList<Any>(), operations.running.value)
    }

    @Test
    fun `a device that stayed says why, also after the list is read again, until it is asked once more`() = test {
        signedIn()
        opened()
        devices.refusing["b2"] = HomeAnswer.No("why not", 500)

        val why = viewModel.signOut(listOf("b2", "c3"))
        advanceUntilIdle()

        assertEquals("why not", why)
        assertEquals(UiState.Listed(phone, listOf(tablet), stayed = mapOf("b2" to "why not")), listed)

        devices.refusing.clear()
        assertNull(viewModel.signOut(listOf("b2")))
        advanceUntilIdle()
        assertEquals(UiState.Listed(phone, emptyList()), listed)
    }

    @Test
    fun `with no way to the server the rest are not asked one by one`() = test {
        signedIn()
        opened()
        val off = HomeAnswer.No("no answer", unreachable = true)
        devices.refusing += mapOf("b2" to off, "c3" to off)

        assertEquals("no answer", viewModel.signOut(listOf("b2", "c3")))
        advanceUntilIdle()

        assertEquals(listOf("b2"), devices.asked)
        assertEquals(mapOf("b2" to "no answer", "c3" to "no answer"), listed.stayed)
    }

    @Test
    fun `a list that cannot be read again stays, with why a device is still on it`() = test {
        signedIn()
        opened()
        val off = HomeAnswer.No("no answer", unreachable = true)
        devices.refusing["b2"] = off
        devices.instead = off

        viewModel.signOut(listOf("b2"))
        advanceUntilIdle()

        val stayed = mapOf("b2" to "no answer")
        val trouble = UiState.NoList(Why.NO_ANSWER, "no answer")
        assertEquals(UiState.Listed(phone, listOf(tablet, twin), stayed = stayed, trouble = trouble), listed)

        devices.instead = null
        assertEquals(UiState.Listed(phone, listOf(tablet, twin), stayed = stayed), opened())
    }

    @Test
    fun `a list goes when the server does not know this device any more, or when another one signs in`() = test {
        signedIn()
        opened()
        devices.instead = HomeAnswer.No("x", 401)
        assertEquals(UiState.NoList(Why.SIGNED_OUT_THERE, "x"), opened())

        devices.instead = null
        opened()
        signedIn(token = "t-2")
        devices.instead = HomeAnswer.No("x", unreachable = true)
        assertEquals("it was the list of another sign-in", UiState.NoList(Why.NO_ANSWER, "x"), opened())
    }

    @Test
    fun `a device on its way out is not asked twice`() = test {
        signedIn()
        opened()
        devices.beforeAnswering = { id -> if (devices.asked.size == 1) viewModel.signOut(listOf(id)) }

        viewModel.signOut(listOf("b2"))
        advanceUntilIdle()

        assertEquals(listOf("b2"), devices.asked)
    }

    private val about get() = viewModel.about.value

    private val kitchen = DeviceMark("Kitchen tablet", "🍳", "Lives on the shelf")

    @Test
    fun `this device tells of itself when the page opens`() = test {
        signedIn()
        opened()

        assertEquals(Facts.HERE, about.facts)
        assertEquals(facts, about.known["a1"]?.facts)
        assertEquals(facts, book.book.devices.single().facts)
    }

    @Test
    fun `a label is shown at once, needs no server and is sent to none`() = test {
        signedIn()
        opened()
        book.instead = HomeAnswer.No("x", unreachable = true)

        viewModel.mark(tablet, kitchen)
        advanceUntilIdle()

        assertEquals(kitchen, about.marks["b2"])
        assertEquals(kitchen, labels.labels.value.of("b2"))
        assertEquals("only this device's own facts are there", listOf("a1"), book.book.devices.map { it.signIn })
    }

    @Test
    fun `a label outlives a sign-out and finds the device again when it signs in anew`() = test {
        signedIn()
        opened()
        viewModel.mark(tablet, kitchen)
        viewModel.signOut(listOf("b2"))
        advanceUntilIdle()

        devices.devices = listOf(phone, twin, tablet.copy(id = "b9"))
        opened()

        assertEquals(mapOf("b9" to kitchen), about.marks)
    }

    @Test
    fun `without the facts the list is still whole, and says why they are missing`() = test {
        signedIn()
        mapOf(
            HomeAnswer.No("x", 404, piTooOld = true) to Facts.PI_TOO_OLD,
            HomeAnswer.No("x", unreachable = true) to Facts.NOT_NOW,
        ).forEach { (answer, why) ->
            book.instead = answer

            assertEquals(UiState.Listed(phone, listOf(tablet, twin)), opened())
            assertEquals(why, about.facts)
            assertEquals("what this device knows of itself needs no server", facts, about.known["a1"]?.facts)
        }
    }

    @Test
    fun `what was known of a device goes with its sign-in`() = test {
        signedIn()
        book.tell(DeviceTold("b2", "own-b", facts))
        opened()

        viewModel.signOut(listOf("b2"))
        advanceUntilIdle()

        assertNull(about.known["b2"])
        assertEquals(listOf("a1"), book.book.devices.map { it.signIn })
    }

    @Test
    fun `only a sign-in since the last look is new, and it stays so while the page is open`() = test {
        signedIn()
        opened()
        assertEquals("nothing is new to a first look", emptySet<String>(), about.newOnes)

        seen.ids = setOf("a1", "b2")
        opened()
        opened()
        assertEquals(setOf("c3"), about.newOnes)
        assertEquals(setOf("a1", "b2", "c3"), seen.ids)

        viewModel.left()
        opened()
        assertEquals("it was seen the time before", emptySet<String>(), about.newOnes)
    }

    @Test
    fun `a TV that cannot be signed out now is signed out later, and that is said`() = test {
        val tv = SignedInDevice("tv1", "A test TV", isTv = true)
        devices.devices = listOf(phone, tablet, tv)
        val off = HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
        listOf("tv1", "b2").forEach { devices.refusing[it] = off }
        signedIn()
        opened()

        viewModel.signOut(listOf("b2"))
        viewModel.signOut(listOf("tv1"))
        advanceUntilIdle()

        assertEquals(HomePiCall.DID_NOT_ANSWER, listed.stayed["b2"])
        assertEquals("tv1 is told later", listed.stayed["tv1"])
        assertEquals(listOf("tv1"), toldLater)
    }

    @Test
    fun `no name, label, note or address gets into the log or the strip, and the redactor knows them`() = test {
        Breadcrumbs.clear()
        facts = facts.copy(timeZone = "Atlantis/Port", country = "QQ", playsOn = "Den TV")
        signedIn()
        opened()
        viewModel.mark(tablet, kitchen)
        viewModel.signOut(listOf("c3"))
        advanceUntilIdle()

        val logged = Breadcrumbs.snapshot().joinToString("\n") { it.message }
        listOf("Kitchen", "shelf", "Den TV", "192.0.2.7", "Atlantis", "QQ", "Acme Tab", "Example Phone").forEach {
            assertFalse(it, it in logged)
        }
        val redactor = reportRedactorFor("", "", "", builtInBase = "", devices = mine.words.all)
        val said = redactor.redact("saw Kitchen tablet, Lives on the shelf, Acme Tab 5 (12ab), Den TV at 192.0.2.7")
        assertEquals("saw <secret>, <secret>, <secret>, <secret> at <address>", said)
    }
}
