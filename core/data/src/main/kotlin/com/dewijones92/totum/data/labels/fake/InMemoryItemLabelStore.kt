package com.dewijones92.totum.data.labels.fake

import com.dewijones92.totum.data.labels.ItemLabelStore
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

public class InMemoryItemLabelStore : ItemLabelStore {
    private data class Kept(
        val items: Map<Pair<MediaItemId, LabelSource>, Said> = emptyMap(),
        val sources: Map<Pair<String, LabelSource>, Said> = emptyMap(),
    )

    private val kept = MutableStateFlow(Kept())

    override fun observe(): Flow<KnownLabels> = kept.map { KnownLabels(it.items.labels(), it.sources.labels()) }

    override suspend fun say(by: LabelSource, said: Map<MediaItemId, Said>): Unit = kept.update { all ->
        all.copy(items = (all.items + said.mapKeys { it.key to by }).filterValues { !it.isEmpty })
    }

    override suspend fun sayOfSource(by: LabelSource, source: String, said: Said): Unit = kept.update { all ->
        all.copy(sources = (all.sources + ((source to by) to said)).filterValues { !it.isEmpty })
    }

    private fun <K> Map<Pair<K, LabelSource>, Said>.labels(): Map<K, ItemLabels> =
        entries.groupBy({ it.key.first }, { it.key.second to it.value }).mapValues { ItemLabels.of(it.value.toMap()) }
}
