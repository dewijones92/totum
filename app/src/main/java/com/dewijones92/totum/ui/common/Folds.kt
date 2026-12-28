package com.dewijones92.totum.ui.common

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The extras that fold away to one line (ADR 312). [key] is what the device remembers it by. */
enum class Fold(internal val key: String) {
    SENDING("open"),
    UPDATE("update"),
    QUEUE_DOWNLOADS("queue-downloads"),
    MODES("modes"),
    CAST_VOLUME("cast-volume"),
    TORRENT_FILTERS("torrent-filters"),
}

/** Which folds are open. Each starts closed, and whoever opens one finds it open the next time. */
class Folds(private val prefs: SharedPreferences? = null) {

    private val state = MutableStateFlow(Fold.entries.filter { prefs?.getBoolean(it.key, false) == true }.toSet())
    val open: StateFlow<Set<Fold>> = state.asStateFlow()

    fun set(fold: Fold, open: Boolean) {
        state.update { if (open) it + fold else it - fold }
        prefs?.edit { putBoolean(fold.key, open) }
        Diag.log("ui", "dewidebug the fold ${fold.name} was ${if (open) "opened" else "closed"}")
    }

    companion object {
        /** The file is named after the sending card, which was the first to fold, so what was open stays open. */
        fun keptOnThisPhone(context: Context): Folds =
            Folds(context.getSharedPreferences("totum_sending_card", Context.MODE_PRIVATE))
    }
}

val LocalFolds = staticCompositionLocalOf { Folds() }

/** One [line] that a tap opens to [more]. What must stay in reach while it is closed stands [beside] the line. */
@Composable
internal fun FoldAway(
    fold: Fold,
    modifier: Modifier = Modifier,
    beside: @Composable () -> Unit = {},
    line: @Composable (Modifier) -> Unit,
    more: @Composable ColumnScope.() -> Unit,
) {
    val folds = LocalFolds.current
    val opened by folds.open.collectAsStateWithLifecycle()
    val open = fold in opened
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Opener(
                open = open,
                onToggle = { folds.set(fold, !open) },
                show = R.string.fold_show,
                hide = R.string.fold_hide,
                modifier = Modifier.weight(1f).testTag(foldTag(fold)),
                minHeight = FOLDED_LINE,
                content = line,
            )
            if (!open) beside()
        }
        if (open) more()
    }
}

@Composable
internal fun Opener(
    open: Boolean,
    onToggle: () -> Unit,
    @StringRes show: Int,
    @StringRes hide: Int,
    modifier: Modifier = Modifier,
    minHeight: Dp = TOUCH,
    content: @Composable (Modifier) -> Unit,
) {
    val label = stringResource(if (open) hide else show)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .heightIn(min = minHeight)
            .clickable(onClickLabel = label, onClick = onToggle)
            .semantics {
                val toggle = {
                    onToggle()
                    true
                }
                if (open) collapse(action = toggle) else expand(action = toggle)
            },
    ) {
        content(Modifier.weight(1f))
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = label)
    }
}

fun foldTag(fold: Fold): String = "fold-${fold.key}"

private val TOUCH = 48.dp

/** The touch target still reaches 48 dp: Compose widens one that is drawn smaller. */
private val FOLDED_LINE = 32.dp
