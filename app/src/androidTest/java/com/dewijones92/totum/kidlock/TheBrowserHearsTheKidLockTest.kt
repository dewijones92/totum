package com.dewijones92.totum.kidlock

import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.sister.KidLockQuestion
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheBrowserHearsTheKidLockTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TotumApplication
    private val lock get() = app.container.kidLock

    @After
    fun openTheLock() = lock.unlock("the test is over")

    private fun answer(): Boolean? = app.contentResolver.acquireContentProviderClient(KidLockQuestion.AUTHORITY)
        ?.use { it.call(KidLockQuestion.IS_LOCKED, null, null) }
        ?.getBoolean(KidLockQuestion.ANSWER)

    @Test
    fun itSaysWhetherTheKidLockIsOnAndNothingElse() {
        assertEquals(false, answer())
        lock.lock("a test")
        assertEquals(true, answer())
        app.contentResolver.acquireContentProviderClient(KidLockQuestion.AUTHORITY)?.use {
            assertNull(it.call("anything else", null, null))
        }
    }

    @Test
    fun onlyAnAppWithTotumsSignatureMayAsk() {
        val packages = app.packageManager
        val provider = checkNotNull(packages.resolveContentProvider(KidLockQuestion.AUTHORITY, 0))
        assertEquals(KidLockQuestion.PERMISSION, provider.readPermission)
        assertEquals(KidLockQuestion.PERMISSION, provider.writePermission)
        val permission = packages.getPermissionInfo(KidLockQuestion.PERMISSION, PackageManager.GET_META_DATA)
        assertEquals(PermissionInfo.PROTECTION_SIGNATURE, permission.protection)
        assertEquals(KidLockQuestion.TOTUM, permission.packageName)
    }
}
