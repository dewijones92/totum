package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule as libraryAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule as libraryComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule as libraryEmptyComposeRule

/*
 * The one place that makes the rule of every Compose test. With the library's older rules an effect that comes back
 * from a worker thread goes on there, and now and then the next frame is composed there too, which a LazyColumn does
 * not survive. These queue it for the main thread, as the app does.
 */

fun createComposeRule(): ComposeContentTestRule = libraryComposeRule()

/** With no limit on the whole test, as the rule without a context has none. */
fun createComposeRule(effectContext: CoroutineContext): ComposeContentTestRule =
    libraryComposeRule(ComposeUiTestConfig(effectContext = effectContext, testTimeout = Duration.INFINITE))

inline fun <reified A : ComponentActivity> createAndroidComposeRule():
    AndroidComposeTestRule<ActivityScenarioRule<A>, A> = libraryAndroidComposeRule<A>()

fun createEmptyComposeRule(): ComposeTestRule = libraryEmptyComposeRule()
