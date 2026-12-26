package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.common.DeviceWord
import java.io.File

data class BackupCopy(val name: String, val modifiedAtMs: Long)

enum class Kept { SAFE, NO_ROOM }

interface BackupFolder {
    val where: String

    val logged: String get() = where

    suspend fun list(): List<BackupCopy>

    suspend fun listWhole(): List<BackupCopy> = list()

    suspend fun write(name: String, text: String)

    suspend fun read(name: String): String?

    suspend fun delete(name: String)

    suspend fun keep(name: String, under: String): Kept
}

class LocalBackupFolder(private val dir: File) : BackupFolder {
    override val where: String get() = "${DeviceWord.thisDevice} (${dir.name})"

    override suspend fun list(): List<BackupCopy> =
        dir.listFiles().orEmpty().filter { it.isFile }.map { BackupCopy(it.name, it.lastModified()) }

    override suspend fun write(name: String, text: String) {
        dir.mkdirs()
        val temp = File(dir, "$name.tmp")
        temp.writeText(text)
        check(temp.renameTo(File(dir, name))) { "could not move $name into place" }
    }

    override suspend fun read(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()

    override suspend fun delete(name: String) {
        File(dir, name).delete()
    }

    override suspend fun keep(name: String, under: String): Kept {
        val held = File(dir, name)
        val kept = File(dir, under)
        check(!kept.exists()) { "$under is already there" }
        check(!held.exists() || held.renameTo(kept)) { "could not keep $name as $under" }
        return Kept.SAFE
    }
}
