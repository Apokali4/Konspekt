package ru.apokali4.konspekt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BundledChildrenHealthTest {
    @Test
    fun extractsParagraphsAndDecodesDocxEntities() {
        val xml = """<w:document><w:body><w:p><w:r><w:t>Здоровье &amp; развитие</w:t></w:r></w:p><w:p><w:r><w:t>Второй абзац</w:t></w:r></w:p></w:body></w:document>"""
        assertEquals("Здоровье & развитие\nВторой абзац", extractBundledDocxText(xml))
    }

    @Test
    fun ignoresEmptyParagraphs() {
        val xml = """<w:document><w:body><w:p><w:r><w:t></w:t></w:r></w:p><w:p><w:r><w:t>Лекция</w:t></w:r></w:p></w:body></w:document>"""
        assertEquals("Лекция", extractBundledDocxText(xml))
    }
}
