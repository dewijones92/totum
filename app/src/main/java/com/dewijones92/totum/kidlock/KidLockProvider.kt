package com.dewijones92.totum.kidlock

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.sister.KidLockQuestion

class KidLockProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val totum = context?.applicationContext as? TotumApplication
        if (method != KidLockQuestion.IS_LOCKED || totum == null) return null
        val locked = totum.container.kidLock.locked.value
        Diag.log("kidlock", "dewidebug the browser asked whether the kid lock is on [locked=$locked]")
        return Bundle().apply { putBoolean(KidLockQuestion.ANSWER, locked) }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
