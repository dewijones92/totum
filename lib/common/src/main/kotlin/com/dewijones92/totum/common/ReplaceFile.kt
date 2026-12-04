package com.dewijones92.totum.common

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

public fun File.writeTextReplacing(text: String, durable: Boolean = false, ownerOnly: Boolean = false) {
    parentFile?.mkdirs()
    val next = File(parentFile, "$name.next")
    try {
        writeTemp(next, text, durable, ownerOnly)
        moveOver(next)
    } catch (failure: IOException) {
        next.delete()
        throw failure
    }
}

private fun writeTemp(next: File, text: String, durable: Boolean, ownerOnly: Boolean) {
    if (ownerOnly) {
        next.delete()
        createOwnerOnly(next)
    }
    FileOutputStream(next).use { out ->
        out.write(text.toByteArray(Charsets.UTF_8))
        if (durable) out.fd.sync()
    }
}

private fun createOwnerOnly(file: File) {
    try {
        Files.createFile(
            file.toPath(),
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        )
    } catch (ignored: UnsupportedOperationException) {
        Files.createFile(file.toPath())
    }
}

private fun File.moveOver(next: File) {
    try {
        Files.move(next.toPath(), toPath(), ATOMIC_MOVE)
    } catch (ignored: AtomicMoveNotSupportedException) {
        Files.move(next.toPath(), toPath(), REPLACE_EXISTING)
    }
}

public fun File.keepAsideUnreadable(tag: String, why: String): File? {
    if (!exists()) return null
    return try {
        val already = copiesKeptAside().firstOrNull { it.hasSameBytesAs(this) }
        if (already != null) {
            Diag.log(tag, "dewidebug $why: $name is already kept aside as ${already.name}")
            return already
        }
        val kept = copyToUnusedName()
        Diag.warn(tag, "dewidebug $why: kept the unreadable $name aside as ${kept.name} (${kept.length()} bytes)")
        kept
    } catch (failure: IOException) {
        Diag.warn(tag, "dewidebug $why: could not keep the unreadable $name aside", failure)
        null
    }
}

private fun File.hasSameBytesAs(other: File): Boolean =
    length() == other.length() && readBytes().contentEquals(other.readBytes())

private fun File.copiesKeptAside(): List<File> =
    parentFile?.listFiles { candidate -> candidate.name.startsWith("$name$ASIDE") }.orEmpty().toList()

private fun File.copyToUnusedName(): File {
    val stamp = ASIDE_STAMP.format(Instant.now())
    var attempt = 0
    while (true) {
        val suffix = if (attempt == 0) "" else "-$attempt"
        val target = File(parentFile, "$name$ASIDE$stamp$suffix")
        try {
            Files.copy(toPath(), target.toPath(), COPY_ATTRIBUTES)
            return target
        } catch (ignored: FileAlreadyExistsException) {
            attempt++
        }
    }
}

private const val ASIDE = ".unreadable-"

private val ASIDE_STAMP: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
