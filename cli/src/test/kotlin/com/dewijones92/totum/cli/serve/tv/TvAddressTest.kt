package com.dewijones92.totum.cli.serve.tv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The gate's own table of addresses, read here too: a mistake in nginx must open nothing more. */
class TvAddressTest {

    private val table = Json.parseToJsonElement(File("../server/totum-auth/tv-addresses.json").readText()).jsonObject
    private val tv = table.getValue("tv").jsonPrimitive.content
    private val session = table.getValue("session").jsonPrimitive.content

    private fun written(list: JsonElement): List<String> = list.jsonArray.map {
        it.jsonPrimitive.content
            .replace("{tv}", tv)
            .replace("{TV}", tv.uppercase())
            .replace("{other}", table.getValue("other").jsonPrimitive.content)
            .replace("{session}", session)
            .replace("{SESSION}", session.uppercase())
            .replace("{session cut short}", session.dropLast(1))
            .also { address -> check('{' !in address) { "$address has a name this test does not know" } }
    }

    private fun read(address: String) = TvAddress.read(address.removePrefix("/fetch"))

    @Test
    fun `every address the gate opens for a TV is understood, as that TV's`() {
        val own = written(table.getValue("own"))
        assertTrue("the table was read", own.size >= 15)
        assertEquals(emptyList<String>(), own.filter { read(it)?.tv != tv })
        assertEquals(TvAddress.Screen(tv, "poll"), read("/fetch/tv/$tv/screen/poll"))
        val stream = TvAddress.Stream(tv, session, "/c/$session/audio/12.m4s")
        assertEquals(stream, read("/fetch/tv/$tv/c/$session/audio/12.m4s"))
    }

    @Test
    fun `no address the gate refuses to a TV is understood as that TV's`() {
        val not = table.getValue("not").jsonObject.values.flatMap(::written)
        assertTrue("the table was read", not.size > 80)
        assertEquals(emptyList<String>(), not.filter { read(it)?.tv == tv })
    }
}
