package com.dewijones92.totum.domain.sending

import com.dewijones92.totum.common.ReportRedactor
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * What a device or the system answered, in its own words. An answer can hold an address with a key in it, so the
 * words are cleaned as they are taken in, also from a message. What was never kept cannot reach the log, a report, the
 * screen or a copy of the details.
 */
@Serializable(with = SaidAsText::class)
@JvmInline
public value class Said private constructor(public val words: String) {

    override fun toString(): String = words

    public companion object {
        private val redactor = ReportRedactor()

        public fun by(device: String): Said = Said(redactor.redact(device))
    }
}

internal object SaidAsText : KSerializer<Said> {
    override val descriptor = PrimitiveSerialDescriptor("Said", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Said): Unit = encoder.encodeString(value.words)

    override fun deserialize(decoder: Decoder): Said = Said.by(decoder.decodeString())
}
