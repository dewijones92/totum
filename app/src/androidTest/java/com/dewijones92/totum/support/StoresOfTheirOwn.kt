package com.dewijones92.totum.support

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider

/** Lets a test use the stores the app itself uses, with files of its own, so it never touches what the app has kept. */
class StoresOfTheirOwn : ContextWrapper(ApplicationProvider.getApplicationContext()) {
    private val used = mutableSetOf<String>()

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
        val own = "test-only-$name"
        used += own
        return super.getSharedPreferences(own, Context.MODE_PRIVATE)
    }

    fun delete() = used.forEach { deleteSharedPreferences(it) }
}
