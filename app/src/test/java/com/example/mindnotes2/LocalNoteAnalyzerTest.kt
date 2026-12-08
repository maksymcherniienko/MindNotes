package com.example.mindnotes2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class LocalNoteAnalyzerTest {
    private val refNow = LocalDateTime.of(2026, 12, 8, 14, 30)

    @Test fun explicitTimesAndDurationsProduceReadyReminders() {
        val cases = listOf(
            "Нагадай завтра о 15:30 здати звіт" to "2026-12-09 15:30",
            "Через 30 хвилин випити воду" to "2026-12-08 15:00",
            "Сьогодні о 19:00 подзвонити мамі" to "2026-12-08 19:00",
            "Нагадай у п'ятницю о 10:00 здати курсову" to "2026-12-11 10:00"
        )
        for ((text, expectedDt) in cases) {
            val result = LocalNoteAnalyzer.analyze(text, referenceNow = refNow)
            assertEquals(text, ReminderStatus.READY, result.reminderStatus)
            assertTrue(text, result.hasReminder)
            assertEquals(text, expectedDt, result.reminderDatetime)
            assertNull(text, result.reminderDate)
        }
    }

    @Test fun dateOnlyReminderRequestsProduceNeedsTimeWithoutDefaultHour() {
        val cases = listOf(
            "Нагадай завтра здати звіт" to "2026-12-09",
            "Нагадати післязавтра оплатити інтернет" to "2026-12-10",
            "Постав нагадування на п'ятницю купити подарунок" to "2026-12-11",
            "Нагадай 15.12 записатися до лікаря" to "2026-12-15"
        )
        for ((text, expectedDate) in cases) {
            val result = LocalNoteAnalyzer.analyze(text, referenceNow = refNow)
            assertEquals(text, ReminderStatus.NEEDS_TIME, result.reminderStatus)
            assertFalse(text, result.hasReminder)
            assertNull(text, result.reminderDatetime)
            assertEquals(text, expectedDate, result.reminderDate)
        }
    }

    @Test fun ordinaryNotesWithDatesProduceNoReminder() {
        val cases = listOf(
            "Завтра вихідний",
            "Сьогодні гарна погода для прогулянки",
            "У п'ятницю був складний день на роботі",
            "15.12 день народження у друга, треба обрати подарунок"
        )
        for (text in cases) {
            val result = LocalNoteAnalyzer.analyze(text, referenceNow = refNow)
            assertEquals(text, ReminderStatus.NONE, result.reminderStatus)
            assertFalse(text, result.hasReminder)
            assertNull(text, result.reminderDatetime)
            assertNull(text, result.reminderDate)
        }
    }

    @Test fun missingOrConflictingDatesProduceNoReminder() {
        val noDate = LocalNoteAnalyzer.analyze("Нагадай здати звіт", referenceNow = refNow)
        assertEquals(ReminderStatus.NONE, noDate.reminderStatus)
        assertFalse(noDate.hasReminder)

        val conflicting = LocalNoteAnalyzer.analyze("Нагадай завтра або післязавтра здати звіт", referenceNow = refNow)
        assertEquals(ReminderStatus.NONE, conflicting.reminderStatus)
        assertFalse(conflicting.hasReminder)

        val pastTime = LocalNoteAnalyzer.analyze("Нагадай сьогодні о 10:00 здати звіт", referenceNow = refNow)
        assertEquals(ReminderStatus.NONE, pastTime.reminderStatus)
        assertFalse(pastTime.hasReminder)
    }
}
