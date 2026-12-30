package com.dewijones92.totum.tell

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

/** A change of the YouTube account that a page shows before YouTube has answered, and the words for a refusal. */
enum class AccountChange(@param:StringRes val refused: Int) {
    LIKE(R.string.account_refused_like),
    UNLIKE(R.string.account_refused_unlike),
    DISLIKE(R.string.account_refused_dislike),
    UNDISLIKE(R.string.account_refused_undislike),
    SAVE_FOR_LATER(R.string.account_refused_save),
    TAKE_OUT_OF_LATER(R.string.account_refused_unsave),
    SUBSCRIBE(R.string.follow_failed_subscribe),
    UNSUBSCRIBE(R.string.follow_failed_unsubscribe),
    ;

    companion object {
        fun subscribing(on: Boolean): AccountChange = if (on) SUBSCRIBE else UNSUBSCRIBE

        fun saving(on: Boolean): AccountChange = if (on) SAVE_FOR_LATER else TAKE_OUT_OF_LATER
    }
}

/** Told when a page takes back what it had shown, with the name of the video or channel it was about. */
fun interface TellsTakenBack {
    fun takenBack(change: AccountChange, name: String?)
}

internal fun Resources.refused(change: AccountChange, name: String?): String =
    getString(change.refused, name ?: getString(R.string.account_refused_unnamed))

class TakenBackAloud(private val context: Context, private val teller: Teller) : TellsTakenBack {
    override fun takenBack(change: AccountChange, name: String?) {
        Diag.warn("account", "dewidebug YouTube did not take $change, so the page took it back and says so")
        teller.failed(context.resources.refused(change, name), "account")
    }
}
