package com.dewijones92.totum.common.testing

import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

public class HarmonyLikeDocumentBuilderFactory : DocumentBuilderFactory() {

    private val delegate = newDefaultInstance()

    override fun newDocumentBuilder(): DocumentBuilder {
        delegate.isNamespaceAware = isNamespaceAware
        delegate.isExpandEntityReferences = isExpandEntityReferences
        return delegate.newDocumentBuilder()
    }

    override fun setAttribute(name: String, value: Any?) = delegate.setAttribute(name, value)

    override fun getAttribute(name: String): Any? = delegate.getAttribute(name)

    override fun setFeature(name: String, value: Boolean) {
        throw ParserConfigurationException(name)
    }

    override fun getFeature(name: String): Boolean = false

    override fun setXIncludeAware(state: Boolean) {
        throw UnsupportedOperationException("xinclude unsupported on Android Harmony")
    }

    public companion object {
        private const val FACTORY_PROPERTY = "javax.xml.parsers.DocumentBuilderFactory"

        public fun <T> installed(block: () -> T): T {
            val before = System.getProperty(FACTORY_PROPERTY)
            System.setProperty(FACTORY_PROPERTY, HarmonyLikeDocumentBuilderFactory::class.java.name)
            try {
                return block()
            } finally {
                if (before == null) System.clearProperty(FACTORY_PROPERTY) else System.setProperty(FACTORY_PROPERTY, before)
            }
        }
    }
}
