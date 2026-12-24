package com.familyconnect.app.ui.common.model

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

class StringResourceFormattingTest {
    private data class TextResource(val name: String, val quantity: String?, val text: String) {
        val placeholders: List<String>
            get() = Placeholder.findAll(text).map { "${it.groupValues[1]}:${it.groupValues[2]}" }.toList()
    }

    @Test fun stringAndPluralResourcesHaveSafeMatchingFormatPlaceholders() {
        val english = readResources("src/main/res/values")
        val vietnamese = readResources("src/main/res/values-vi")
        (english + vietnamese).forEach { resource ->
            if (resource.placeholders.isEmpty()) {
                assertFalse("${resource.name} contains escaped percent signs", resource.text.contains("%%"))
            } else {
                val arguments = arrayOfNulls<Any>(resource.placeholders.maxOf { it.substringBefore(':').toInt() })
                resource.placeholders.forEach { placeholder ->
                    val index = placeholder.substringBefore(':').toInt() - 1
                    arguments[index] = when (placeholder.substringAfter(':')) {
                        "d", "o", "x" -> 1
                        "f", "e", "g", "a" -> 1.25
                        "s" -> "value"
                        "b" -> true
                        "c" -> 'c'
                        else -> throw AssertionError("Unsupported format placeholder $placeholder in ${resource.name}")
                    }
                }
                try {
                    String.format(Locale.ROOT, resource.text, *arguments)
                } catch (error: RuntimeException) {
                    throw AssertionError("${resource.name} cannot be formatted", error)
                }
            }
        }

        val englishByName = english.groupBy(TextResource::name)
        val vietnameseByName = vietnamese.groupBy(TextResource::name)
        assertEquals(englishByName.keys, vietnameseByName.keys)
        englishByName.forEach { (name, englishItems) ->
            val vietnameseItems = vietnameseByName.getValue(name)
            assertEquals("plural shape for $name", englishItems.map(TextResource::quantity).toSet(), vietnameseItems.map(TextResource::quantity).toSet())
            englishItems.forEach { englishItem ->
                val vietnameseItem = vietnameseItems.single { it.quantity == englishItem.quantity }
                val englishPlaceholders = englishItem.placeholders.filterNot { englishItem.quantity != null && it == "1:d" }
                val vietnamesePlaceholders = vietnameseItem.placeholders.filterNot { vietnameseItem.quantity != null && it == "1:d" }
                assertEquals("placeholders for $name${englishItem.quantity?.let { "[$it]" }.orEmpty()}", englishPlaceholders, vietnamesePlaceholders)
            }
        }
    }

    /** The picker marks the language whose tag is loaded, and Android's own language settings list the same ones. */
    @Test fun eachLanguageIsMarkedAndOfferedInTheSystemSettings() {
        fun tag(directory: String) = readResources(directory).single { it.name == "app_language_tag" }.text
        val locales = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/locales_config.xml")).getElementsByTagName("locale")
        val offered = (0 until locales.length).map { (locales.item(it) as Element).getAttribute("android:name") }

        assertEquals(listOf("en", "vi"), listOf(tag("src/main/res/values"), tag("src/main/res/values-vi")))
        assertEquals(listOf("en", "vi"), offered)
    }

    private fun readResources(directoryPath: String): List<TextResource> =
        File(directoryPath).listFiles { file -> file.isFile && file.name.startsWith("strings") && file.extension == "xml" }
            ?.sortedBy(File::getName)
            ?.flatMap(::readResourceFile)
            ?: throw AssertionError("No string resources found in $directoryPath")

    private fun readResourceFile(file: File): List<TextResource> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val resources = document.documentElement
        val result = mutableListOf<TextResource>()
        for (index in 0 until resources.childNodes.length) {
            val element = resources.childNodes.item(index) as? Element ?: continue
            when (element.tagName) {
                "string" -> result += TextResource(element.getAttribute("name"), null, element.textContent)
                "plurals" -> for (itemIndex in 0 until element.childNodes.length) {
                    val item = element.childNodes.item(itemIndex) as? Element ?: continue
                    if (item.tagName == "item") result += TextResource(element.getAttribute("name"), item.getAttribute("quantity"), item.textContent)
                }
            }
        }
        return result
    }

    private companion object {
        val Placeholder = Regex("%(\\d+)\\$[^a-zA-Z%]*([a-zA-Z])")
    }
}
