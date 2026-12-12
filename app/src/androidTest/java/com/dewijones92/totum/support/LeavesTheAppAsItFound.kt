package com.dewijones92.totum.support

import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

class LeavesTheAppAsItFound : TestRule {

    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        @Suppress("TooGenericExceptionCaught")
        override fun evaluate() {
            val found = FoundAppState.take()
            var failure: Throwable? = null
            try {
                base.evaluate()
            } catch (thrown: Throwable) {
                failure = thrown
            }
            val problems = found.putBack()
            if (failure != null) {
                problems.forEach { failure.addSuppressed(AssertionError("not put back after the test: $it")) }
                throw failure
            }
            check(problems.isEmpty()) {
                "${description.displayName} left the real app changed: ${problems.joinToString("; ")}"
            }
        }
    }

    companion object {
        const val OUTERMOST = Int.MIN_VALUE
    }
}
