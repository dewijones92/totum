package com.dewijones92.totum.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.dewijones92.totum.data.labels.ItemLabelStore
import com.dewijones92.totum.data.labels.LabelJudge
import com.dewijones92.totum.data.labels.voices.VoicesQuestion
import com.dewijones92.totum.domain.Clip
import com.dewijones92.totum.domain.ItemLabels
import com.dewijones92.totum.domain.KnownLabels
import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import com.dewijones92.totum.domain.Voices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/** What one source ([saidBy]) says of an item, or of a whole channel or show ([about]). */
@Entity(tableName = "item_labels", primaryKeys = ["about", "id", "saidBy"])
public data class ItemLabelEntity(
    val about: String,
    val id: String,
    val saidBy: String,
    val voices: String?,
    val clip: String?,
    val fullId: String?,
    val fullAtMs: Long?,
    /** The version of the rules that said it, so that the answers of a bad rule can be found later. */
    val rules: Int,
    val setAtEpochMs: Long,
)

@Dao
public interface ItemLabelDao {
    @Query("SELECT * FROM item_labels")
    public fun observeAll(): Flow<List<ItemLabelEntity>>

    @Upsert
    public suspend fun put(rows: List<ItemLabelEntity>)

    @Query("DELETE FROM item_labels WHERE about = :about AND id = :id AND saidBy = :by")
    public suspend fun forget(about: String, id: String, by: String)

    @Transaction
    public suspend fun say(rows: List<ItemLabelEntity>) {
        val (silent, says) = rows.partition { it.voices == null && it.clip == null }
        silent.forEach { forget(it.about, it.id, it.saidBy) }
        put(says)
    }
}

public class RoomItemLabelStore(
    private val dao: ItemLabelDao,
    private val now: () -> Long = System::currentTimeMillis,
) : ItemLabelStore {
    override fun observe(): Flow<KnownLabels> = dao.observeAll().map { rows ->
        val (items, sources) = rows.partition { it.about == ITEM }
        KnownLabels(items.labels(::MediaItemId), sources.labels { it })
    }.flowOn(Dispatchers.Default).conflate()

    override suspend fun say(by: LabelSource, said: Map<MediaItemId, Said>): Unit =
        dao.say(said.map { (id, says) -> row(ITEM, id.value, by, says) })

    override suspend fun sayOfSource(by: LabelSource, source: String, said: Said): Unit =
        dao.say(listOf(row(SOURCE, source, by, said)))

    private fun row(about: String, id: String, by: LabelSource, said: Said): ItemLabelEntity {
        val cut = said.clip as? Clip.Of
        return ItemLabelEntity(
            about = about,
            id = id,
            saidBy = by.name,
            voices = said.voices?.name,
            clip = said.clip?.let { if (cut != null) CLIP else NOT },
            fullId = cut?.fullId?.value,
            fullAtMs = cut?.atMs,
            rules = if (by == LabelSource.AI) VoicesQuestion.VERSION else LabelJudge.RULES,
            setAtEpochMs = now(),
        )
    }

    private companion object {
        const val ITEM = "item"
        const val SOURCE = "source"
    }
}

/** A word that a newer version wrote is silence here, not a crash. */
private fun <K> List<ItemLabelEntity>.labels(key: (String) -> K): Map<K, ItemLabels> =
    groupBy { it.id }.entries.associate { (id, rows) ->
        key(id) to ItemLabels.of(
            rows.mapNotNull { row ->
                LabelSource.entries.find { it.name == row.saidBy }?.let { by -> by to row.said() }
            }.toMap(),
        )
    }

private fun ItemLabelEntity.said() = Said(
    voices = Voices.entries.find { it.name == voices },
    clip = when (clip) {
        CLIP -> Clip.Of(fullId?.ifBlank { null }?.let(::MediaItemId), fullAtMs)
        NOT -> Clip.Not
        else -> null
    },
)

private const val CLIP = "clip"
private const val NOT = "not"
