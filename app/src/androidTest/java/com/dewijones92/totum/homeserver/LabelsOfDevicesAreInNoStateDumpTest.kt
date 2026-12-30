package com.dewijones92.totum.homeserver

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.data.home.DeviceLabels
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand.eventually
import com.dewijones92.totum.support.WhatLeavesThePhone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The real file of the labels, and a state dump that is built from the files of the app as it is (ADR 341). */
class LabelsOfDevicesAreInNoStateDumpTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = (context as TotumApplication).container
    private val labels = container.myDevices.labels
    private val file = File(context.dataDir, "shared_prefs/$NAME.xml")
    private var before = DeviceLabels()

    @Before
    fun writeALabelAndANote() {
        before = labels.labels.value
        labels.change { it.put(SignedInDevice(SIGN_IN, "Acme Tab 5 (77c1)"), DeviceMark(LABEL, "🧮", NOTE)) }
    }

    @After
    fun tidy() = labels.change { before }

    @Test
    fun aStateDumpHasNeitherTheWordsNorTheirFile() {
        assertTrue("the label is not in its file", eventually { file.exists() && LABEL in file.readText() })

        val leaves = WhatLeavesThePhone(context, container, "LabelsOfDevicesAreInNoStateDumpTest")
        leaves.assertNoStateOf(listOf(LABEL, NOTE, SIGN_IN))
        leaves.assertNoStateHasTheFile(NAME)
    }

    private companion object {
        const val NAME = "totum_my_devices"
        const val SIGN_IN = "made-up-sign-in-b2"
        const val LABEL = "Tablet with a made-up label"
        const val NOTE = "Lies under a made-up shelf"
    }
}
