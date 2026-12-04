package com.dewijones92.totum.cli.serve.filing

import java.io.File

class LibraryLookup(private val jellyfin: Jellyfin, private val library: FolderLibrary) {

    sealed interface Found {
        data class OnDisk(val file: File, val sizeBytes: Long) : Found
        data class Unseen(val why: String, val name: String?, val sizeBytes: Long?) : Found
        data class NotChecked(val why: String) : Found
    }

    fun rootOf(file: File): File? = library.rootHolding(file)

    fun find(jellyfinId: String): Found {
        val answer = jellyfin.itemFile(jellyfinId)
            ?: return Found.NotChecked("Jellyfin did not answer, or its answer could not be read")
        val path = answer.path ?: return Found.Unseen("Jellyfin names no file for it", null, answer.sizeBytes)
        val name = path.substringAfterLast('/')
        val (shelf, relative) = jellyfin.shelfOf(path)
            ?: return Found.Unseen("$name is not under a library folder Jellyfin shares", name, answer.sizeBytes)
        val root = library.root(shelf).canonicalFile
        val file = File(root, relative).canonicalFile
        if (!file.path.startsWith(root.path + File.separator)) {
            return Found.Unseen("its path climbs out of the ${shelf.folder} library", name, answer.sizeBytes)
        }
        if (!file.isFile) {
            return Found.Unseen("$name is not on this Pi's disk under ${shelf.folder}", name, answer.sizeBytes)
        }
        return Found.OnDisk(file, file.length())
    }
}
