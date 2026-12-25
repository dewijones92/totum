package com.dewijones92.totum.support

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The format matrix waits for the media store only when this look finds its folder. */
class PhoneMediaFixturesTest {

    private val download = "${PhoneMediaFixtures.SHARED_STORAGE}/Download/$NAME"
    private val ofAnApp = "${PhoneMediaFixtures.APPS_OWN}/$NAME"

    @After
    fun tearDown() {
        PhoneMediaFixtures.shell("rmdir $download")
        PhoneMediaFixtures.shell("rmdir $ofAnApp")
    }

    @Test
    fun aFolderInSharedStorageIsFoundBeforeAnythingIsScanned() {
        assertFalse("$NAME is there before the test made it", PhoneMediaFixtures.hasFolder(NAME))

        PhoneMediaFixtures.shell("mkdir -p $download")

        assertTrue("$download was made and not found", PhoneMediaFixtures.hasFolder(NAME))
    }

    @Test
    fun aFolderAmongTheAppsOwnFilesDoesNotCount() {
        PhoneMediaFixtures.shell("mkdir -p $ofAnApp")
        assertTrue("$ofAnApp could not be made", PhoneMediaFixtures.shell("find $ofAnApp -type d").isNotBlank())

        assertFalse("$ofAnApp counted as shared storage", PhoneMediaFixtures.hasFolder(NAME))
    }
}

private const val NAME = "totum-folder-lookup-test"
