package com.dewijones92.totum.cli.serve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class ServicesTimeZoneTest {

    private val composeFiles = File("../server").canonicalFile.listFiles().orEmpty()
        .map { it.resolve("docker-compose.yml") }
        .filter { it.isFile && "../totum-cli" in it.readText() }

    private val program = Files.createTempDirectory("zone").toFile().resolve("Zone.java").apply {
        writeText(
            """
            import java.time.Instant;
            import java.time.ZoneId;

            class Zone {
                public static void main(String[] args) {
                    var rules = ZoneId.systemDefault().getRules();
                    System.out.print(rules.getOffset(Instant.parse("2027-01-15T12:00:00Z")) + " ");
                    System.out.print(rules.getOffset(Instant.parse("2027-07-15T12:00:00Z")));
                }
            }
            """.trimIndent()
        )
    }

    private fun winterAndSummerWith(zone: String): String {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(java, program.path).redirectErrorStream(true)
            .apply { environment()["TZ"] = zone }
            .start()
        val said = process.inputStream.bufferedReader().readText()
        assertTrue(process.waitFor(WAIT_S, TimeUnit.SECONDS))
        return said
    }

    @Test
    fun `every service that runs the command-line tool gives Java a zone with London's winter and summer time`() {
        val names = composeFiles.map { it.parentFile.name }
        assertTrue(names.toString(), names.containsAll(listOf("totum-fetch", "ai-service")))

        val offsets = composeFiles.associate { file ->
            val zone = ZONE.find(file.readText())?.groupValues?.get(1)
            file.parentFile.name to (zone?.let { "$it: ${winterAndSummerWith(it)}" } ?: "no TZ")
        }

        val wrong = offsets.filterValues { !it.endsWith(": Z +01:00") }
        assertEquals(offsets.toString(), emptyMap<String, String>(), wrong)
    }

    private companion object {
        const val WAIT_S = 30L
        val ZONE = Regex("""(?m)^\s+TZ:\s*(\S+)\s*$""")
    }
}
