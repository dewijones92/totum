package com.dewijones92.totum.diagnostics

/** The time each stage of a build takes, and the most memory the app holds in it. */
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
    private val stages = mutableListOf<Stage>()

    @Volatile
    var memoryLow: Boolean = false
        private set

    @Synchronized
    fun stage(name: String) {
        endStage()
        stages += Stage(name, nanos(), memory.processorNanos(), memory.allocatedBytes())
        sample()
    }

    @Synchronized
    fun sample() {
        if (memory.isLow()) memoryLow = true
        stages.lastOrNull()?.let {
            it.heapMost = maxOf(it.heapMost, memory.heapBytes())
            it.nativeMost = maxOf(it.nativeMost, memory.nativeBytes())
        }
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

    fun memoryNow(): String = "java heap ${mb(memory.heapBytes())} MB, native heap ${mb(memory.nativeBytes())} MB"

    @Synchronized
    fun words(): String {
        val heapMost = maxOf(heapBefore, stages.maxOfOrNull { it.heapMost } ?: 0)
        val nativeMost = maxOf(nativeBefore, stages.maxOfOrNull { it.nativeMost } ?: 0)
        return "java heap ${mb(heapBefore)} MB before and ${mb(heapMost)} MB at most, " +
            "native heap ${mb(nativeBefore)} MB before and ${mb(nativeMost)} MB at most; stages: " +
            stages.joinToString("; ") {
                "${it.name} ${it.tookMs}ms (processor ${it.processorMs}ms, java heap ${mb(it.heapMost)} MB and " +
                    "native heap ${mb(it.nativeMost)} MB at most, java heap ${mb(it.heapAfter)} MB after, " +
                    "${mb(it.allocated)} MB asked for)"
            }
    }

    private fun mb(bytes: Long): Long = bytes / BYTES_PER_MB

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val BYTES_PER_MB = 1024L * 1024L
    }
}
