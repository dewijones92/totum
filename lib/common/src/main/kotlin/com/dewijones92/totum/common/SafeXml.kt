package com.dewijones92.totum.common

import org.w3c.dom.Document
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

public object SafeXml {

    public enum class Doctype { REFUSE, DECLARATION_ONLY }

    public class Refused(message: String) : SAXException(message)

    private const val TAG = "xml"
    private const val DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl"
    private const val EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities"
    private const val EXTERNAL_PARAMETER_ENTITIES = "http://xml.org/sax/features/external-parameter-entities"
    private const val LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd"
    private const val ENTITY_RESOLVER = "entity-resolver"

    private val featuresRefused = ConcurrentHashMap<String, AtomicLong>()
    private val documentsRefused = AtomicLong()

    public fun parse(
        caller: String,
        xml: String,
        doctype: Doctype = Doctype.REFUSE,
        namespaceAware: Boolean = false,
    ): Document = parse(caller, xml.toByteArray(Charsets.UTF_8), doctype, namespaceAware)

    public fun parse(
        caller: String,
        bytes: ByteArray,
        doctype: Doctype = Doctype.REFUSE,
        namespaceAware: Boolean = false,
    ): Document {
        refuseIfUnsafe(caller, bytes, doctype)
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = namespaceAware
        tryFeature(caller, factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        tryFeature(caller, factory, DISALLOW_DOCTYPE, doctype == Doctype.REFUSE)
        tryFeature(caller, factory, EXTERNAL_GENERAL_ENTITIES, false)
        tryFeature(caller, factory, EXTERNAL_PARAMETER_ENTITIES, false)
        tryFeature(caller, factory, LOAD_EXTERNAL_DTD, false)
        val builder = factory.newDocumentBuilder()
        platformMayRefuse(
            caller,
            ENTITY_RESOLVER
        ) { builder.setEntityResolver { _, _ -> InputSource(StringReader("")) } }
        return builder.parse(ByteArrayInputStream(bytes))
    }

    public fun refusedFeatureCounts(): Map<String, Long> = featuresRefused.mapValues { it.value.get() }

    public fun refusedDocumentCount(): Long = documentsRefused.get()

    public fun diagnostics(): Map<String, String> = mapOf(
        "xml.platformRefusals" to refusedFeatureCounts().entries.sortedBy { it.key }
            .joinToString("; ") { "${it.key}=${it.value}" }
            .ifEmpty { "none" },
        "xml.documentsRefused" to refusedDocumentCount().toString(),
    )

    internal fun resetCounts() {
        featuresRefused.clear()
        documentsRefused.set(0)
    }

    private fun refuseIfUnsafe(caller: String, bytes: ByteArray, doctype: Doctype) {
        val reason = refusalReason(String(bytes, Charsets.UTF_8), bytes.contains(0), doctype) ?: return
        val total = documentsRefused.incrementAndGet()
        Diag.warn(
            TAG,
            "dewidebug caller=$caller: refused an XML document of ${bytes.size} bytes because $reason " +
                "[doctype policy=$doctype, refused so far=$total]",
        )
        throw Refused("$caller: XML refused because $reason")
    }

    private fun refusalReason(text: String, hasNul: Boolean, doctype: Doctype): String? = when {
        hasNul -> "it holds NUL bytes, so it may be UTF-16 text whose prolog cannot be read"
        else -> XmlProlog(text, doctype).refusal()
    }

    private fun tryFeature(caller: String, factory: DocumentBuilderFactory, name: String, value: Boolean) =
        platformMayRefuse(caller, name) { factory.setFeature(name, value) }

    @Suppress("TooGenericExceptionCaught")
    private fun platformMayRefuse(caller: String, name: String, apply: () -> Unit) {
        try {
            apply()
        } catch (e: Exception) {
            val total = featuresRefused.computeIfAbsent(name) { AtomicLong() }.incrementAndGet()
            if (total == 1L) {
                Diag.log(
                    TAG,
                    "dewidebug caller=$caller: this platform's XML parser refuses $name " +
                        "(${e.javaClass.simpleName}); said once per process, the running count is " +
                        "xml.platformRefusals in the state block, so the prolog check for " +
                        "DOCTYPE and ENTITY is what guards on this platform",
                )
            }
        }
    }
}
