package com.dewijones92.totum.diagnostics

/** The time each stage of a build takes, the most memory the app holds in it, and what the phone has left. */
internal class BuildMeter(
    private val memory: BuildMemory,
    private val nanos: () -> Long = System::nanoTime,
) {
    private class Stage(
        val name: String,
        val startedNanos: Long,
        val startedProcessorNanos: Long,
        val startedAllocated: Long,
    ) {
        var tookMs = 0L
        var processorMs = 0L
        var heapMost = 0L
        var nativeMost = 0L
        var heapAfter = 0L
        var allocated = 0L
    }

    private val began = nanos()
    private val heapBefore = memory.heapBytes()
    private val nativeBefore = memory.nativeBytes()
    private val phoneBefore = memory.phone()
    private val stages = mutableListOf<Stage>()
    private var leastAvailable = phoneBefore.availableBytes

    @Volatile
    var phone: PhoneMemory = phoneBefore
        private set

    /** How much more the app holds than when the build began. */
    @Volatile
    var grownBytes: Long = 0
        private set

    @Synchronized
    fun stage(name: String) {
        endStage()
        stages += Stage(name, nanos(), memory.processorNanos(), memory.allocatedBytes())
        sample()
    }

    @Synchronized
    fun sample() {
        val heap = memory.heapBytes()
        val native = memory.nativeBytes()
        phone = memory.phone()
        leastAvailable = minOf(leastAvailable, phone.availableBytes)
        grownBytes = heap - heapBefore + native - nativeBefore
        stages.lastOrNull()?.let {
            it.heapMost = maxOf(it.heapMost, heap)
            it.nativeMost = maxOf(it.nativeMost, native)
        }
    }

    /** Says what it gave back. What is still too much or too little after it is not rubbish. */
    fun clearRubbish(): String {
        val before = memoryNow()
        memory.clearRubbish()
        sample()
        return "$before before, ${memoryNow()} after"
    }

    @Synchronized
    fun end() {
        endStage()
    }

    private fun endStage() {
        sample()
        stages.lastOrNull()?.let {
            it.tookMs = (nanos() - it.startedNanos) / NANOS_PER_MS
            it.processorMs = ((memory.processorNanos() - it.startedProcessorNanos) / NANOS_PER_MS).coerceAtLeast(0)
            it.heapAfter = memory.heapBytes()
            it.allocated = memory.allocatedBytes() - it.startedAllocated
        }
    }

    @Synchronized
    fun reached(): String = stages.lastOrNull()?.name ?: "starting"

    fun tookMs(): Long = (nanos() - began) / NANOS_PER_MS

    fun memoryNow(): String = "java heap ${mb(memory.heapBytes())} MB, native heap ${mb(memory.nativeBytes())} MB, " +
        "${mb(phone.availableBytes)} MB available on the phone"

    @Synchronized
    fun words(): String {
        val heapMost = maxOf(heapBefore, stages.maxOfOrNull { it.heapMost } ?: 0)
        val nativeMost = maxOf(nativeBefore, stages.maxOfOrNull { it.nativeMost } ?: 0)
        return "the phone had ${mb(phoneBefore.availableBytes)} MB available at the start, " +
            "${mb(leastAvailable)} MB at least and ${mb(phone.availableBytes)} MB at the end, " +
            "Android's line is ${mb(phone.lineBytes)} MB; " +
            "java heap ${mb(heapBefore)} MB before and ${mb(heapMost)} MB at most, " +
            "native heap ${mb(nativeBefore)} MB before and ${mb(nativeMost)} MB at most; stages: " +
            stages.joinToString("; ") {
                "${it.name} ${it.tookMs}ms (processor ${it.processorMs}ms, java heap ${mb(it.heapMost)} MB and " +
                    "native heap ${mb(it.nativeMost)} MB at most, java heap ${mb(it.heapAfter)} MB after, " +
                    "${mb(it.allocated)} MB asked for)"
            }
    }

    private fun mb(bytes: Long): Long = bytes / MemoryRule.BYTES_PER_MB

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
