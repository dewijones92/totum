package com.dewijones92.totum.browser.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun QuestionDialog(question: Question, onAnswered: () -> Unit) {
    val after = { act: () -> Unit ->
        {
            act()
            onAnswered()
        }
    }
    val leave = after(question.leave)
    when (question) {
        is Question.Say -> Ask(question.title?.let { stringResource(R.string.ask_from, it) }, leave, leave, false) {
            Text(question.text)
        }
        is Question.YesNo -> {
            val title = question.title?.takeIf { question.text != null }
            Ask(title?.let { stringResource(R.string.ask_from, it) }, after(question.yes), leave) {
                Text(question.instead?.let { stringResource(it) } ?: question.text.orEmpty())
            }
        }
        is Question.MayIt -> Ask(null, after(question.yes), leave) {
            Text(stringResource(question.what, question.site))
        }
        is Question.Write -> WriteDialog(question, after, leave)
        is Question.SignIn -> SignInDialog(question, after, leave)
        is Question.Choose -> ChooseDialog(question, after, leave)
    }
}

@Composable
private fun Ask(
    title: String?,
    onYes: () -> Unit,
    onNo: () -> Unit,
    mayRefuse: Boolean = true,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onNo,
        confirmButton = {
            TextButton(onClick = onYes) {
                Text(stringResource(if (mayRefuse) R.string.ask_yes else R.string.ask_ok))
            }
        },
        dismissButton = if (mayRefuse) {
            { TextButton(onClick = onNo) { Text(stringResource(R.string.ask_no)) } }
        } else {
            null
        },
        title = title?.let { { Text(it) } },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
    )
}

@Composable
private fun WriteDialog(question: Question.Write, after: (() -> Unit) -> () -> Unit, leave: () -> Unit) {
    var text by remember(question) { mutableStateOf(question.start) }
    Ask(question.title?.let { stringResource(R.string.ask_from, it) }, after { question.done(text) }, leave) {
        question.text?.let { Text(it) }
        question.hint?.let { Text(stringResource(it.words, it.example)) }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun SignInDialog(question: Question.SignIn, after: (() -> Unit) -> () -> Unit, leave: () -> Unit) {
    var name by remember(question) { mutableStateOf(question.name) }
    var password by remember(question) { mutableStateOf("") }
    Ask(stringResource(R.string.ask_sign_in, question.site), after { question.done(name, password) }, leave) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!question.encrypted) Text(stringResource(R.string.ask_sign_in_plain))
            if (!question.onlyPassword) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.ask_name)) })
            }
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.ask_password)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
            )
        }
    }
}

@Composable
private fun ChooseDialog(question: Question.Choose, after: (() -> Unit) -> () -> Unit, leave: () -> Unit) {
    var chosen by remember(question) {
        mutableStateOf(question.choices.filter { it.chosen && it.enabled }.map(Choice::id).toSet())
    }
    AlertDialog(
        onDismissRequest = leave,
        confirmButton = {
            if (question.many) {
                TextButton(onClick = after { question.done(chosen.toList()) }) { Text(stringResource(R.string.ask_ok)) }
            }
        },
        dismissButton = { TextButton(onClick = leave) { Text(stringResource(R.string.ask_no)) } },
        title = { Text(question.title?.ifBlank { null } ?: stringResource(R.string.ask_choose)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                question.choices.forEach { choice ->
                    ChoiceRow(choice, choice.id in chosen) {
                        when {
                            !question.many -> after { question.done(listOf(choice.id)) }()
                            choice.id in chosen -> chosen -= choice.id
                            else -> chosen += choice.id
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun ChoiceRow(choice: Choice, isChosen: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = choice.enabled, onClick = onChoose)
            .padding(start = 16.dp * choice.depth, top = 12.dp, bottom = 12.dp),
    ) {
        Text(if (isChosen) "✅ ${choice.label}" else choice.label)
    }
}
