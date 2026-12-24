package com.dewijones92.totum.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag

internal fun refusedWithoutAsking(granted: Boolean, explainBefore: Boolean, explainAfter: Boolean): Boolean =
    !granted && !explainBefore && !explainAfter

internal fun Context.openTotumsSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

@Composable
internal fun rememberAskOrOpenSettings(permission: String, onAnswer: (granted: Boolean) -> Unit): () -> Unit {
    val activity = LocalActivity.current
    val explain = { activity?.shouldShowRequestPermissionRationale(permission) == true }
    var explainBefore by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val inSettings = refusedWithoutAsking(granted, explainBefore, explain())
        Diag.log("permissions", "dewidebug $permission asked for: granted=$granted opensSettings=$inSettings")
        if (inSettings) activity?.openTotumsSettings()
        onAnswer(granted)
    }
    return {
        explainBefore = explain()
        launcher.launch(permission)
    }
}
