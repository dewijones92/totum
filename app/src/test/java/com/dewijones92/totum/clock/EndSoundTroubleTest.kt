package com.dewijones92.totum.clock

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EndSoundTroubleTest {
    private val fine = EndSoundInputs(
        alarmVolume = 5,
        filter = NotificationManager.INTERRUPTION_FILTER_ALL,
        alarmsMayPass = true,
        notifies = true,
    )

    @Test
    fun `nothing is said when the end will be heard`() {
        assertNull(endSoundTrouble(fine))
        assertNull(endSoundTrouble(fine.copy(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY)))
        assertNull(endSoundTrouble(fine.copy(filter = NotificationManager.INTERRUPTION_FILTER_ALARMS)))
    }

    @Test
    fun `each thing that keeps the end quiet has its own words`() {
        assertEquals(EndSoundTrouble.NO_VOLUME, endSoundTrouble(fine.copy(alarmVolume = 0)))
        assertEquals(
            EndSoundTrouble.DO_NOT_DISTURB,
            endSoundTrouble(fine.copy(filter = NotificationManager.INTERRUPTION_FILTER_NONE)),
        )
        assertEquals(
            EndSoundTrouble.DO_NOT_DISTURB,
            endSoundTrouble(
                fine.copy(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY, alarmsMayPass = false),
            ),
        )
        assertEquals(EndSoundTrouble.NO_NOTIFICATIONS, endSoundTrouble(fine.copy(notifies = false)))
    }
}
