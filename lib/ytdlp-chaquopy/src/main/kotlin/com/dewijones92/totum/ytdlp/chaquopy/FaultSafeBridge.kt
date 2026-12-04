package com.dewijones92.totum.ytdlp.chaquopy

import com.chaquo.python.PyException
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.ytdlp.bridge.bridgeFaultJson

internal fun interface BridgeTransport {
    fun call(function: String, args: Array<out Any?>): String?
}

public interface BridgeLog {
    public fun log(line: String)
}

internal class FaultSafeBridge(private val transport: BridgeTransport) {

    fun call(function: String, vararg args: Any?): String =
        try {
            transport.call(function, args).orEmpty()
        } catch (fault: PyException) {
            Vitals.add("engine.pythonErrors")
            Diag.warn("engine", "dewidebug python error in $function, reported as a failure rather than thrown", fault)
            bridgeFaultJson(function, fault)
        }
}
