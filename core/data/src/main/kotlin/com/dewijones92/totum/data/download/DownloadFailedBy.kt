package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.cause
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException
import java.nio.file.FileSystemException as NioFileSystemException

public fun downloadFailedBy(
    error: IOException,
    said: String = error.message ?: NO_WORDS,
): DownloadState.Failed {
    val chain = chainOf(error)
    val refusal = chain.firstOrNull { it.wordsMean(DownloadFailureCause.PERMANENT) }
    if (refusal != null) return refusedForGood(said, refusal.message.orEmpty())
    val known = when {
        chain.any { it.wordsMean(DownloadFailureCause.OUT_OF_SPACE) } -> DownloadFailureCause.OUT_OF_SPACE
        chain.any { it.isNotTheNetwork() } -> null
        else -> DownloadFailureCause.NETWORK
    }
    return DownloadState.Failed(said, known)
}

private fun chainOf(error: IOException): List<Throwable> {
    val all = generateSequence<Throwable>(error) { it.cause }.take(CAUSES_LOOKED_AT).toList()
    val socket = all.indexOfFirst { it is SocketException }
    return if (socket < 0) all else all.take(socket + 1)
}

private fun refusedForGood(said: String, refusal: String): DownloadState.Failed {
    val words = if (refusal in said) said else "$said: $refusal"
    return DownloadState.Failed(words, DownloadFailureCause.PERMANENT)
}

private fun Throwable.wordsMean(cause: DownloadFailureCause): Boolean =
    DownloadState.Failed(message.orEmpty()).cause == cause

private fun Throwable.isNotTheNetwork(): Boolean = when (this) {
    is SocketException -> false
    is FileNotFoundException,
    is FileSystemException,
    is NioFileSystemException,
    is UnknownServiceException,
    is SSLPeerUnverifiedException,
    is CertificateException,
    -> true
    is ProtocolException -> message.orEmpty().startsWith("Too many follow-up requests")
    else -> message.orEmpty().lowercase().let { said -> THE_DISK_SAID.any { it in said } }
}

private val THE_DISK_SAID = listOf(
    "write failed:",
    "open failed:",
    "input/output error",
    "read-only file system",
    "disk quota exceeded",
)

private const val NO_WORDS = "network error"
private const val CAUSES_LOOKED_AT = 8
