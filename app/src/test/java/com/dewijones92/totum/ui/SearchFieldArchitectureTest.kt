package com.dewijones92.totum.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class SearchFieldArchitectureTest {

    @Test
    fun `a field with a search key is drawn by the shared search box only`() {
        val drawn = File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && "ImeAction.Search" in it.readText() }
            .map { it.name }
            .toList()

        assertEquals("Use SearchBox or SearchPill from ui/common", listOf("SearchBox.kt"), drawn)
    }
}
