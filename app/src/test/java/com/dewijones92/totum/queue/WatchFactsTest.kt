package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.related.HttpYouTubeRelated
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchFactsTest {
    private fun answering(body: String) = HttpYouTubeRelated(
        InnerTubeClient(
            OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(body.toResponseBody()).build()
            }.build(),
        ),
    )

    private fun page(inIt: String) =
        """{"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[$inIt]}}}}}"""

    @Test
    fun `a good answer without the video in it is no answer, so the page is asked for again`() = runTest {
        val gone = page("""{"backgroundPromoRenderer":{"title":{"simpleText":"This video is not available"}}}""")
        assertNull(answering(gone).watchFactsOf(VIDEO))
        assertNull(answering("{}").watchFactsOf(VIDEO))
    }

    @Test
    fun `a video without a description still says how often it was seen`() = runTest {
        val views = """"videoViewCountRenderer":{"shortViewCount":{"simpleText":"24K views"}}"""
        val facts = answering(page("""{"videoPrimaryInfoRenderer":{"viewCount":{$views}}}""")).watchFactsOf(VIDEO)
        assertEquals("24K views" to null, facts?.viewsText to facts?.description)
    }

    private companion object {
        val VIDEO = MediaItemId("made-up-100")
    }
}
