package com.dewijones92.totum.ui.kids

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun rememberScreenReader(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var reads by remember { mutableStateOf(manager.readsAloud()) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.AccessibilityServicesStateChangeListener { reads = it.readsAloud() }
        manager.addAccessibilityServicesStateChangeListener(listener)
        onDispose { manager.removeAccessibilityServicesStateChangeListener(listener) }
    }
    return reads
}

private fun AccessibilityManager.readsAloud(): Boolean =
    getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNotEmpty()
