-keepclasseswithmembernames class io.github.anilbeesetti.nextlib.media3ext.ffdecoder.** {
    native <methods>;
}
-keep,includedescriptorclasses class io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegAudioDecoder {
    private java.nio.ByteBuffer growOutputBuffer(androidx.media3.decoder.SimpleDecoderOutputBuffer, int);
}
