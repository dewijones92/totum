package com.dewijones92.totum.parts

import com.dewijones92.totum.browser.BrowserApp
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.JellyfinApi
import com.dewijones92.totum.data.inbox.InMemoryNewFromPhones
import com.dewijones92.totum.data.inbox.InboxAnswer
import com.dewijones92.totum.data.inbox.InboxSend
import com.dewijones92.totum.data.inbox.NewFromPhones
import com.dewijones92.totum.data.inbox.PhoneInboxApi
import com.dewijones92.totum.data.inbox.PhoneInboxSync
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinListing
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.WhatsNewLists
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.durations.VideoLengths
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.kidlock.KidTv
import com.dewijones92.totum.kidlock.kidTvFor
import com.dewijones92.totum.longones.LongOnes
import com.dewijones92.totum.longones.longOnesOf
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.support.StoresOfTheirOwn
import com.dewijones92.totum.treat.Treat
import com.dewijones92.totum.treat.treatFor
import com.dewijones92.totum.trip.TripMode
import com.dewijones92.totum.trip.tripModeFor
import com.dewijones92.totum.update.LastSeenVersion
import com.dewijones92.totum.update.WhatsNew
import com.dewijones92.totum.video.LengthCheck
import java.io.File

internal class EverythingSetUp(fake: FakeAppContainer) : AppContainer by fake {
    private val stores = StoresOfTheirOwn()
    private val files = File(stores.cacheDir, "every-part-${System.nanoTime()}").apply { mkdirs() }

    override val kidTv: KidTv = kidTvFor(fake, stores)
    override val treat: Treat = treatFor(fake, stores)
    override val tripMode: TripMode = tripModeFor(fake, stores)
    override val longOnes: LongOnes = longOnesOf(
        fake,
        files,
        unmetered = { true },
        playStates = { emptyMap() },
        lengths = VideoLengths(File(files, "lengths.json"), ask = { LengthCheck.Unknown("nobody is asked here") }),
    )
    override val phoneInbox: PhoneInboxHub = noPhones()
    override val browser: BrowserApp = aBrowserCalled("com.example.not.installed")
    override val jellyfin: JellyfinApi = object : JellyfinApi {
        override suspend fun browse(parent: String?, start: Int): HomeAnswer<JellyfinListing> =
            HomeAnswer.Ok(JellyfinListing(title = "Jellyfin", items = emptyList()))

        override fun streamUrl(item: JellyfinItem): HttpUrl = HttpUrl.of("https://pi.example/${item.id}")
    }

    override val whatsNew: WhatsNew = WhatsNew(
        "0.1.2",
        { ReleaseLookup.Unavailable("nobody is asked here") },
        WhatsNewLists({ FetchResult.Failure("nobody is asked here") }, File(files, "whats-new.json")),
        object : LastSeenVersion {
            override var value: String? = "0.1.2"
        },
    ) { false }

    fun tidy() {
        files.deleteRecursively()
        stores.delete()
    }

    private fun noPhones(): PhoneInboxHub {
        val me = Requester("phone-a", "Phone A")
        val api = object : PhoneInboxApi {
            override suspend fun poll(me: Requester): HomeAnswer<InboxAnswer> =
                HomeAnswer.Ok(InboxAnswer())

            override suspend fun send(send: InboxSend): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)

            override suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)
        }
        val received = NewFromPhones(InMemoryNewFromPhones())
        return PhoneInboxHub(
            received,
            PhoneInboxSync({ api }, { me }, received),
            { error("nothing is sent in this test") },
            { me },
            Operations(),
        )
    }
}
