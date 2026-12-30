package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.browser.TabKind

private val COMPACT_BAR_WIDTH = 600.dp
private val BAR_BUTTON_PADDING = PaddingValues(horizontal = 8.dp, vertical = 4.dp)

@Composable
internal fun AddressBar(home: BrowserHome, onTabs: () -> Unit, onMenu: () -> Unit) {
    val page = home.shelf.current
    val isPrivate = home.shelf.tabs.current?.kind == TabKind.PRIVATE
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        if (maxWidth < COMPACT_BAR_WIDTH) {
            Column(Modifier.fillMaxWidth()) {
                KeyboardThatForgets(isPrivate) {
                    key(page?.tab) { AddressField(page, isPrivate, home::open) }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NavButtons(home, page)
                    ActionButtons(home, page, onTabs, onMenu)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                NavButtons(home, page)
                Box(Modifier.weight(1f)) {
                    KeyboardThatForgets(isPrivate) {
                        key(page?.tab) { AddressField(page, isPrivate, home::open) }
                    }
                }
                ActionButtons(home, page, onTabs, onMenu)
            }
        }
    }
}

@Composable
private fun NavButtons(home: BrowserHome, page: Page?) {
    BarButton("⬅️", R.string.bar_back, page?.mayGoBack == true, onClick = home::back)
    BarButton("➡️", R.string.bar_forward, page?.canGoForward == true, onClick = home::forward)
    if (page?.isLoading == true) {
        BarButton("✖️", R.string.bar_stop) { page.session.stop() }
    } else {
        BarButton("🔄", R.string.bar_reload, page?.lastAsked != null && page.trouble != Trouble.HOME, home::again)
    }
}

@Composable
private fun ActionButtons(home: BrowserHome, page: Page?, onTabs: () -> Unit, onMenu: () -> Unit) {
    if (page != null) {
        val blocked = home.guard.ublock.blockedOn(page.session)
        val says = stringResource(R.string.bar_blocked, blocked.ifEmpty { "0" })
        TextButton(
            onClick = { home.guard.ublock.press(page.session) },
            contentPadding = BAR_BUTTON_PADDING,
            modifier = Modifier.semantics { contentDescription = says },
        ) { Text("🛡️$blocked", maxLines = 1) }
    }
    val count = home.shelf.tabs.all.size
    val says = pluralStringResource(R.plurals.bar_tabs, count, count)
    TextButton(
        onClick = onTabs,
        contentPadding = BAR_BUTTON_PADDING,
        modifier = Modifier.semantics { contentDescription = says },
    ) { Text("🗂️$count", maxLines = 1) }
    BarButton("☰", R.string.bar_menu, onClick = onMenu)
}

@Composable
private fun BarButton(face: String, @StringRes says: Int, enabled: Boolean = true, onClick: () -> Unit) {
    val description = stringResource(says)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = BAR_BUTTON_PADDING,
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(face, maxLines = 1) }
}

@Composable
private fun AddressField(page: Page?, isPrivate: Boolean, onOpen: (String) -> Boolean) {
    val focus = LocalFocusManager.current
    val address = page?.address
    var isTyping by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf(TextFieldValue()) }
    val shown = when {
        address == null -> ""
        page.isSecure -> "${stringResource(R.string.bar_encrypted)} ${address.site}"
        address.isEncrypted -> address.site
        else -> "${stringResource(R.string.bar_not_encrypted)} ${address.site}"
    }
    val description = stringResource(R.string.bar_address)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isPrivate) Text(stringResource(R.string.bar_private))
            Box(Modifier.weight(1f).padding(vertical = 12.dp, horizontal = 4.dp), Alignment.CenterStart) {
                if (if (isTyping) typed.text.isEmpty() else address == null) {
                    Text(
                        description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = if (isTyping) typed else TextFieldValue(shown),
                    onValueChange = { if (isTyping) typed = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                        .onFocusChanged {
                            if (it.isFocused && !isTyping) {
                                val whole = address?.whole.orEmpty()
                                typed = TextFieldValue(whole, TextRange(0, whole.length))
                            }
                            isTyping = it.isFocused
                        }
                        .semantics { contentDescription = description },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { if (onOpen(typed.text)) focus.clearFocus() }),
                )
            }
            if (isTyping) BarButton("✖️", R.string.bar_clear) { typed = TextFieldValue() }
        }
    }
}
