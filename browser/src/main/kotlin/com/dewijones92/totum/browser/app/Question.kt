package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes

internal data class Choice(val id: String, val label: String, val depth: Int, val chosen: Boolean, val enabled: Boolean)

internal data class Hint(@param:StringRes val words: Int, val example: String)

internal sealed interface Question {
    val leave: () -> Unit

    data class Say(val title: String?, val text: String, override val leave: () -> Unit) : Question

    data class YesNo(
        val title: String?,
        val text: String?,
        @param:StringRes val instead: Int?,
        val yes: () -> Unit,
        override val leave: () -> Unit,
    ) : Question

    data class MayIt(
        @param:StringRes val what: Int,
        val site: String,
        val yes: () -> Unit,
        override val leave: () -> Unit,
    ) : Question

    data class Write(
        val title: String?,
        val text: String?,
        val hint: Hint?,
        val start: String,
        val done: (String) -> Unit,
        override val leave: () -> Unit,
    ) : Question

    data class SignIn(
        val site: String,
        val encrypted: Boolean,
        val name: String,
        val onlyPassword: Boolean,
        val done: (String, String) -> Unit,
        override val leave: () -> Unit,
    ) : Question

    data class Choose(
        val title: String?,
        val choices: List<Choice>,
        val many: Boolean,
        val done: (List<String>) -> Unit,
        override val leave: () -> Unit,
    ) : Question
}
