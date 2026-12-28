package com.dewijones92.totum.diagnostics

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.common.testing.AwkwardText
import com.dewijones92.totum.common.testing.EveryRuleRedactor
import com.dewijones92.totum.common.testing.LongRuns
import com.dewijones92.totum.common.testing.QuotedAndShort
import com.dewijones92.totum.data.diagnostics.ReportCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Android matches letters of other alphabets more widely than the JVM, so the same comparison is made there too. */
@RunWith(AndroidJUnit4::class)
class RedactionOnThePhoneTest {

    @Test
    fun leavingOutTheRulesThatCannotMatchRedactsTheSame() {
        listOf(false, true).forEach { keepIdentifiers ->
            val quick = ReportRedactor(AwkwardText.SECRETS, AwkwardText.HOSTS, keepIdentifiers, AwkwardText.NAMES)
            val everyRule = EveryRuleRedactor(
                AwkwardText.SECRETS,
                AwkwardText.HOSTS,
                keepIdentifiers,
                AwkwardText.NAMES,
            )
            val different = AwkwardText.samples(SAMPLES, seed = 349)
                .filter { quick.redact(it) != everyRule.redact(it) }.take(MOST_SHOWN).toList()

            assertEquals(emptyList<String>(), different)
        }
    }

    @Test
    fun valuesInQuotesAndShortAddressesGoAsTheyDoOnTheJvm() {
        listOf(false, true).forEach { keepIdentifiers ->
            val redactor = ReportRedactor(keepIdentifiers = keepIdentifiers)
            (QuotedAndShort.EXPECTED + QuotedAndShort.LONG).forEach { (given, expected) ->
                assertEquals(given.take(SHOWN_CHARS), expected, redactor.redact(given))
            }
        }
    }

    @Test
    fun aLongValueOfNothingButEscapesIsTakenOutAndTheReportGoes() {
        val value = "Zq\\\\\\\"".repeat(LONG_PIECES)

        val cleaned = ReportCleaner(ReportRedactor(keepIdentifiers = true))
            .clean("""{"kind":"crash","trail":"token=\"$value\"","title":"ok"}""").text

        val expected = """{"kind":"crash","trail":"token=\"<redacted>\"","title":"ok"}"""
        assertTrue(cleaned.take(SHOWN_CHARS), cleaned == expected)
    }

    @Test
    fun everyRuleThatTakesARunOfAnyLengthTakesAVeryLongOne() {
        listOf(false, true).forEach { keepIdentifiers ->
            val left = LongRuns.leftBy(ReportRedactor(keepIdentifiers = keepIdentifiers)::redact, keepIdentifiers)

            assertEquals(emptyList<String>(), left)
        }
    }

    @Test
    fun anAddressWithVeryManyPartsHidesNoOtherAddressFromTheRules() {
        val text = "a@b" + ".c".repeat(LONG_PIECES * 2) + " and someone@example.org"

        val cleaned = ReportRedactor().redact(text)

        assertTrue(cleaned.takeLast(SHOWN_CHARS), cleaned.endsWith(" and <email>"))
    }

    private companion object {
        const val SHOWN_CHARS = 80
        const val LONG_PIECES = 40_000
        const val SAMPLES = 8_000
        const val MOST_SHOWN = 5
    }
}
