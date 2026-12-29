package com.dewijones92.totum.doors

import android.content.Intent
import android.os.Bundle
import com.dewijones92.totum.common.Diag

class Letter(val action: String?, val link: String?, private val held: Map<String, Any>) {

    fun text(name: String): String? = held[name]?.toString()

    fun number(name: String): Long? = when (val value = held[name]) {
        is Int -> value.toLong()
        is Long -> value
        is String -> value.trim().toLongOrNull()
        else -> null
    }

    fun has(name: String): Boolean = name in held

    fun flag(name: String): Boolean = held[name] == true || held[name].toString() == "true"

    fun numbers(name: String): List<Int> = (held[name] as? List<*>).orEmpty().filterIsInstance<Int>()

    companion object {
        fun from(intent: Intent): Letter {
            val link = intent.data?.takeIf { it.scheme == "totum" }
            val asked = link?.takeIf { it.isHierarchical }
                ?.let { uri -> uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() } }
                .orEmpty()
            return Letter(intent.action, link?.let { "${it.scheme}://${it.host}" }, asked + intent.extras.readable())
        }

        @Suppress("DEPRECATION")
        private fun Bundle?.readable(): Map<String, Any> = runCatching {
            this?.keySet().orEmpty().mapNotNull { name -> this?.get(name)?.let { name to it } }.toMap()
        }.getOrElse {
            Diag.warn(DoorKeeper.TAG, "dewidebug what came with a knock cannot be read, so it counts as nothing", it)
            emptyMap()
        }
    }
}
