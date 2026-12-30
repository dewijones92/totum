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
                hint = Hint(R.string.ask_colour, "#ff8800"),
                start = prompt.defaultValue.orEmpty(),
                done = { answer { prompt.confirm(it) } },
                leave = leave,
            )
        }

    override fun onDateTimePrompt(session: GeckoSession, prompt: DateTimePrompt) = ask(prompt) { answer, leave ->
        Question.Write(
            title = prompt.title,
            text = null,
            hint = WHEN[prompt.type] ?: A_DAY,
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
        choose(prompt, answer, leave)
    }

    override fun onFilePrompt(
        session: GeckoSession,
        prompt: PromptDelegate.FilePrompt,
    ): GeckoResult<PromptResponse> {
        page.note = R.string.note_upload
        return GeckoResult.fromValue(prompt.dismiss())
    }

    private fun choose(prompt: ChoicePrompt, answer: (() -> PromptResponse) -> Unit, leave: () -> Unit) =
        Question.Choose(
            title = prompt.title,
            choices = prompt.choices.flatMap { flat(it, 0) },
            many = prompt.type == ChoicePrompt.Type.MULTIPLE,
            done = { answer { prompt.confirm(it.toTypedArray()) } },
            leave = leave,
        )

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
        fun answerTo(asked: BasePrompt) = { respond: () -> PromptResponse ->
            if (!asked.isComplete) result.complete(respond())
        }
        var question = make(answerTo(prompt)) { answerTo(prompt)(prompt::dismiss) }
        prompt.delegate = object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: BasePrompt) = page.answered(question)

            override fun onPromptUpdate(prompt: BasePrompt) {
                if (prompt !is ChoicePrompt) return
                val next = choose(prompt, answerTo(prompt)) { answerTo(prompt)(prompt::dismiss) }
                page.changed(question, next)
                question = next
            }
        }
        page.ask(question)
        return result
    }

    private companion object {
        val A_DAY = Hint(R.string.ask_date, "2027-01-31")
        val WHEN = mapOf(
            DateTimePrompt.Type.DATE to A_DAY,
            DateTimePrompt.Type.MONTH to Hint(R.string.ask_month, "2027-01"),
            DateTimePrompt.Type.WEEK to Hint(R.string.ask_week, "2027-W04"),
            DateTimePrompt.Type.TIME to Hint(R.string.ask_time, "18:30"),
            DateTimePrompt.Type.DATETIME_LOCAL to Hint(R.string.ask_date_time, "2027-01-31T18:30"),
        )
    }
}
