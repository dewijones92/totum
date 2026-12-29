package com.dewijones92.totum.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.UpdateSize
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.update.AppUpdateInstaller
import com.dewijones92.totum.update.UpdateInstall
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun OutOfDateBanner(check: AppUpdateCheck, installer: AppUpdateInstaller?, modifier: Modifier = Modifier) {
    val status by check.status.collectAsStateWithLifecycle()
    val install by (installer?.state ?: NO_INSTALL).collectAsStateWithLifecycle()
    val size by (installer?.size ?: NO_SIZE).collectAsStateWithLifecycle()
    val context = LocalContext.current
    (status as? UpdateStatus.OutOfDate)?.let { outOfDate ->
        val release = outOfDate.latest
        LaunchedEffect(installer, release) { installer?.askSizeOf(release) }
        val viaObtainium = obtainiumLaunch(context) != null
        OutOfDateBanner(
            outOfDate,
            install,
            BannerActions(
                download = installer?.takeIf { release.apk != null }?.let { { it.start() } },
                install = { installer?.install(context) },
                cancel = { installer?.cancel() },
                other = { openUpdater(context, release.page) },
                otherLabel = if (viaObtainium) R.string.out_of_date_obtainium else R.string.out_of_date_release_page,
            ),
            modifier,
            size,
        )
    }
}

class BannerActions(
    val download: (() -> Unit)?,
    val install: () -> Unit,
    val cancel: () -> Unit,
    val other: () -> Unit,
    @StringRes val otherLabel: Int,
)

@Composable
fun OutOfDateBanner(
    status: UpdateStatus.OutOfDate,
    install: UpdateInstall,
    actions: BannerActions,
    modifier: Modifier = Modifier,
    size: UpdateSize? = null,
) {
    val says = updateBannerSays(status, install, canFetch = actions.download != null, size = size)
    val opened by LocalFolds.current.open.collectAsStateWithLifecycle()
    val open = Fold.UPDATE in opened
    Surface(
        color = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
        modifier = modifier.fillMaxWidth().testTag(OUT_OF_DATE_BANNER_TAG),
    ) {
        Row(
            verticalAlignment = if (open) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = if (open) 12.dp else 2.dp),
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null)
            FoldAway(
                Fold.UPDATE,
                Modifier.weight(1f),
                beside = { UpdateButton(says.buttons.first(), actions, main = true, brief = true) },
                line = { place ->
                    Text(
                        if (open) stringResource(R.string.out_of_date_title) else textOf(says.brief),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = place,
                    )
                },
            ) {
                says.lines.forEach { Text(textOf(it), style = MaterialTheme.typography.bodyMedium) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    says.buttons.forEachIndexed { index, button -> UpdateButton(button, actions, main = index == 0) }
                }
            }
        }
    }
}

@Composable
@Suppress("SpreadOperator")
private fun textOf(line: BannerLine): String = stringResource(line.id, *line.args.toTypedArray())

@Composable
private fun labelOf(button: BannerButton, actions: BannerActions): String = when (button) {
    BannerButton.Update -> stringResource(R.string.out_of_date_update)
    BannerButton.Download -> stringResource(R.string.out_of_date_download)
    BannerButton.Retry -> stringResource(R.string.out_of_date_retry)
    BannerButton.Cancel -> stringResource(R.string.cancel)
    BannerButton.Elsewhere -> stringResource(actions.otherLabel)
    is BannerButton.Get -> stringResource(R.string.out_of_date_get, button.version.toString())
    is BannerButton.Install -> stringResource(R.string.out_of_date_install, button.version.toString())
}

private fun tapOf(button: BannerButton, actions: BannerActions): () -> Unit = when (button) {
    BannerButton.Download, BannerButton.Retry, is BannerButton.Get -> actions.download ?: actions.other
    BannerButton.Update, BannerButton.Elsewhere -> actions.other
    BannerButton.Cancel -> actions.cancel
    is BannerButton.Install -> actions.install
}

@Composable
private fun UpdateButton(button: BannerButton, actions: BannerActions, main: Boolean, brief: Boolean = false) {
    val short = brief && button == BannerButton.Download
    val label = if (short) stringResource(R.string.out_of_date_download_brief) else labelOf(button, actions)
    val onClick = tapOf(button, actions)
    if (main && button != BannerButton.Cancel) {
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.onError,
                contentColor = MaterialTheme.colorScheme.error,
            ),
        ) { Text(label, fontWeight = FontWeight.Bold) }
    } else {
        TextButton(
            onClick = onClick,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onError),
        ) { Text(label) }
    }
}

const val OUT_OF_DATE_BANNER_TAG = "out-of-date-banner"

private val UPDATER_PACKAGES = listOf("dev.imranr.obtainium", "dev.imranr.obtainium.fdroid")

private val NO_SIZE = MutableStateFlow<UpdateSize?>(null)

private val NO_INSTALL = MutableStateFlow<UpdateInstall>(UpdateInstall.Idle)

private fun obtainiumLaunch(context: Context): Intent? =
    UPDATER_PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }

private fun openUpdater(context: Context, releasePage: HttpUrl) {
    val obtainium = obtainiumLaunch(context)
    val intent = obtainium ?: Intent(Intent.ACTION_VIEW, releasePage.value.toUri())
    Diag.log("update", "update tapped -> ${if (obtainium != null) "opening Obtainium" else "opening $releasePage"}")
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Diag.warn("update", "nothing could open the update", e)
    }
}

@Preview
@Composable
private fun OutOfDateBannerPreview() {
    TotumTheme {
        OutOfDateBanner(
            UpdateStatus.OutOfDate(
                AppVersion.parse("0.1.602")!!,
                Release(AppVersion.parse("0.1.603")!!, "v0.1.603", HttpUrl.of("https://github.com"), null),
            ),
            UpdateInstall.Idle,
            BannerActions({}, {}, {}, {}, R.string.out_of_date_obtainium),
        )
    }
}
