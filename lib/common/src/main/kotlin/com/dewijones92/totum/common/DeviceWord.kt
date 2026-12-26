package com.dewijones92.totum.common

/**
 * What the device in the hand is called, for the few sentences that code writes itself. The app sets it at start
 * from its own texts, which the build turns into "tablet" for a big screen (ADR 292). Log lines keep saying "phone".
 */
public object DeviceWord {

    public const val PHONE: String = "phone"

    @Volatile
    public var word: String = PHONE

    public val thisDevice: String get() = "this $word"
}
