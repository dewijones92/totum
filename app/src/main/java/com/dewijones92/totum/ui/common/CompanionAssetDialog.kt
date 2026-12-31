package com.dewijones92.totum.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.update.CompanionAssetDecision
import com.dewijones92.totum.update.CompanionAssetOffer
import com.dewijones92.totum.update.CompanionAssetPrompts
import com.dewijones92.totum.update.UpdateInstall
import com.dewijones92.totum.update.WhatsNewCard
import com.dewijones92.totum.update.describe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

const val COMPANION_ASSET_PROMPT_TAG = "companion-asset-prompt"
const val COMPANION_ASSET_GET_TAG = "companion-asset-get"
const val COMPANION_ASSET_LATER_TAG = "companion-asset-later"

private val NO_WHATS_NEW = MutableStateFlow<WhatsNewCard?>(null)
private val NO_INSTALL = MutableStateFlow<UpdateInstall>(UpdateInstall.Idle)

@Composable
fun CompanionAssetPromptHost(container: AppContainer) {
    val whatsNewCard by (container.whatsNew?.card ?: NO_WHATS_NEW).collectAsStateWithLifecycle()
    val mainInstall by (container.appInstaller?.state ?: NO_INSTALL).collectAsStateWithLifecycle()
    val mainUpdateShowing = whatsNewCard != null || mainInstall.isActiveMainUpdate()
    CompanionAssetPromptHost(
        prompts = container.companionAssetPrompts,
        kidLock = container.kidLock,
        mainUpdateShowing = mainUpdateShowing,
    )
}

@Composable
fun CompanionAssetPromptHost(
    prompts: CompanionAssetPrompts,
    kidLock: KidLock,
    mainUpdateShowing: Boolean = false,
) {
    if (prompts.assets.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(prompts) {
        val checking = if (prompts.checkOnLaunch) {
            scope.launch { prompts.checkAll("app opened") }
        } else {
            null
        }
        onStopOrDispose { checking?.cancel() }
    }
    val locked by kidLock.locked.collectAsStateWithLifecycle()
    val revision by prompts.revision.collectAsStateWithLifecycle()
    val statuses = prompts.assets.map { it.status.collectAsStateWithLifecycle().value }
    val installs = prompts.assets.map { it.install.collectAsStateWithLifecycle().value }
    val decision = remember(prompts, locked, mainUpdateShowing, revision, statuses, installs) {
        prompts.judge(kidLocked = locked, mainUpdateShowing = mainUpdateShowing)
    }
    LaunchedEffect(decision) {
        Diag.log("update", "dewidebug companion asset prompt: ${decision.describe()}")
    }
    (decision as? CompanionAssetDecision.Prompt)?.let { prompt ->
        CompanionAssetDialog(
            offer = prompt.offer,
            onGet = { prompts.accept(context, prompt.offer) },
            onLater = { prompts.dismissLater(prompt.offer) },
        )
    }
}

@Composable
fun CompanionAssetDialog(
    offer: CompanionAssetOffer,
    onGet: () -> Unit,
    onLater: () -> Unit,
) {
    val title = if (offer.isUpdate) {
        stringResource(R.string.companion_prompt_update_title, offer.emoji, offer.title)
    } else {
        stringResource(R.string.companion_prompt_missing_title, offer.emoji, offer.title)
    }
    val body = companionPromptBody(offer)
    val action = when {
        offer.readyToInstall -> stringResource(R.string.companion_prompt_install)
        offer.isUpdate -> stringResource(R.string.companion_prompt_update)
        else -> stringResource(R.string.companion_prompt_download)
    }
    AlertDialog(
        onDismissRequest = onLater,
        modifier = Modifier.testTag(COMPANION_ASSET_PROMPT_TAG),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(body)
            }
        },
        confirmButton = {
            Button(onClick = onGet, modifier = Modifier.testTag(COMPANION_ASSET_GET_TAG)) {
                Text(action)
            }
        },
        dismissButton = {
            TextButton(onClick = onLater, modifier = Modifier.testTag(COMPANION_ASSET_LATER_TAG)) {
                Text(stringResource(R.string.companion_prompt_later))
            }
        },
    )
}

private fun UpdateInstall.isActiveMainUpdate(): Boolean =
    this is UpdateInstall.Checking || this is UpdateInstall.Downloading || this is UpdateInstall.Ready

@Composable
private fun companionPromptBody(offer: CompanionAssetOffer): String {
    val version = offer.release.version.toString()
    val size = offer.release.apk?.sizeBytes?.let(::formatBytes)
    val installed = offer.installedVersion
    return when {
        installed != null && size != null ->
            stringResource(R.string.companion_prompt_update_body_size, version, size, installed)
        installed != null ->
            stringResource(R.string.companion_prompt_update_body, version, installed)
        size != null ->
            stringResource(R.string.companion_prompt_missing_body_size, version, size)
        else ->
            stringResource(R.string.companion_prompt_missing_body, version)
    }
}
