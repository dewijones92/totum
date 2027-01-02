package com.dewijones92.totum.ui.devices

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.latestKnown
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.homeserver.signInToTheHomeServer
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.ListThenDetail
import com.dewijones92.totum.ui.common.rememberLinkOpener
import com.dewijones92.totum.ui.common.rememberTelling
import com.dewijones92.totum.ui.common.rememberWorkThatOutlivesThePage
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.About
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.Facts
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.UiState
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.Why
import com.dewijones92.totum.ui.family.ControlFromHere
import kotlinx.coroutines.launch

/**
 * Every device that is signed in to the home server, with what is known about it and a way to end each sign-in, and
 * the truth about the YouTube sign-in, which only Google can end from elsewhere (ADR 341).
 */
@Composable
fun MyDevicesScreen(container: AppContainer, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val words = MyDevicesViewModel.Words(
        looking = stringResource(R.string.devices_title),
        ending = stringResource(R.string.devices_ending),
    )
    val viewModel: MyDevicesViewModel = viewModel(factory = MyDevicesViewModel.factory(container, words))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val about by viewModel.about.collectAsStateWithLifecycle()
    val settings by container.appPreferences.settings.collectAsStateWithLifecycle()
    val update by container.appUpdate.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ended = stringResource(R.string.devices_ended)
    val saved = stringResource(R.string.devices_marked)
    val telling = rememberTelling()
    val work = rememberWorkThatOutlivesThePage(container.applicationScope, container.teller::tell)
    var asking by remember { mutableStateOf<DevicesDialog?>(null) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val replaced by container.homeServerSignIn.replacedSignIns.collectAsStateWithLifecycle()

    LaunchedEffect(settings.homeServerBase, settings.homeServerToken, replaced) { viewModel.refresh() }
    val activity = LocalActivity.current
    DisposableEffect(viewModel) {
        onDispose { if (activity?.isChangingConfigurations != true) viewModel.left() }
    }

    val listed = state as? UiState.Listed
    val shown = listed?.let { it.others + listOfNotNull(it.here) }?.firstOrNull { it.id == open }
    val stayed = listed?.stayed?.get(open)?.let { stringResource(R.string.devices_stayed, it) }
    ListThenDetail(shown, listKey = "my devices", onBack = { open = null }, list = {
        Surface(modifier = modifier.fillMaxSize()) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                BackHeader(stringResource(R.string.devices_title), onBack, scrollsAway = false)
                (state as? UiState.NoList ?: listed?.trouble)?.let { why ->
                    NoList(
                        why,
                        onSignIn = { context.signInToTheHomeServer(container, settings.homeServerBase) },
                        onTryAgain = viewModel::refresh,
                    )
                }
                if (state == UiState.Asking) Line(stringResource(R.string.devices_asking))
                listed?.let { Listed(it, about, update.latestKnown, onOpen = { id -> open = id }) { asking = it } }
                YouTubeIsSeparate()
            }
        }
    }) { device ->
        DevicePage(
            device,
            about,
            update.latestKnown,
            stayed,
            going = device.id in listed?.ending.orEmpty(),
            onBack = { open = null },
            onSignOut = { asking = DevicesDialog.SignOut(listOf(device)) },
            onRename = { asking = DevicesDialog.Rename },
            onMark = { mark ->
                viewModel.mark(device, mark)
                telling.wentWell(saved, "devices")
            },
        ) { ControlIt(container, device, about) }
    }
    DevicesDialogs(
        asking,
        about,
        nameNow = container.signInName::plain,
        onDone = { asking = null },
        onSignOut = { devices ->
            work.scope.launch {
                val why = viewModel.signOut(devices.map { it.id })
                work.sayIfThePageIsLeft(why ?: ended, worked = why == null)
            }
        },
        onRename = { name ->
            container.signInName.choose(name)
            context.signInToTheHomeServer(container, settings.homeServerBase)
        },
    )
}

@Composable
private fun ControlIt(container: AppContainer, device: SignedInDevice, about: About) {
    if (device.isThisOne || device.isTv || about.facts != Facts.HERE) return
    ControlFromHere(
        container,
        FamilyId(about.known[device.id]?.own.orEmpty(), sentName(device)),
        signIn = device.id,
        title = titleOf(device, about.marks[device.id]),
    )
}

@Composable
private fun Listed(
    state: UiState.Listed,
    about: About,
    latest: AppVersion?,
    onOpen: (String) -> Unit,
    ask: (DevicesDialog) -> Unit,
) {
    Line(stringResource(R.string.devices_intro))
    if (about.facts != Facts.HERE) WhyNoFacts(about, hasFacts = true)
    state.here?.let { here ->
        SectionTitle(stringResource(R.string.devices_this_one))
        DeviceRow(here, about, latest, onOpen) {
            TextButton(onClick = { ask(DevicesDialog.Rename) }) { Text(stringResource(R.string.devices_change_name)) }
        }
    }
    SectionTitle(stringResource(R.string.devices_others))
    if (state.others.isEmpty()) Line(stringResource(R.string.devices_no_others))
    state.others.sortedByDescending { lastHeardMs(it, about.known[it.id]) ?: 0 }.forEach { device ->
        val going = device.id in state.ending
        DeviceRow(
            device,
            about,
            latest,
            onOpen,
            news = if (going) {
                stringResource(R.string.devices_signing_out)
            } else {
                state.stayed[device.id]?.let { stringResource(R.string.devices_stayed, it) }
            },
        ) {
            TextButton(
                onClick = { ask(DevicesDialog.SignOut(listOf(device))) },
                enabled = !going,
                modifier = Modifier.testTag(signOutTag(device.id)),
            ) { Text(stringResource(R.string.devices_sign_out)) }
        }
    }
    val canGo = state.others.filterNot { it.id in state.ending }
    if (state.others.size > 1) {
        OutlinedButton(
            onClick = { ask(DevicesDialog.SignOut(canGo)) },
            enabled = canGo.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(SIGN_OUT_ALL_TAG),
        ) { Text(stringResource(R.string.devices_sign_out_all)) }
    }
}

@Composable
private fun DeviceRow(
    device: SignedInDevice,
    about: About,
    latest: AppVersion?,
    onOpen: (String) -> Unit,
    news: String? = null,
    action: @Composable () -> Unit,
) {
    val known = about.known[device.id]
    val mark = about.marks[device.id]
    Column(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.devices_open)) { onOpen(device.id) }
            .testTag(deviceTag(device.id))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(titleOf(device, mark), style = MaterialTheme.typography.bodyLarge)
        val lines = listOfNotNull(
            stringResource(R.string.devices_new).takeIf { device.id in about.newOnes },
            if (mark?.label.isNullOrBlank()) null else stringResource(R.string.devices_sent_name, sentName(device)),
        ) + rowFacts(device, known, latest, about.known.values) + listOfNotNull(
            mark?.note?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.devices_note_shown, it) },
            news,
        )
        lines.forEach { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Below the words and not beside them: large letters would leave a name no room.
        Box(Modifier.align(Alignment.End)) { action() }
    }
}

@Composable
private fun NoList(state: UiState.NoList, onSignIn: () -> Unit, onTryAgain: () -> Unit) {
    Line(
        when (state.why) {
            Why.NO_SERVER_SET_UP -> stringResource(R.string.devices_none_set_up)
            Why.NOT_SIGNED_IN -> stringResource(R.string.devices_not_signed_in)
            Why.SIGNED_OUT_THERE -> stringResource(R.string.devices_signed_out_there)
            Why.NO_ANSWER -> stringResource(R.string.devices_no_answer)
            Why.SERVER_TOO_OLD -> stringResource(R.string.devices_server_too_old)
            Why.STOPPED -> stringResource(R.string.devices_stopped)
            Why.SOMETHING_ELSE -> stringResource(R.string.devices_other_trouble, state.reason.orEmpty())
        },
    )
    val (label, onClick) = when (state.why) {
        Why.NO_SERVER_SET_UP -> return
        Why.NOT_SIGNED_IN, Why.SIGNED_OUT_THERE -> R.string.devices_sign_in to onSignIn
        Why.NO_ANSWER, Why.SERVER_TOO_OLD, Why.STOPPED, Why.SOMETHING_ELSE -> R.string.devices_try_again to onTryAgain
    }
    Button(onClick = onClick, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(label))
    }
}

@Composable
private fun YouTubeIsSeparate() {
    val open = rememberLinkOpener()
    HorizontalDivider(Modifier.padding(top = 16.dp))
    SectionTitle(stringResource(R.string.devices_youtube_title))
    Line(stringResource(R.string.devices_youtube_own))
    Line(stringResource(R.string.devices_youtube_google))
    OutlinedButton(
        onClick = { open(GOOGLES_PAGE) },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(GOOGLES_PAGE_TAG),
    ) { Text(stringResource(R.string.devices_youtube_open)) }
}

@Composable
internal fun SectionTitle(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
)

@Composable
internal fun Line(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp),
)

internal fun deviceTag(id: String): String = "devices-row-$id"
internal fun signOutTag(id: String): String = "devices-sign-out-$id"
internal const val SIGN_OUT_ALL_TAG = "devices-sign-out-all"
internal const val GOOGLES_PAGE_TAG = "devices-googles-page"

/** The page that YouTube's own help names for taking access away from "YouTube on TV". */
internal const val GOOGLES_PAGE = "https://myaccount.google.com/permissions"
