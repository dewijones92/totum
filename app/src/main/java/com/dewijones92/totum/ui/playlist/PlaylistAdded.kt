package com.dewijones92.totum.ui.playlist

import android.content.res.Resources
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.playlist.PlaylistAddition
import com.dewijones92.totum.ui.common.SnackbarOffers

fun addedText(resources: Resources, done: PlaylistAddition): String {
    val couldNot = done.couldNot.takeIf { it > 0 }
        ?.let { resources.getQuantityString(R.plurals.playlist_added_could_not, it, it) }
    val already = done.already.takeIf { it > 0 && done.added > 0 }
        ?.let { resources.getQuantityString(R.plurals.playlist_added_already, it, it) }
    val main = when {
        done.added > 0 -> resources.getString(R.string.playlist_added, done.added, done.name)
        done.already > 0 ->
            resources.getQuantityString(R.plurals.playlist_added_none_new, done.already, done.already, done.name)
        else -> return resources.getString(R.string.playlist_added_nothing, done.name)
    }
    return listOfNotNull(main, already, couldNot).joinToString(" · ")
}

fun SnackbarOffers?.sayAdded(resources: Resources, done: PlaylistAddition) {
    Diag.log(
        "playlist",
        "dewidebug added ${done.added} to \"${done.name}\" (${done.id.value}): ${done.already} already there, " +
            "${done.couldNot} could not be added${if (this == null) "; no snackbar here to say so" else ""}",
    )
    if (done.added + done.already == 0) {
        this?.failed(addedText(resources, done), "playlist")
        return
    }
    this?.offer(addedText(resources, done), resources.getString(R.string.playlist_added_open), "playlist") {
        PlaylistRequests.open(done.id, "the added-to-playlist message")
    }
}
