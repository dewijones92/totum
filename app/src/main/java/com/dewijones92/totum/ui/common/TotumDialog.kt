package com.dewijones92.totum.ui.common

import android.view.WindowManager.LayoutParams
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.dewijones92.totum.common.Diag

private val LocalDialogIsThePage = staticCompositionLocalOf { false }
private const val DIM = 0.6f
private const val TABLET_DP = 600
private val WIDEST_ON_A_PHONE = 320.dp
private val WIDEST_ON_A_TABLET = 560.dp

/** For a translucent activity that is nothing but a [TotumDialog]: drawn in the activity's own window (ADR 135). */
internal fun ComponentActivity.setDialogContent(content: @Composable () -> Unit) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.setSoftInputMode(LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    window.addFlags(LayoutParams.FLAG_DIM_BEHIND)
    window.setDimAmount(DIM)
    val page = javaClass.simpleName
    setContent {
        LogsTheFocusOf(page)
        CompositionLocalProvider(LocalDialogIsThePage provides true, content)
    }
}

@Composable
private fun LogsTheFocusOf(page: String) {
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(page, focused) { Diag.log("dialog-page", "dewidebug $page has the focus: $focused") }
}

@Composable
internal fun TotumDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    text: @Composable () -> Unit,
) {
    if (LocalDialogIsThePage.current) {
        DialogPage(title, onDismiss, confirmButton, dismissButton, text)
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = text,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
        )
    }
}

@Composable
private fun DialogPage(
    title: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    text: @Composable () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize()
            .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
            .safeDrawingPadding(),
    ) {
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            contentColor = AlertDialogDefaults.textContentColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
            modifier = Modifier.widthIn(min = 280.dp, max = widestLikeADialogWindow())
                .pointerInput(Unit) { detectTapGestures {} }
                .semantics {
                    dialog()
                    paneTitle = title
                },
        ) {
            Column(Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = AlertDialogDefaults.titleContentColor,
                    modifier = Modifier.padding(bottom = 16.dp).semantics { heading() },
                )
                Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                }
                DialogButtons(Modifier.align(Alignment.End), confirmButton, dismissButton)
            }
        }
    }
}

@Composable
private fun widestLikeADialogWindow() =
    if (LocalConfiguration.current.smallestScreenWidthDp >= TABLET_DP) WIDEST_ON_A_TABLET else WIDEST_ON_A_PHONE

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DialogButtons(
    modifier: Modifier,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        dismissButton()
        confirmButton()
    }
}
