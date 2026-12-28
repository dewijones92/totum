package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.control.UpnpXml

internal class RefusedCall(val refusal: Refusal) : Exception(refusal.words)

internal class Call(val sender: Sender, private val said: Map<String, String>) {
    fun text(name: String): String = said[name] ?: throw RefusedCall(Refusal.INVALID_ARGS)

    fun number(name: String): Int = text(name).trim().toIntOrNull() ?: throw RefusedCall(Refusal.INVALID_ARGS)
}

internal class Variable(
    val name: String,
    val type: String = "string",
    val allowed: List<String> = emptyList(),
    val upTo: Int? = null,
    val isTold: Boolean = false,
)

internal class Action(
    val name: String,
    val takes: List<Pair<String, String>> = emptyList(),
    val gives: List<Pair<String, String>> = emptyList(),
    private val does: (Call) -> List<String> = { emptyList() },
) {
    fun answer(call: Call): List<Pair<String, String>> {
        takes.forEach { (argument, _) -> call.text(argument) }
        if (takes.any { it.first == INSTANCE } && call.text(INSTANCE).trim() != "0") throw RefusedCall(Refusal.INSTANCE)
        return gives.map { it.first }.zip(does(call))
    }

    companion object {
        const val INSTANCE = "InstanceID"
    }
}

internal class RendererService(
    val name: String,
    private val variables: List<Variable>,
    val actions: List<Action>,
    val tells: (Sender) -> List<Pair<String, String>>,
) {
    val type: String get() = "urn:schemas-upnp-org:service:$name:1"

    fun description(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<scpd xmlns=\"urn:schemas-upnp-org:service-1-0\">")
        append("<specVersion><major>1</major><minor>0</minor></specVersion><actionList>")
        actions.forEach { action ->
            append("<action><name>${action.name}</name><argumentList>")
            action.takes.forEach { append(argument(it, "in")) }
            action.gives.forEach { append(argument(it, "out")) }
            append("</argumentList></action>")
        }
        append("</actionList><serviceStateTable>")
        variables.forEach { append(described(it)) }
        append("</serviceStateTable></scpd>")
    }

    private fun argument(argument: Pair<String, String>, direction: String): String =
        "<argument><name>${argument.first}</name><direction>$direction</direction>" +
            "<relatedStateVariable>${argument.second}</relatedStateVariable></argument>"

    private fun described(variable: Variable): String = buildString {
        append("<stateVariable sendEvents=\"${if (variable.isTold) "yes" else "no"}\">")
        append("<name>${variable.name}</name><dataType>${variable.type}</dataType>")
        if (variable.allowed.isNotEmpty()) {
            append("<allowedValueList>")
            variable.allowed.forEach { append("<allowedValue>${UpnpXml.escape(it)}</allowedValue>") }
            append("</allowedValueList>")
        }
        variable.upTo?.let {
            append("<allowedValueRange><minimum>0</minimum><maximum>$it</maximum><step>1</step></allowedValueRange>")
        }
        append("</stateVariable>")
    }
}

internal fun Refusal?.orElseDone(): List<String> = if (this == null) emptyList() else throw RefusedCall(this)

internal fun lastChange(namespace: String, values: List<Pair<String, String>>, channel: String = ""): String =
    values.joinToString(
        separator = "",
        prefix = "<Event xmlns=\"urn:schemas-upnp-org:metadata-1-0/$namespace/\"><InstanceID val=\"0\">",
        postfix = "</InstanceID></Event>",
    ) { (name, value) -> "<$name$channel val=\"${UpnpXml.escape(value)}\"/>" }
