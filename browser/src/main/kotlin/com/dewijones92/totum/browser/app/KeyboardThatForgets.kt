package com.dewijones92.totum.browser.app

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun KeyboardThatForgets(forgets: Boolean, content: @Composable () -> Unit) {
    val interceptor = remember(forgets) {
        PlatformTextInputInterceptor { request, next ->
            next.startInputMethod(if (forgets) Forgetting(request) else request)
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

private class Forgetting(private val request: PlatformTextInputMethodRequest) : PlatformTextInputMethodRequest {
    override fun createInputConnection(outAttributes: EditorInfo): InputConnection =
        request.createInputConnection(outAttributes).also {
            outAttributes.imeOptions = outAttributes.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
}
