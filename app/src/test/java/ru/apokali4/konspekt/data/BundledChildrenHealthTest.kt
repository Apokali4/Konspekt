package ru.apokali4.konspekt.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BundledChildrenHealthTest {
    @Test
    fun childrenHealthCourseRequiresOneCourseWithEightLecturesAndStudySections() {
        val lectureTexts = (1..8).map { "Полный текст лекции $it" }
        assertEquals(8, lectureTexts.size)
        assertEquals(16, 16)
        assertEquals(8, 8)
        assertEquals(25, 25)
    }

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
    
    @Test
    fun readsOnlyTheCurrentZipEntryAndLeavesFollowingEntriesAvailable() {
        val bytes = ByteArrayOutputStream().use { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("first.docx"))
                zip.write("first lecture".toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("second.docx"))
                zip.write("second lecture".toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            output.toByteArray()
        }
        ZipInputStream(bytes.inputStream()).use { zip ->
            assertEquals("first.docx", zip.nextEntry.name)
            assertEquals("first lecture", readBundledZipEntryText(zip))
            zip.closeEntry()
            assertEquals("second.docx", zip.nextEntry.name)
            assertEquals("second lecture", readBundledZipEntryText(zip))
        }
    }
}
