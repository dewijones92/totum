package com.dewijones92.totum.pictures

import com.dewijones92.totum.mobiledata.BYTES_PER_MB
import com.dewijones92.totum.mobiledata.MobileDataState
import com.dewijones92.totum.settings.AppPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PicturesMayUseMobileDataTest {

    private val settings = AppPreferences.Settings(autoDownloadWifiOnly = false, dataLimitMb = 500)

    private fun used(megabytes: Long) =
        MobileDataState(LocalDate.of(2026, 12, 24), megabytes * BYTES_PER_MB, metered = true)

    @Test
    fun `pictures use mobile data only under the daily limit and with Wi-Fi only off`() {
        assertTrue("under the limit", picturesMayUseMobileData(settings, used(499)))
        assertTrue("no limit set", picturesMayUseMobileData(settings.copy(dataLimitMb = 0), used(9_000)))
        assertFalse("the limit is reached", picturesMayUseMobileData(settings, used(500)))
        assertFalse("Wi-Fi only", picturesMayUseMobileData(settings.copy(autoDownloadWifiOnly = true), used(0)))
    }
}
