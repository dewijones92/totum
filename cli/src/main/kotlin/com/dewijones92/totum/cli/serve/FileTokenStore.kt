package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

internal class FileTokenStore(private val file: File) : TokenStore {

    @Serializable
    private data class Stored(val access: String, val refresh: String, val expiresAt: Long)

    override suspend fun load(): OAuthTokens? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null
        val stored = try {
            Json.decodeFromString(Stored.serializer(), file.readText())
        } catch (failure: IOException) {
            unreadable(failure)
        } catch (failure: IllegalArgumentException) {
            unreadable(failure)
        }
        stored?.let { OAuthTokens(AccessToken(it.access), RefreshToken(it.refresh), it.expiresAt) }
    }

    private fun unreadable(failure: Exception): Stored? {
        Diag.warn(
            "home",
            "dewidebug the saved YouTube sign-in at $file could not be read (${failure.javaClass.simpleName}), " +
                "so the Pi has no sign-in until it is signed in again",
        )
        return null
    }

    override suspend fun save(tokens: OAuthTokens): Unit = withContext(Dispatchers.IO) {
        val stored = Stored(tokens.accessToken.value, tokens.refreshToken.value, tokens.expiresAtEpochSeconds)
        file.writeTextReplacing(Json.encodeToString(Stored.serializer(), stored), durable = true, ownerOnly = true)
    }

    override suspend fun clear(): Unit = withContext(Dispatchers.IO) {
        file.delete()
        Unit
    }
}
