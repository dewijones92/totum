package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

public class PiRouteMisses {
    private val seen = MutableStateFlow<List<String>>(emptyList())
    public val routes: StateFlow<List<String>> = seen.asStateFlow()

    public fun record(route: String) {
        val added = seen.updateAndReport(route)
        if (added) {
            Diag.log(
                "home",
                "dewidebug the Pi answered \"no such route\" for $route: it is older than this phone needs " +
                    "[routesNotKnown=${seen.value.size}]",
            )
        }
    }

    public fun clear(why: String) {
        if (seen.value.isEmpty()) return
        Diag.log("home", "dewidebug forgetting ${seen.value.size} route(s) the Pi did not know: $why")
        seen.value = emptyList()
    }

    private fun MutableStateFlow<List<String>>.updateAndReport(route: String): Boolean {
        var added = false
        update { held ->
            added = route !in held
            if (added) (held + route).takeLast(MAX_HELD) else held
        }
        return added
    }

    public companion object {
        private const val MAX_HELD = 20
        public val process: PiRouteMisses = PiRouteMisses()
    }
}
