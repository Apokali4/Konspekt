package ru.apokali4.konspekt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import ru.apokali4.konspekt.data.studyEntryId

class StudyEntryIdTest {
    @Test
    fun duplicateNumbersReceiveDifferentStableIds() {
        val first = studyEntryId("questions", "7", 0)
        val second = studyEntryId("questions", "7", 1)

        assertNotEquals(first, second)
        assertEquals(first, studyEntryId("questions", "7", 0))
    }

    @Test
    fun blankNumbersReceiveDifferentIdsByPosition() {
        val first = studyEntryId("practice", "", 0)
        val second = studyEntryId("practice", "", 1)

        assertNotEquals(first, second)
    }

    @Test
    fun differentSectionsHaveDifferentIds() {
        assertNotEquals(
            studyEntryId("questions", "1", 0),
            studyEntryId("practice", "1", 0)
        )
    }
}
