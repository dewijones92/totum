package com.dewijones92.totum.browser.app

import com.dewijones92.totum.browser.PageAddress
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.AuthPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ButtonPrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.ChoicePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

internal class PageAsks(private val page: Page) : PromptDelegate {
    private val site: String get() = page.address?.site.orEmpty()

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt) = ask(prompt) { _, leave ->
        Question.Say(site, prompt.message.orEmpty(), leave)
    }

    override fun onButtonPrompt(session: GeckoSession, prompt: ButtonPrompt) = ask(prompt) { answer, leave ->
        Question.YesNo(
            title = site,
            text = prompt.message.orEmpty(),
            instead = null,
            yes = { answer { prompt.confirm(ButtonPrompt.Type.POSITIVE) } },
            leave = leave,
        )
    }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt) =
        ask(prompt) { answer, _ ->
            allowOrNot(R.string.ask_leave) { may -> answer { prompt.confirm(may) } }
        }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt) =
        ask(prompt) { answer, _ ->
            allowOrNot(R.string.ask_send_again) { may -> answer { prompt.confirm(may) } }
        }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt) = ask(prompt) { answer, leave ->
        Question.Write(
            title = site,
            text = prompt.message,
            hint = null,
            start = prompt.defaultValue.orEmpty(),
            done = { answer { prompt.confirm(it) } },
            leave = leave,
        )
    }

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt) =
        ask(prompt) { answer, leave ->
            Question.Write(
                title = null,
                text = null,
                hint = R.string.ask_colour,
                start = prompt.defaultValue.orEmpty(),
                done = { answer { prompt.confirm(it) } },
                leave = leave,
            )
        }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt) = ask(prompt) { answer, leave ->
        Question.Write(
            title = prompt.title,
            text = null,
            hint = WHEN[prompt.type] ?: R.string.ask_date,
            start = prompt.defaultValue.orEmpty(),
            done = { answer { prompt.confirm(it) } },
            leave = leave,
        )
    }

    override fun onAuthPrompt(session: GeckoSession, prompt: AuthPrompt) = ask(prompt) { answer, leave ->
        val onlyPassword = prompt.authOptions.flags and AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
        Question.SignIn(
            site = PageAddress.read(prompt.authOptions.uri)?.site ?: site,
            encrypted = prompt.authOptions.level == AuthPrompt.AuthOptions.Level.SECURE,
            name = prompt.authOptions.username.orEmpty(),
            onlyPassword = onlyPassword,
            done = { name, password ->
                answer { if (onlyPassword) prompt.confirm(password) else prompt.confirm(name, password) }
            },
            leave = leave,
        )
    }

    override fun onChoicePrompt(session: GeckoSession, prompt: ChoicePrompt) = ask(prompt) { answer, leave ->
        Question.Choose(
            title = prompt.title,
            choices = prompt.choices.flatMap { flat(it, 0) },
            many = prompt.type == ChoicePrompt.Type.MULTIPLE,
            done = { answer { prompt.confirm(it.toTypedArray()) } },
            leave = leave,
        )
    }

    override fun onFilePrompt(
        session: GeckoSession,
        prompt: PromptDelegate.FilePrompt,
    ): GeckoResult<PromptResponse> {
        page.note = R.string.note_upload
        return GeckoResult.fromValue(prompt.dismiss())
    }

    private fun flat(choice: ChoicePrompt.Choice, depth: Int): List<Choice> {
        if (choice.separator) return emptyList()
        val inside = choice.items
        val row = Choice(
            id = choice.id,
            label = choice.label,
            depth = depth,
            chosen = choice.selected,
            enabled = inside == null && !choice.disabled,
        )
        return listOf(row) + inside.orEmpty().flatMap { flat(it, depth + 1) }
    }

    private fun allowOrNot(what: Int, answer: (AllowOrDeny) -> Unit) = Question.YesNo(
        title = site,
        text = null,
        instead = what,
        yes = { answer(AllowOrDeny.ALLOW) },
        leave = { answer(AllowOrDeny.DENY) },
    )

    private fun ask(
        prompt: BasePrompt,
        make: (answer: (() -> PromptResponse) -> Unit, leave: () -> Unit) -> Question,
    ): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val answer = { respond: () -> PromptResponse -> if (!prompt.isComplete) result.complete(respond()) }
        val question = make(answer) { answer(prompt::dismiss) }
        prompt.delegate = object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) = page.answered(question)
        }
        page.ask(question)
        return result
    }

    private companion object {
        val WHEN = mapOf(
            DateTimePrompt.Type.DATE to R.string.ask_date,
            DateTimePrompt.Type.MONTH to R.string.ask_month,
            DateTimePrompt.Type.WEEK to R.string.ask_week,
            DateTimePrompt.Type.TIME to R.string.ask_time,
            DateTimePrompt.Type.DATETIME_LOCAL to R.string.ask_date_time,
        )
    }
}
