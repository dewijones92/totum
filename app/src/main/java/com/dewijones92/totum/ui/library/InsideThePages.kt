package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dewijones92.totum.downloads.DownloadsSection
import com.dewijones92.totum.ui.account.AccountSubPage

internal class InsideThePages(downloads: MutableState<DownloadsSection?>, account: MutableState<AccountSubPage?>) {
    var downloads by downloads
    var account by account
}

@Composable
internal fun rememberInsideThePages(): InsideThePages {
    val downloads = rememberSaveable { mutableStateOf<DownloadsSection?>(null) }
    val account = rememberSaveable { mutableStateOf<AccountSubPage?>(null) }
    return remember(downloads, account) { InsideThePages(downloads, account) }
}
