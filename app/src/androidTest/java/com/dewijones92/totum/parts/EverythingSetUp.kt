package com.dewijones92.totum.parts

import android.content.Context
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
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.durations.VideoLengths
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.kidlock.KidTv
import com.dewijones92.totum.kidlock.kidTvFor
import com.dewijones92.totum.longones.LongOnes
import com.dewijones92.totum.longones.longOnesOf
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.treat.Treat
import com.dewijones92.totum.treat.treatFor
import com.dewijones92.totum.trip.TripMode
import com.dewijones92.totum.trip.tripModeFor
import com.dewijones92.totum.video.LengthCheck
import java.io.File

internal class EverythingSetUp(context: Context, fake: FakeAppContainer) : AppContainer by fake {
    private val files = File(context.cacheDir, "every-part-${System.nanoTime()}").apply { mkdirs() }

    override val kidTv: KidTv = kidTvFor(fake, context)
    override val treat: Treat = treatFor(fake, context)
    override val tripMode: TripMode = tripModeFor(fake, context)
    override val longOnes: LongOnes = longOnesOf(
        fake,
        files,
        unmetered = { true },
        playStates = { emptyMap() },
        lengths = VideoLengths(File(files, "lengths.json"), ask = { LengthCheck.Unknown("nobody is asked here") }),
    )
    override val phoneInbox: PhoneInboxHub = noPhones()
    override val jellyfin: JellyfinApi = object : JellyfinApi {
        override suspend fun browse(parent: String?, start: Int): HomeAnswer<JellyfinListing> =
            HomeAnswer.Ok(JellyfinListing(title = "Jellyfin", items = emptyList()))

        override fun streamUrl(item: JellyfinItem): HttpUrl = HttpUrl.of("https://pi.example/${item.id}")
    }

    fun tidy() {
        files.deleteRecursively()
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
