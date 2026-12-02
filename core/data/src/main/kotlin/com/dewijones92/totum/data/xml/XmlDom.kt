package com.dewijones92.totum.data.xml

import org.w3c.dom.Element

/**
 * Shared DOM traversal used by the feed and OPML parsers, so neither
 * re-implements child/descendant walking. Parsing itself is `SafeXml`.
 */
internal fun Element.childElements(name: String): List<Element> {
    val result = mutableListOf<Element>()
    var child = firstChild
    while (child != null) {
        if (child is Element && child.tagName == name) result += child
        child = child.nextSibling
    }
    return result
}

internal fun Element.firstChildElement(name: String): Element? = childElements(name).firstOrNull()

internal fun Element.firstChildText(name: String): String? =
    firstChildElement(name)?.textContent?.trim()?.ifBlank { null }

/** Every descendant element named [name], at any depth (document order). */
internal fun Element.descendantsNamed(name: String): List<Element> {
    val nodes = getElementsByTagName(name)
    return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
}
