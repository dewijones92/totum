package com.dewijones92.totum.pictures

import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.network.HttpException
import coil3.network.NetworkResponse
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class YouTubeThumbnailFallbackFetcherTest {

    @Test
    fun `falls back when primary returns 404`() = runTest {
        var fellBack = false
        val expected = SourceFetchResult(
            source = ImageSource(file = File("fallback.jpg").toOkioPath(), fileSystem = FileSystem.SYSTEM),
            mimeType = "image/jpeg",
            dataSource = DataSource.NETWORK,
        )
        val fetcher = YouTubeThumbnailFallbackFetcher(
            primary = Fetcher { throw HttpException(NetworkResponse(code = 404)) },
            fallback = {
                fellBack = true
                expected
            },
        )

        val result = fetcher.fetch()

        assertTrue(fellBack)
        assertSame(expected, result)
    }

    @Test
    fun `rethrows non-gone http errors without calling fallback`() = runTest {
        var fellBack = false
        val fetcher = YouTubeThumbnailFallbackFetcher(
            primary = Fetcher { throw HttpException(NetworkResponse(code = 503)) },
            fallback = {
                fellBack = true
                null
            },
        )

        val thrown = runCatching { fetcher.fetch() }.exceptionOrNull()

        assertTrue(thrown is HttpException)
        assertEquals(503, (thrown as HttpException).response.code)
        assertFalse(fellBack)
    }
}
