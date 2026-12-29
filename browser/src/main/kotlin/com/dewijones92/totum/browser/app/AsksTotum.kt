package com.dewijones92.totum.browser.app

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import com.dewijones92.totum.browser.KidLockSays
import com.dewijones92.totum.common.Diag
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal class AsksTotum(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val asking = Executors.newCachedThreadPool { Thread(it, "asks-totum") }

    fun kidLock(onAnswer: (KidLockSays) -> Unit) {
        val answered = AtomicBoolean()
        val once = { says: KidLockSays -> if (answered.compareAndSet(false, true)) onAnswer(says) }
        main.postDelayed({ once(KidLockSays.NO_ANSWER) }, LONGEST_MS)
        asking.execute {
            val says = ask()
            main.post { once(says) }
        }
    }

    private fun ask(): KidLockSays {
        val packages = context.packageManager
        val signedAlike = packages.checkSignatures(context.packageName, TOTUM)
        return when (signedAlike) {
            PackageManager.SIGNATURE_UNKNOWN_PACKAGE -> KidLockSays.NO_TOTUM
            PackageManager.SIGNATURE_MATCH -> askTheProvider()
            else -> KidLockSays.NO_ANSWER
        }
    }

    private fun askTheProvider(): KidLockSays = try {
        val client = context.contentResolver.acquireUnstableContentProviderClient(Uri.parse("content://$KID_LOCK"))
        val answer = client?.use { it.call(KID_LOCK_CALL, null, null) }
        when {
            answer == null || !answer.containsKey(IS_LOCKED) -> KidLockSays.NO_ANSWER
            answer.getBoolean(IS_LOCKED) -> KidLockSays.LOCKED
            else -> KidLockSays.NOT_LOCKED
        }
    } catch (gone: RemoteException) {
        noAnswer(gone)
    } catch (notAllowed: SecurityException) {
        noAnswer(notAllowed)
    }

    private fun noAnswer(why: Exception): KidLockSays {
        Diag.warn("browser", "dewidebug Totum did not say whether the kid lock is on", why)
        return KidLockSays.NO_ANSWER
    }

    private companion object {
        const val TOTUM = "com.dewijones92.totum"
        const val KID_LOCK = "com.dewijones92.totum.kidlock"
        const val KID_LOCK_CALL = "isLocked"
        const val IS_LOCKED = "locked"
        const val LONGEST_MS = 10_000L
    }
}
