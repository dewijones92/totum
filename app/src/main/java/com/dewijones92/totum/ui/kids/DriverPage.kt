package com.dewijones92.totum.ui.kids

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Driver
import com.dewijones92.totum.kids.Face
import com.dewijones92.totum.kids.KeptDriver
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.pickedPhoto
import kotlinx.coroutines.launch

@Composable
internal fun DriverChoices(kept: KeptDriver, recorder: Recorder) {
    val driver = LocalDriver.current.driver
    val notKept by kept.notKept.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(driver.name) }
    Column {
        Heading(R.string.kids_driver)
        Note(stringResource(R.string.kids_driver_detail))
        OutlinedTextField(
            value = name,
            onValueChange = { typed ->
                name = driver.named(typed).name
                kept.change { it.named(typed) }
            },
            label = { Text(stringResource(R.string.kids_driver_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag(KIDS_DRIVER_NAME_TAG),
        )
        if (notKept) Note(stringResource(R.string.kids_driver_not_kept))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            PhotoChoice(kept)
            Driver.ANIMALS.forEach { animal -> AnimalChoice(animal, driver) { kept.change { it.drawnAs(animal) } } }
        }
        HelloVoice(recorder)
        if (driver.there || Driver.HELLO in recorder.kept) {
            TextButton(
                onClick = {
                    name = ""
                    kept.forget()
                    recorder.forgetHello()
                },
                modifier = Modifier.padding(horizontal = 8.dp).testTag(KIDS_DRIVER_FORGET_TAG),
            ) { Text(stringResource(R.string.kids_driver_forget)) }
        }
    }
}

@Composable
private fun AnimalChoice(animal: String, driver: Driver, onChoose: () -> Unit) {
    val chosen = driver.face == Face.ANIMAL && driver.animal == animal
    val name = remember(animal) { Words.all.firstOrNull { animal in it.pictures }?.id?.value ?: animal }
    val ring = if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .border(BorderStroke(3.dp, ring), CircleShape)
            .clickable(role = Role.RadioButton, onClick = onChoose)
            .testTag("$KIDS_DRIVER_ANIMAL_TAG$animal")
            .semantics {
                contentDescription = name
                selected = chosen
            },
    ) { Drawn(animal, 40.dp) }
}

@Composable
private fun PhotoChoice(kept: KeptDriver) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var unread by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked == null) return@rememberLauncherForActivityResult
        scope.launch {
            photo = pickedPhoto(resolver, picked)
            unread = photo == null
        }
    }
    OutlinedButton(
        onClick = { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        modifier = Modifier.testTag(KIDS_DRIVER_PHOTO_TAG),
    ) { Text(stringResource(R.string.kids_driver_photo)) }
    if (unread) Note(stringResource(R.string.kids_driver_unread))
    photo?.let { shown ->
        CutTheFace(
            photo = shown,
            onCut = { cut ->
                photo = null
                scope.launch { unread = !kept.photograph(cut) }
            },
            onDrop = { photo = null },
        )
    }
}

internal const val KIDS_DRIVER_NAME_TAG = "kids-driver-name"
internal const val KIDS_DRIVER_PHOTO_TAG = "kids-driver-photo"
internal const val KIDS_DRIVER_ANIMAL_TAG = "kids-driver-animal-"
internal const val KIDS_DRIVER_FORGET_TAG = "kids-driver-forget"
