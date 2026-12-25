package com.dewijones92.totum.data.digest

import com.dewijones92.totum.data.transcript.Cue

public enum class DigestFit { AGREES, ANOTHER_VERSION, NOT_COMPARED }

public data class DigestCheck(val keptBlocks: Int, val blocksHere: Int) {
    public val fit: DigestFit = when {
        keptBlocks <= 0 || blocksHere <= 0 -> DigestFit.NOT_COMPARED
        PreSummaryRules.blocksAgree(keptBlocks, blocksHere) -> DigestFit.AGREES
        else -> DigestFit.ANOTHER_VERSION
    }

    public val said: String get() = "$fit: made from $keptBlocks block(s), this transcript has $blocksHere"
}

public fun StoredDigest.checkAgainst(cues: List<Cue>): DigestCheck =
    DigestCheck(blocks, TranscriptText.blocks(cues).size)
