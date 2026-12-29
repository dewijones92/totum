package com.dewijones92.totum.homeserver

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer

/** Opens the home server's sign-in page in a browser. Its address holds this device's name, so it is not logged. */
internal fun Context.signInToTheHomeServer(container: AppContainer, base: String) {
    Diag.log("auth", "dewidebug opening the sign-in page of the home server")
    val page = container.homeServerSignIn.begin(base, container.signInName.forSigningIn())
    try {
        startActivity(Intent(Intent.ACTION_VIEW, page.toUri()))
    } catch (e: ActivityNotFoundException) {
        Diag.warn("auth", "no app can open the sign-in page: ${e.javaClass.simpleName}")
        container.teller.failed(getString(R.string.link_no_app), "auth")
    }
}
