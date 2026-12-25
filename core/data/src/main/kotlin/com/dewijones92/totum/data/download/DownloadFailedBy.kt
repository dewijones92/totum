package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.cause
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ProtocolException
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException

public fun downloadFailedBy(
    error: IOException,
    said: String = error.message ?: NO_WORDS,
): DownloadState.Failed {
    val chain = generateSequence<Throwable>(error) { it.cause }.take(CAUSES_LOOKED_AT).toList()
    val known = when {
        chain.any { it.saysTheDiskIsFull() } -> DownloadFailureCause.OUT_OF_SPACE
        chain.any { it.isNotTheNetwork() } -> null
        else -> DownloadFailureCause.NETWORK
    }
    return DownloadState.Failed(said, known)
}

private fun Throwable.saysTheDiskIsFull(): Boolean =
    DownloadState.Failed(message.orEmpty()).cause == DownloadFailureCause.OUT_OF_SPACE

private fun Throwable.isNotTheNetwork(): Boolean = when (this) {
    is FileNotFoundException,
    is FileSystemException,
    is UnknownServiceException,
    is SSLPeerUnverifiedException,
    is CertificateException,
    -> true
    is ProtocolException -> message.orEmpty().startsWith("Too many follow-up requests")
    else -> false
}

private const val NO_WORDS = "network error"
private const val CAUSES_LOOKED_AT = 8
