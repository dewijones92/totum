package com.dewijones92.totum.browser.app

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.mozilla.geckoview.GeckoResult
import java.net.InetAddress
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

internal class FakeWeb(private val answer: (String) -> MockResponse) : AutoCloseable {
    val asked = CopyOnWriteArrayList<RecordedRequest>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request
                return answer(request.target)
            }
        }
        start()
    }
    val port: Int = server.port

    fun at(path: String, host: String = NEWS): String = "http://$host:$port$path"

    fun paths(): List<String> = asked.map { it.target }

    override fun close() = server.close()

    companion object {
        const val NEWS = "news.example"
        const val ADS = "ads.example"
        const val HIDDEN_HOME = "rebind.example"
        val PUBLIC = listOf(NEWS, ADS)
        val NAMES = PUBLIC + HIDDEN_HOME

        fun onTheInternet(): GeckoResult<Array<InetAddress>> =
            GeckoResult.fromValue(arrayOf(InetAddress.getByName("93.184.215.14")))

        fun page(title: String, body: String, vararg headers: Pair<String, String>): MockResponse =
            MockResponse.Builder()
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .addHeader("Date", DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC)))
                .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
                .body("<!DOCTYPE html><html><head><title>$title</title></head><body>$body</body></html>")
                .build()

        fun goesTo(address: String): MockResponse =
            MockResponse.Builder().code(MOVED).addHeader("Location", address).build()

        fun nothing(): MockResponse = MockResponse.Builder().code(NOT_THERE).build()

        private const val MOVED = 302
        private const val NOT_THERE = 404
    }
}
