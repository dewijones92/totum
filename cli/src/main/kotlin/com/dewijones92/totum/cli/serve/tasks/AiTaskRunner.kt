package com.dewijones92.totum.cli.serve.tasks

import com.dewijones92.totum.cli.BuildInfo
import com.dewijones92.totum.cli.serve.AnswerDidNotFit
import com.dewijones92.totum.cli.serve.BrainFailure
import com.dewijones92.totum.cli.serve.NotRetried
import com.dewijones92.totum.cli.serve.ai.Completed
import com.dewijones92.totum.cli.serve.ai.Completer
import com.dewijones92.totum.cli.serve.ai.Completion
import com.dewijones92.totum.cli.serve.ai.ProblemReport
import com.dewijones92.totum.cli.serve.forTheLog
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.serialization.KSerializer
import java.util.UUID

internal data class AiPrompt(
    val caller: String,
    val what: String,
    val system: String,
    val message: String,
    val schema: String,
    val tools: String = "",
    val files: Map<String, String> = emptyMap(),
)

internal class AiTaskRunner(
    private val completer: Completer,
    private val service: String = "totum-fetch",
    private val tag: String = "ai-task",
) {

    suspend fun <T> run(prompt: AiPrompt, serializer: KSerializer<T>): T = runDetailed(prompt, serializer).first

    suspend fun <T> runDetailed(prompt: AiPrompt, serializer: KSerializer<T>): Pair<T, Completed> {
        var failure: BrainFailure? = null
        for (attempt in 1..ATTEMPTS) {
            try {
                val completed = completer.completeDetailed(completion(prompt, attempt))
                return decoded(serializer, completed.structured) to completed
            } catch (refused: NotRetried) {
                Diag.warn(tag, "${prompt.what} as ${prompt.caller}: not retrying: ${refused.forTheLog()}")
                throw refused
            } catch (misfit: AnswerDidNotFit) {
                Diag.warn(tag, "${prompt.what} attempt $attempt of $ATTEMPTS did not fit: ${misfit.forTheLog()}")
                completer.report(ProblemReport(prompt.caller, prompt.what, misfit.message.orEmpty(), BuildInfo.VERSION))
                failure = misfit
            } catch (broken: BrainFailure) {
                Diag.warn(tag, "${prompt.what} attempt $attempt of $ATTEMPTS failed: ${broken.forTheLog()}")
                failure = broken
            }
        }
        throw failure ?: BrainFailure("no answer")
    }

    private fun <T> decoded(serializer: KSerializer<T>, structured: kotlinx.serialization.json.JsonObject): T =
        runCatching { AskJson.decodeFromJsonElement(serializer, structured) }
            .getOrElse { throw AnswerDidNotFit("answer did not fit: ${it.message?.take(QUOTED)}", it) }

    private fun completion(prompt: AiPrompt, attempt: Int) = Completion(
        prompt.caller,
        prompt.what,
        prompt.system,
        prompt.message,
        prompt.schema,
        prompt.tools,
        version = BuildInfo.VERSION,
        requestId = UUID.randomUUID().toString(),
        meta = mapOf("attempt" to "$attempt", "service" to service),
        files = prompt.files,
    )

    private companion object {
        const val ATTEMPTS = 2
        const val QUOTED = 300
    }
}
