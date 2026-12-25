package com.dewijones92.totum.ai

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.digest.DigestService
import com.dewijones92.totum.data.digest.DigestSubject
import com.dewijones92.totum.data.digest.StoredDigest
import com.dewijones92.totum.data.digest.TranscriptAnswer
import com.dewijones92.totum.data.digest.TranscriptDigest
import com.dewijones92.totum.data.digest.TranscriptReply
import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class DigestRuns(
    val kept: StateFlow<Map<String, StoredDigest>>,
    private val summarise: suspend (DigestSubject, List<Cue>, Boolean) -> AskOutcome<TranscriptDigest>,
    private val ask: suspend (DigestSubject, List<Cue>, String) -> AskOutcome<TranscriptReply>,
    private val operations: Operations?,
    private val scope: CoroutineScope,
) {
    constructor(service: DigestService, operations: Operations?, scope: CoroutineScope) :
        this(service.digests, service::summarise, service::ask, operations, scope)

    sealed interface Summary {
        data object Working : Summary
        data class Failed(val why: String) : Summary
    }

    data class Asked(val number: Long, val question: String, val answer: Answer)

    sealed interface Answer {
        data object Working : Answer
        data object Stopped : Answer
        data class Given(val answer: TranscriptAnswer, val shortened: Boolean) : Answer
        data class Failed(val why: String) : Answer
    }

    private val numbers = AtomicLong()
    private val _summaries = MutableStateFlow<Map<String, Summary>>(emptyMap())
    val summaries: StateFlow<Map<String, Summary>> = _summaries.asStateFlow()
    private val _asked = MutableStateFlow<Map<String, List<Asked>>>(emptyMap())
    val asked: StateFlow<Map<String, List<Asked>>> = _asked.asStateFlow()

    fun startSummary(subject: DigestSubject, cues: List<Cue>, label: String, again: Boolean) {
        val id = subject.itemId
        if (_summaries.value[id] == Summary.Working) return
        Diag.log(TAG, "dewidebug $id: summary asked for by hand [again=$again]")
        _summaries.update { it + (id to Summary.Working) }
        scope.launch {
            var failed: Summary.Failed? = null
            try {
                val end = operations.tracking("digest:$id", OperationKind.TASK, label) {
                    when (val outcome = summarise(subject, cues, again)) {
                        is AskOutcome.Answered -> OperationEnd.Done(outcome.value.chapters.size)
                        is AskOutcome.Failed -> OperationEnd.Failed(outcome.reason)
                    }
                }
                failed = (end as? OperationEnd.Failed)?.let { Summary.Failed(it.why) }
            } finally {
                _summaries.update { held -> failed?.let { held + (id to it) } ?: (held - id) }
            }
        }
    }

    fun startAsking(subject: DigestSubject, cues: List<Cue>, question: String, label: String) {
        val id = subject.itemId
        val asked = Asked(numbers.incrementAndGet(), question, Answer.Working)
        _asked.update { held ->
            val here = (held[id].orEmpty() + asked).takeLast(QUESTIONS_KEPT)
            val others = (held - id).entries.toList().takeLast(ITEMS_KEPT - 1).associate { it.toPair() }
            others + (id to here)
        }
        scope.launch {
            var answer: Answer = Answer.Stopped
            try {
                val end = operations.tracking("digest-ask:$id:$question", OperationKind.TASK, label) {
                    when (val outcome = ask(subject, cues, question)) {
                        is AskOutcome.Answered -> {
                            answer = Answer.Given(outcome.value.answer, outcome.value.shortened)
                            OperationEnd.Done(outcome.value.answer.moments.size)
                        }
                        is AskOutcome.Failed -> OperationEnd.Failed(outcome.reason)
                    }
                }
                if (end is OperationEnd.Failed) answer = Answer.Failed(end.why)
            } finally {
                settle(id, asked.copy(answer = answer))
            }
        }
    }

    private fun settle(id: String, done: Asked) = _asked.update { held ->
        val here = held[id] ?: return@update held
        held + (id to here.map { if (it.number == done.number) done else it })
    }

    private companion object {
        const val TAG = "digest"
        const val QUESTIONS_KEPT = 20
        const val ITEMS_KEPT = 20
    }
}
