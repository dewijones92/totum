package com.dewijones92.totum.database

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

internal class FakePlaybackProgressDao : PlaybackProgressDao {
    private val table = MutableStateFlow<Map<String, PlaybackProgressEntity>>(emptyMap())

    override suspend fun get(id: String): PlaybackProgressEntity? = table.value[id]

    override fun observeAll(): Flow<List<PlaybackProgressEntity>> = table.map { it.values.toList() }

    override suspend fun upsert(entity: PlaybackProgressEntity) {
        table.value = table.value + (entity.mediaItemId to entity)
    }

    override suspend fun delete(id: String) {
        table.value = table.value - id
    }
}
