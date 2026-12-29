package com.dewijones92.totum.treat

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.tell.teller

object TreatRequests {
    fun give(context: Context, treat: Treat?, from: String) {
        if (treat == null) return Diag.warn("treat", "dewidebug a treat was asked for by $from but there is none here")
        Diag.log("treat", "dewidebug treat asked for by $from; status ${treat.status.value}")
        if (treat.status.value is TreatStatus.NotSetUp) {
            context.teller.failed(context.getString(R.string.treat_tile_set_up), "treat")
            return
        }
        treat.tap(from)
    }
}
