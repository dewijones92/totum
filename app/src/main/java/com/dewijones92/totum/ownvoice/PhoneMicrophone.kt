package com.dewijones92.totum.ownvoice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.OwnTake
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class PhoneMicrophone(private val context: Context) : Microphone {
    override val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    override suspend fun listen(enough: () -> Boolean): Heard = withContext(Dispatchers.IO) {
        val record = opened() ?: return@withContext Heard.NotThere
        try {
            record.startRecording()
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) read(record, enough) else Heard.NotThere
        } catch (refused: IllegalStateException) {
            Diag.warn(OwnVoice.TAG, "the microphone did not start", refused)
            Heard.NotThere
        } finally {
            record.release()
        }
    }

    private fun CoroutineScope.read(record: AudioRecord, enough: () -> Boolean): Heard {
        val samples = ShortArray(OwnTake.MOST_SAMPLES)
        var filled = 0
        while (filled < samples.size && !enough()) {
            ensureActive()
            val read = record.read(samples, filled, minOf(A_BIT, samples.size - filled))
            if (read <= 0) {
                Diag.warn(OwnVoice.TAG, "the microphone stopped: $read")
                return Heard.TakenAway
            }
            filled += read
            if (record.activeRecordingConfiguration?.isClientSilenced == true) return Heard.TakenAway
        }
        return Heard.Sound(samples.copyOf(filled))
    }

    private fun opened(): AudioRecord? = try {
        val smallest = AudioRecord.getMinBufferSize(OwnTake.RATE, ONE, SIXTEEN_BITS)
        val buffer = maxOf(smallest, BUFFER_BYTES)
        val record = AudioRecord(MediaRecorder.AudioSource.MIC, OwnTake.RATE, ONE, SIXTEEN_BITS, buffer)
        if (record.state == AudioRecord.STATE_INITIALIZED) {
            record
        } else {
            record.release()
            Diag.warn(OwnVoice.TAG, "the microphone could not be opened")
            null
        }
    } catch (refused: SecurityException) {
        Diag.warn(OwnVoice.TAG, "Android refused the microphone", refused)
        null
    } catch (refused: IllegalArgumentException) {
        Diag.warn(OwnVoice.TAG, "the microphone cannot record this way", refused)
        null
    }

    private companion object {
        const val ONE = AudioFormat.CHANNEL_IN_MONO
        const val SIXTEEN_BITS = AudioFormat.ENCODING_PCM_16BIT
        const val A_BIT = OwnTake.RATE / 20
        const val BUFFER_BYTES = OwnTake.RATE
    }
}
