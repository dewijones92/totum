package com.dewijones92.totum.diagnostics

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.common.testing.AwkwardText
import com.dewijones92.totum.common.testing.EveryRuleRedactor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Android matches letters of other alphabets more widely than the JVM, so the same comparison is made there too. */
@RunWith(AndroidJUnit4::class)
class RedactionOnThePhoneTest {

    @Test
    fun leavingOutTheRulesThatCannotMatchRedactsTheSame() {
        listOf(false, true).forEach { keepIdentifiers ->
            val quick = ReportRedactor(AwkwardText.SECRETS, AwkwardText.HOSTS, keepIdentifiers)
            val everyRule = EveryRuleRedactor(AwkwardText.SECRETS, AwkwardText.HOSTS, keepIdentifiers)
            val different = AwkwardText.samples(SAMPLES, seed = 349)
                .filter { quick.redact(it) != everyRule.redact(it) }.take(MOST_SHOWN).toList()

            assertEquals(emptyList<String>(), different)
        }
    }

    private companion object {
        const val SAMPLES = 8_000
        const val MOST_SHOWN = 5
    }
}
