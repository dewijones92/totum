package com.dewijones92.totum.browser.app

internal fun Page.back() {
    if (hidesThePageBefore) {
        leavesTheFailedOne()
    } else {
        steps {
            if (isStuck) {
                leavesTheFailedOne()
            } else {
                leavesWhatWasAsked()
                isTrusted = true
            }
            session.goBack()
        }
    }
}

internal fun Page.forward() = steps {
    leavesWhatWasAsked()
    trouble = null
    isTrusted = true
    session.goForward()
}

internal fun Page.loadsAgain() = steps { session.reload() }

private fun Page.steps(takeIt: () -> Unit) {
    if (mayLoad()) takeIt() else note = R.string.note_blocker_stopped
}

private fun Page.leavesTheFailedOne() {
    leavesWhatWasAsked()
    trouble = null
    lastAsked = address
}
