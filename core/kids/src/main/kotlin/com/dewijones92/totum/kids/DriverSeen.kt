package com.dewijones92.totum.kids

import android.graphics.Bitmap

class DriverSeen(val driver: Driver = Driver(), val photo: Bitmap? = null, val known: Boolean = true) {
    fun told(): String = if (known) driver.face.name.lowercase() else "not read yet"
}
