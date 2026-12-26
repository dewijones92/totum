package com.dewijones92.totum.tell

import android.content.Context
import com.dewijones92.totum.TotumApplication

/** The app's own [Teller], for what has no page to ask: a tile, a shortcut, a receiver, a page of its own. */
internal val Context.teller: Teller get() = (applicationContext as TotumApplication).container.teller
