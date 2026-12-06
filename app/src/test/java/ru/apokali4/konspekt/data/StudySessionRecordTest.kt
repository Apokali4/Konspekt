package ru.apokali4.konspekt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class StudySessionRecordTest {
    @Test
    fun completedSessionKeepsScoreAndDuration() {
        val record = createStudySessionRecord(
            materialId = "material-1",
            mode = "test",
            total = 20,
            correct = 17,
            durationSeconds = 95
        )

        assertEquals("material-1", record.materialId)
        assertEquals("test", record.mode)
        assertEquals(20, record.total)
        assertEquals(17, record.correct)
        assertEquals(95, record.durationSeconds)
    }

    @Test
    fun scoreIsClampedToValidRange() {
        assertEquals(0, createStudySessionRecord("m", "test", 10, -2, 0).correct)
        assertEquals(10, createStudySessionRecord("m", "test", 10, 12, 0).correct)
    }

    @Test(expected = IllegalArgumentException::class)
    fun negativeDurationIsRejected() {
        createStudySessionRecord("m", "test", 10, 5, -1)
    }
}
