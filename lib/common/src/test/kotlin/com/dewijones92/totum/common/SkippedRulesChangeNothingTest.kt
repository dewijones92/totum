package com.dewijones92.totum.common

import com.dewijones92.totum.common.testing.AwkwardText
import com.dewijones92.totum.common.testing.EveryRuleRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkippedRulesChangeNothingTest {

    private fun differences(keepIdentifiers: Boolean): List<String> {
        val quick = ReportRedactor(AwkwardText.SECRETS, AwkwardText.HOSTS, keepIdentifiers, AwkwardText.NAMES)
        val everyRule = EveryRuleRedactor(AwkwardText.SECRETS, AwkwardText.HOSTS, keepIdentifiers, AwkwardText.NAMES)
        return AwkwardText.samples(SAMPLES, seed = 349)
            .filter { quick.redact(it) != everyRule.redact(it) }.take(MOST_SHOWN).toList()
    }

    @Test
    fun `leaving out the rules that cannot match gives the same text as running every rule`() {
        assertEquals(emptyList<String>(), differences(keepIdentifiers = false))
        assertEquals(emptyList<String>(), differences(keepIdentifiers = true))
    }

    @Test
    fun `the awkward text sets off every kind of rule`() {
        val redactor = ReportRedactor(AwkwardText.SECRETS, AwkwardText.HOSTS)
        val out = AwkwardText.samples(FEW, seed = 1).joinToString("\n") { redactor.redact(it) }

        listOf(
            ReportRedactor.SECRET,
            ReportRedactor.HOME_SERVER,
            ReportRedactor.EMAIL,
            ReportRedactor.ADDRESS,
            ReportRedactor.LINK,
            ReportRedactor.REDACTED,
            ReportRedactor.PATH_REMOVED,
        ).forEach { assertTrue("$it never appeared", it in out) }
    }

    private companion object {
        const val SAMPLES = 60_000
        const val FEW = 500
        const val MOST_SHOWN = 5
    }
}
