package com.dewijones92.totum.notifications

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.titleOf

internal class ItemActionToasts(private val context: Context) {

    fun say(reply: ItemActionReply) {
        val message = messageFor(reply)
        Diag.log("item-actions", "dewidebug toast: $message")
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    private fun messageFor(reply: ItemActionReply): String {
        val resources = context.resources
        return when (reply) {
            is ItemActionReply.PlayingNext -> resources.getQuantityString(
                R.plurals.item_action_next,
                reply.items.size,
                reply.items.size,
                ItemShields.titleOf(reply.items.first()),
            )
            is ItemActionReply.Added -> resources.getQuantityString(
                R.plurals.item_action_added,
                reply.items.size,
                reply.items.size,
                ItemShields.titleOf(reply.items.first()),
            )
            is ItemActionReply.NotQueued -> context.getString(R.string.item_action_not_queued)
            is ItemActionReply.Downloading -> resources.getQuantityString(
                R.plurals.item_action_downloading,
                reply.items.size,
                reply.items.size,
                ItemShields.titleOf(reply.items.first()),
            )
            is ItemActionReply.MomentSaved -> context.getString(R.string.item_action_moment_saved, reply.label)
            is ItemActionReply.MomentAlreadyHeld -> context.getString(R.string.item_action_moment_held, reply.label)
            ItemActionReply.NothingFound -> context.getString(R.string.item_action_nothing_found)
        }
    }
}
