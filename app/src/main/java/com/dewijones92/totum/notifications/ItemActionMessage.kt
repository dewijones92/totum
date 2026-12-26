package com.dewijones92.totum.notifications

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.tell.Message

internal fun itemActionMessage(context: Context, reply: ItemActionReply): Message {
    val words = itemActionWords(context, reply)
    Diag.log("item-actions", "dewidebug told: $words")
    return when (reply) {
        is ItemActionReply.NotQueued, ItemActionReply.NothingFound -> Message.Failure(words, "item-actions")
        else -> Message.Plain(words, "item-actions")
    }
}

private fun itemActionWords(context: Context, reply: ItemActionReply): String {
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
