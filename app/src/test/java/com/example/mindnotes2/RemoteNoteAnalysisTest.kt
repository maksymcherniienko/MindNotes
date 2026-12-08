package com.example.mindnotes2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RemoteNoteAnalysisTest {
    private val refNow = LocalDateTime.of(2026, 12, 8, 14, 30)

    @Test fun parsesNewContractReadyNeedsTimeAndNone() {
        val needsTimeFields = mapOf<String, Any?>(
            "title" to "Здати звіт",
            "category" to "Робота",
            "priority" to "MEDIUM",
            "format_type" to "CHECKLIST",
            "structured_content" to "- [ ] Здати звіт",
            "has_reminder" to false,
            "reminder_datetime" to null,
            "reminder_status" to "needs_time",
            "reminder_date" to "2026-12-09",
            "reasoning" to "Потрібен час"
        )
        val needsTime = parseAnalyzeFields(needsTimeFields, "Нагадай завтра здати звіт", refNow)
        assertEquals(ReminderStatus.NEEDS_TIME, needsTime.reminderStatus)
        assertEquals("2026-12-09", needsTime.reminderDate)
        assertFalse(needsTime.hasReminder)
        assertNull(needsTime.reminderDatetime)

        val readyFields = mapOf<String, Any?>(
            "title" to "Здати звіт",
            "category" to "Робота",
            "priority" to "MEDIUM",
            "format_type" to "CHECKLIST",
            "structured_content" to "- [ ] Здати звіт",
            "has_reminder" to true,
            "reminder_datetime" to "2026-12-09 15:30",
            "reminder_status" to "ready",
            "reminder_date" to null,
            "reasoning" to "Готово"
        )
        val ready = parseAnalyzeFields(readyFields, "Нагадай завтра о 15:30 здати звіт", refNow)
        assertEquals(ReminderStatus.READY, ready.reminderStatus)
        assertTrue(ready.hasReminder)
        assertEquals("2026-12-09 15:30", ready.reminderDatetime)
        assertNull(ready.reminderDate)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInconsistentNewFormatResponse() {
        val invalidFields = mapOf<String, Any?>(
            "title" to "Здати звіт",
            "category" to "Робота",
            "priority" to "MEDIUM",
            "format_type" to "TEXT",
            "structured_content" to "Здати звіт",
            "has_reminder" to true,
            "reminder_datetime" to "2026-12-09 09:00",
            "reminder_status" to "needs_time",
            "reminder_date" to "2026-12-09",
            "reasoning" to "Невалідно"
        )
        parseAnalyzeFields(invalidFields, "Нагадай завтра здати звіт", refNow)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPastReadyTimestampInNewFormat() {
        val pastFields = mapOf<String, Any?>(
            "title" to "Здати звіт",
            "category" to "Робота",
            "priority" to "MEDIUM",
            "format_type" to "TEXT",
            "structured_content" to "Здати звіт",
            "has_reminder" to true,
            "reminder_datetime" to "2026-12-08 12:00",
            "reminder_status" to "ready",
            "reminder_date" to null,
            "reasoning" to "Минулий час"
        )
        parseAnalyzeFields(pastFields, "Нагадай сьогодні о 12:00 здати звіт", refNow)
    }

    @Test fun legacyResponseWithoutStatusGuardsAgainstSilentDefaultHour() {
        val legacyWithDefaultHour = mapOf<String, Any?>(
            "title" to "Звіт по проєкту",
            "category" to "Робота",
            "priority" to "HIGH",
            "format_type" to "CHECKLIST",
            "structured_content" to "- [ ] Здати звіт",
            "has_reminder" to true,
            "reminder_datetime" to "2026-12-09 09:00",
            "reasoning" to "Legacy backend"
        )
        val parsed = parseAnalyzeFields(legacyWithDefaultHour, "Нагадай завтра здати звіт", refNow)
        assertEquals("Звіт по проєкту", parsed.title)
        assertEquals("Робота", parsed.category)
        assertEquals("HIGH", parsed.priority)
        assertEquals("- [ ] Здати звіт", parsed.structuredContent)
        assertEquals(ReminderStatus.NEEDS_TIME, parsed.reminderStatus)
        assertFalse(parsed.hasReminder)
        assertNull(parsed.reminderDatetime)
        assertEquals("2026-12-09", parsed.reminderDate)
    }

    @Test fun legacyResponseWithExplicitTimeIsAccepted() {
        val legacyReady = mapOf<String, Any?>(
            "title" to "Звіт",
            "category" to "Робота",
            "priority" to "MEDIUM",
            "format_type" to "CHECKLIST",
            "structured_content" to "- [ ] Здати звіт",
            "has_reminder" to true,
            "reminder_datetime" to "2026-12-09 15:30",
            "reasoning" to "Legacy backend"
        )
        val parsed = parseAnalyzeFields(legacyReady, "Нагадай завтра о 15:30 здати звіт", refNow)
        assertEquals(ReminderStatus.READY, parsed.reminderStatus)
        assertTrue(parsed.hasReminder)
        assertEquals("2026-12-09 15:30", parsed.reminderDatetime)
    }
}
