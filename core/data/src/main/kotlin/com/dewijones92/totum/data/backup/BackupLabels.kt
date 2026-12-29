package com.dewijones92.totum.data.backup

import com.dewijones92.totum.data.labels.LabelsByHand
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices
import com.dewijones92.totum.domain.canonicalItemId

public fun LabelsByHand.toBackup(): List<BackupLabel> =
    items.map { (id, said) -> said.toBackup(id.value, ofMaker = false) } +
        makers.map { (maker, said) -> said.toBackup(maker, ofMaker = true) }

/** A word that a newer version wrote is left out, not guessed. */
public fun List<BackupLabel>.toLabels(): LabelsByHand {
    val (makers, items) = filter { it.id.isNotBlank() }.map { it to it.said() }.filterNot { it.second.isEmpty }
        .partition { it.first.ofMaker }
    return LabelsByHand(
        items.associate { (label, said) -> MediaItemId(canonicalItemId(label.id)) to said },
        makers.associate { (label, said) -> label.id to said },
    )
}

private fun Said.toBackup(id: String, ofMaker: Boolean) =
    BackupLabel(id, ofMaker, voices?.name, clip?.let { it is Clip.Of })

private fun BackupLabel.said() = Said(
    voices = Voices.entries.find { it.name == voices },
    clip = clip?.let { if (it) Clip.Of() else Clip.Not },
)
