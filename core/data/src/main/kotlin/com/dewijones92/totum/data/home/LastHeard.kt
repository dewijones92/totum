package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
public data class LastHeardJobs(val atEpochMs: Long, val jobs: List<HomeJob>)

public sealed interface HomeHeard {
    public data class Live(val atEpochMs: Long) : HomeHeard

    public data class LastHeard(val atEpochMs: Long, val fromDisk: Boolean) : HomeHeard

    public data object Never : HomeHeard

    public val isLive: Boolean get() = this is Live

    public val heardAtEpochMs: Long?
        get() = when (this) {
            is Live -> atEpochMs
            is LastHeard -> atEpochMs
            Never -> null
        }
}

public class HomeView(public val jobs: List<HomeJob>, public val heard: HomeHeard) {
    public val stale: Boolean get() = heard is HomeHeard.LastHeard

    public val liveJobs: List<HomeJob> get() = if (stale) emptyList() else jobs

    public companion object {
        public val EMPTY: HomeView = HomeView(emptyList(), HomeHeard.Never)
    }
}

public interface LastHeardStore {
    public fun load(): LastHeardJobs?

    public fun save(heard: LastHeardJobs)
}

public class InMemoryLastHeard(private var held: LastHeardJobs? = null) : LastHeardStore {
    override fun load(): LastHeardJobs? = held

    override fun save(heard: LastHeardJobs) {
        held = heard
    }
}

public class FileLastHeard(private val file: File) : LastHeardStore {
    override fun load(): LastHeardJobs? {
        if (!file.isFile) return null
        return try {
            AskJson.decodeFromString(LastHeardJobs.serializer(), file.readText())
        } catch (failure: kotlinx.serialization.SerializationException) {
            unreadable(failure.javaClass.simpleName)
        } catch (failure: java.io.IOException) {
            unreadable(failure.javaClass.simpleName)
        }
    }

    private fun unreadable(why: String): LastHeardJobs? {
        Diag.warn(TAG, "dewidebug the saved home job list could not be read ($why); starting without it")
        file.keepAsideUnreadable(TAG, "last-heard home jobs")
        return null
    }

    override fun save(heard: LastHeardJobs) {
        file.parentFile?.mkdirs()
        file.writeTextReplacing(AskJson.encodeToString(LastHeardJobs.serializer(), heard))
    }

    private companion object {
        const val TAG = "home"
    }
}
