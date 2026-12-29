package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import org.mozilla.geckoview.WebRequestError

internal enum class Trouble(@param:StringRes val says: Int) {
    NO_NETWORK(R.string.trouble_no_network),
    NOT_FOUND(R.string.trouble_not_found),
    NO_ANSWER(R.string.trouble_no_answer),
    NOT_SAFE(R.string.trouble_not_safe),
    DANGEROUS(R.string.trouble_dangerous),
    HOME(R.string.trouble_home),
    CRASHED(R.string.trouble_crashed),
    OTHER(R.string.trouble_other),
    ;

    companion object {
        fun of(error: WebRequestError): Trouble = when {
            error.category == WebRequestError.ERROR_CATEGORY_SECURITY -> NOT_SAFE
            error.category == WebRequestError.ERROR_CATEGORY_SAFEBROWSING -> DANGEROUS
            else -> BY_CODE[error.code] ?: OTHER
        }

        private val BY_CODE = mapOf(
            WebRequestError.ERROR_OFFLINE to NO_NETWORK,
            WebRequestError.ERROR_UNKNOWN_HOST to NOT_FOUND,
            WebRequestError.ERROR_CONNECTION_REFUSED to NO_ANSWER,
            WebRequestError.ERROR_NET_TIMEOUT to NO_ANSWER,
            WebRequestError.ERROR_NET_RESET to NO_ANSWER,
            WebRequestError.ERROR_NET_INTERRUPT to NO_ANSWER,
            WebRequestError.ERROR_LOCAL_NETWORK_ACCESS_DENIED to HOME,
            WebRequestError.ERROR_HTTPS_ONLY to NOT_SAFE,
            WebRequestError.ERROR_BAD_HSTS_CERT to NOT_SAFE,
        )
    }
}
