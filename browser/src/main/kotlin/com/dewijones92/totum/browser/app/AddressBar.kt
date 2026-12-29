package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.browser.TabKind

@Composable
internal fun AddressBar(home: BrowserHome, onTabs: () -> Unit, onMenu: () -> Unit) {
    val page = home.shelf.current
    val isPrivate = home.shelf.tabs.current?.kind == TabKind.PRIVATE
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton("⬅️", R.string.bar_back, page?.mayGoBack == true, onClick = home::back)
        BarButton("➡️", R.string.bar_forward, page?.canGoForward == true, onClick = home::forward)
        if (page?.isLoading == true) {
            BarButton("✖️", R.string.bar_stop) { page.session.stop() }
        } else {
            BarButton("🔄", R.string.bar_reload, page?.lastAsked != null && page.trouble != Trouble.HOME, home::again)
        }
        Box(Modifier.weight(1f)) {
            KeyboardThatForgets(isPrivate) {
                key(page?.tab) { AddressField(page, isPrivate, home::open) }
            }
        }
        if (page != null) {
            val blocked = home.guard.ublock.blockedOn(page.session)
            val says = stringResource(R.string.bar_blocked, blocked.ifEmpty { "0" })
            TextButton(
                onClick = { home.guard.ublock.press(page.session) },
                modifier = Modifier.semantics { contentDescription = says },
            ) { Text("🛡️$blocked") }
        }
        val count = home.shelf.tabs.all.size
        val says = pluralStringResource(R.plurals.bar_tabs, count, count)
        TextButton(
            onClick = onTabs,
            modifier = Modifier.semantics { contentDescription = says },
        ) { Text("🗂️$count") }
        BarButton("☰", R.string.bar_menu, onClick = onMenu)
    }
}

@Composable
private fun BarButton(face: String, @StringRes says: Int, enabled: Boolean = true, onClick: () -> Unit) {
    val description = stringResource(says)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(face) }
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
        modifier = Modifier.padding(4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isPrivate) Text(stringResource(R.string.bar_private))
            Box(Modifier.weight(1f).padding(vertical = 12.dp, horizontal = 4.dp), Alignment.CenterStart) {
                if (if (isTyping) typed.text.isEmpty() else address == null) {
                    Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BasicTextField(
                    value = if (isTyping) typed else TextFieldValue(shown),
                    onValueChange = { if (isTyping) typed = it },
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
