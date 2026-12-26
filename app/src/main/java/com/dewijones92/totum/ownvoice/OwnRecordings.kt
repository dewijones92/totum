package com.dewijones92.totum.ownvoice

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Driver
import com.dewijones92.totum.kids.OwnSounds
import com.dewijones92.totum.kids.Words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class OwnRecordings(private val folder: File) : OwnSounds {
    private val trialFile = File(folder, "trial.part")
    private var trialOf: Clip? = null
    private val there = MutableStateFlow(look())
    override val kept: StateFlow<Set<Clip>> = there.asStateFlow()
    private val ofWordsBefore = MutableStateFlow(lookForWordsBefore())
    val earlier: StateFlow<Map<Clip, String>> = ofWordsBefore.asStateFlow()

    override fun soundOf(clip: Clip): File? = File(folder, nameOf(clip)).takeIf { clip in there.value }

    fun trial(clip: Clip): File? = trialFile.takeIf { trialOf == clip }

    suspend fun tryOut(clip: Clip, sound: ByteArray): Boolean {
        val written = withContext(Dispatchers.IO) {
            runCatching {
                folder.mkdirs()
                FileOutputStream(trialFile).use {
                    it.write(sound)
                    it.fd.sync()
                }
            }
        }
        written.onFailure { Diag.warn(OwnVoice.TAG, "could not write a recording: ${it.javaClass.simpleName}") }
        if (written.isSuccess) trialOf = clip
        return written.isSuccess
    }

    fun keepTrial(): Boolean {
        val clip = trialOf ?: return false
        val moved = trialFile.renameTo(File(folder, nameOf(clip)))
        dropTrial()
        there.value = look()
        Diag.log(OwnVoice.TAG, if (moved) "kept a recording; ${there.value.size} now" else "a recording was not kept")
        return moved
    }

    fun dropTrial() {
        trialOf = null
        trialFile.delete()
    }

    fun delete(clip: Clip) {
        File(folder, nameOf(clip)).delete()
        there.value = look()
        Diag.log(OwnVoice.TAG, "deleted a recording; ${there.value.size} left")
    }

    fun deleteAll() {
        dropTrial()
        folder.listFiles().orEmpty().forEach(File::delete)
        there.value = look()
        ofWordsBefore.value = lookForWordsBefore()
        Diag.log(OwnVoice.TAG, "deleted all recordings; ${there.value.size} left")
    }

    private fun look(): Set<Clip> {
        val names = folder.list().orEmpty().toSet()
        return (Words.clips + Driver.HELLO)
            .filterTo(mutableSetOf()) { nameOf(it) in names }
    }

    private fun lookForWordsBefore() = Words.before.filterKeys { File(folder, "${plain(it)}.wav").isFile }

    companion object {
        internal fun nameOf(clip: Clip): String = plain(clip) + (if (clip in Words.before) "-2" else "") + ".wav"
        private fun plain(clip: Clip) = clip.key.replace('/', '-')
    }
}
