package com.example.mindnotes2

import java.time.LocalDateTime
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RemoteBatchAnalysisTest {
    private val referenceNow = LocalDateTime.of(2026, 12, 10, 12, 0)
    private val rawText = "Завтра о 15:30 зустріч. Післязавтра нагадай здати звіт."
    private val ready = """
        {
            "id": 1,
            "title": "Зустріч",
            "category": "Робота",
            "format_type": "TEXT",
            "structured_content": "Зустріч",
            "has_reminder": true,
            "reminder_status": "ready",
            "reminder_datetime": "2026-12-11 15:30",
            "reminder_date": null,
            "reasoning": "Є дата і час"
        }
    """.trimIndent()
    private val pending = """
        {
            "id": 2,
            "title": "Здати звіт",
            "category": "Робота",
            "format_type": "CHECKLIST",
            "structured_content": "- [ ] Здати звіт",
            "has_reminder": false,
            "reminder_status": "needs_time",
            "reminder_datetime": null,
            "reminder_date": "2026-12-12",
            "reasoning": "Потрібен час"
        }
    """.trimIndent()

    @Test fun parsesAllItemsInOrderWithIndependentReminders() {
        val notes = parseAnalyzeResponse("""{"items": [$ready, $pending]}""", rawText, referenceNow)

        assertEquals(listOf("Зустріч", "Здати звіт"), notes.map { it.title })
        assertEquals("Робота", notes[0].category)
        assertEquals("Є дата і час", notes[0].reasoning)
        assertEquals(ReminderStatus.READY, notes[0].reminderStatus)
        assertEquals("2026-12-11 15:30", notes[0].reminderDatetime)
        assertEquals(ReminderStatus.NEEDS_TIME, notes[1].reminderStatus)
        assertEquals("2026-12-12", notes[1].reminderDate)
        assertNull(notes[1].reminderDatetime)
    }

    @Test fun acceptsSingleItemAndLegacyRoot() {
        val batch = parseAnalyzeResponse("""{"items": [$ready]}""", rawText, referenceNow)
        assertEquals("Зустріч", batch.single().title)
        assertEquals(batch, parseAnalyzeResponse(ready, rawText, referenceNow))
    }

    @Test fun rejectsEmptyBatchAndInvalidItems() {
        assertThrows(IllegalArgumentException::class.java) {
            parseAnalyzeResponse("""{"items": []}""", rawText, referenceNow)
        }
        assertThrows(JSONException::class.java) {
            parseAnalyzeResponse("""{"items": [$ready, null]}""", rawText, referenceNow)
        }
        val missingStatus = pending.replace("\"reminder_status\": \"needs_time\",", "")
        assertThrows(IllegalArgumentException::class.java) {
            parseAnalyzeResponse("""{"items": [$ready, $missingStatus]}""", rawText, referenceNow)
        }
    }
}
