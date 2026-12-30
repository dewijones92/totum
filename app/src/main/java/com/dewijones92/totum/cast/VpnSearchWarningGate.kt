package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag

class VpnSearchWarningGate(private val surface: String) {
    var dialogVisible: Boolean = false
        private set
    private var acknowledgedForOpenSearch: Boolean = false

    fun requestOpen(vpnActive: Boolean): Boolean {
        if (!vpnActive) {
            acknowledgedForOpenSearch = false
            dialogVisible = false
            return true
        }
        if (acknowledgedForOpenSearch) return true
        dialogVisible = true
        Diag.log(
            TAG,
            "dewidebug VPN is active while opening device search ($surface); showing warning pop-up",
        )
        return false
    }

    fun continueSearch(): Boolean {
        dialogVisible = false
        acknowledgedForOpenSearch = true
        Diag.log(TAG, "dewidebug user chose to search anyway with VPN active ($surface)")
        return true
    }

    fun dismiss() {
        if (dialogVisible) {
            dialogVisible = false
            Diag.log(TAG, "dewidebug VPN search warning dismissed ($surface)")
        }
    }

    fun searchClosed() {
        acknowledgedForOpenSearch = false
    }

    private companion object {
        const val TAG = "nearby-cast"
    }
}
