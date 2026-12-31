package com.dewijones92.totum.browser.app

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.browser.TabKind
import com.dewijones92.totum.browser.Tabs
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

private const val WHOLE = 100f

@Composable
internal fun BrowserScreen(home: BrowserHome) {
    var showsTabs by remember { mutableStateOf(false) }
    var showsMenu by remember { mutableStateOf(false) }
    val page = home.shelf.current
    val isFull = page?.isFullScreen == true
    Surface(Modifier.fillMaxSize()) {
        Column(if (isFull) Modifier.fillMaxSize() else Modifier.fillMaxSize().safeDrawingPadding()) {
            if (showsTabs) {
                BackHandler { showsTabs = false }
                TabsScreen(home.shelf) { showsTabs = false }
            } else {
                if (!isFull) {
                    AddressBar(home, onTabs = { showsTabs = true }, onMenu = { showsMenu = true })
                    if (page?.isLoading == true) {
                        LinearProgressIndicator(progress = { page.progress / WHOLE }, Modifier.fillMaxWidth())
                    }
                    Notices(home, page)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { WhatIsThere(home, page) }
            }
        }
    }
    if (showsMenu) MenuDialog(home) { showsMenu = false }
    ClearDialog(home)
    home.guard.ublock.popup?.let { BlockerDialog(it, home.guard.ublock::closePopup) }
    page?.questions?.firstOrNull()?.let { question ->
        KeyboardThatForgets(home.shelf.tabs.current?.kind == TabKind.PRIVATE) {
            QuestionDialog(question) { page.answered(question) }
        }
    }
}

@Composable
private fun WhatIsThere(home: BrowserHome, page: Page?) {
    val trouble = page?.trouble
    when {
        page == null || page.isEmpty -> StartPage(home.shelf.tabs.current?.kind == TabKind.PRIVATE)
        trouble != null -> TroubleScreen(trouble, home::again)
        else -> key(page.tab) { PageView(page.session, Modifier.fillMaxSize()) }
    }
}

@Composable
private fun PageView(session: GeckoSession, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            GeckoView(context).apply {
                setAutofillEnabled(false)
                isSaveEnabled = false
                setSession(session)
            }
        },
        modifier = modifier,
        onRelease = { it.releaseSession() },
    )
}

@Composable
private fun StartPage(isPrivate: Boolean) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(R.string.start_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Text(stringResource(R.string.start_how), textAlign = TextAlign.Center)
        if (isPrivate) Text(stringResource(R.string.start_private), textAlign = TextAlign.Center)
    }
}

@Composable
private fun TroubleScreen(trouble: Trouble, onAgain: () -> Unit) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(trouble.says),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        if (trouble != Trouble.HOME) Button(onClick = onAgain) { Text(stringResource(R.string.trouble_again)) }
    }
}

@Composable
private fun Notices(home: BrowserHome, page: Page?) {
    val guard = home.guard
    if (home.engineIsOld) {
        val days = home.engineAge?.toInt() ?: 0
        Notice(pluralStringResource(R.plurals.old_engine, days, days)) {}
    }
    when {
        guard.goesOnWithout && guard.state != AdBlockerState.READY ->
            Notice(stringResource(R.string.blocker_is_off)) { Act(R.string.blocker_again, guard::start) }
        guard.wallFailed -> Notice(stringResource(R.string.wall_failed)) { Act(R.string.blocker_again, guard::start) }
        guard.state == AdBlockerState.FAILED -> Notice(stringResource(R.string.blocker_failed)) {
            Act(R.string.blocker_again, guard::start)
            Act(R.string.blocker_without, guard::goOnWithout)
        }
        guard.state == AdBlockerState.STARTING && page?.lastAsked != null ->
            Notice(stringResource(R.string.blocker_starting)) {}
    }
    page?.note?.let { note ->
        val hides = stringResource(R.string.note_shut)
        Notice(stringResource(note, Tabs.MOST)) {
            TextButton(
                onClick = { page.note = null },
                modifier = Modifier.semantics { contentDescription = hides },
            ) { Text("✖️") }
        }
    }
}

@Composable
private fun Notice(text: String, actions: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        FlowRow(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text)
            actions()
        }
    }
}

@Composable
private fun Act(@StringRes says: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(says)) }
}

@Composable
private fun BlockerDialog(session: GeckoSession, onLeave: () -> Unit) {
    Dialog(onDismissRequest = onLeave, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row { Act(R.string.menu_shut, onLeave) }
                PageView(session, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
