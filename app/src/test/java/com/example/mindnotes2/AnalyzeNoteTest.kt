package com.example.mindnotes2

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AnalyzeNoteTest {
    private val note = AnalyzedNote("Покупки", "Дім", "MEDIUM", "TEXT", "Хліб", false, null, "")
    private val unexpected = NoteRepository { _, _ -> throw AssertionError("Зайвий виклик") }
    private val offline = NoteRepository { _, _ -> throw java.io.IOException("Offline") }
    private val unexpectedRemote = BatchNoteRepository { _, _ -> throw AssertionError("Зайвий виклик") }
    private val offlineRemote = BatchNoteRepository { _, _ -> throw java.io.IOException("Offline") }

    @Test fun invalidInputSkipsBothRepositories() = runBlocking {
        val analyze = AnalyzeNote(unexpectedRemote, unexpected)
        for (input in listOf("   ", " 😀😃 ", "а".repeat(2001))) {
            assertTrue(analyze(input, emptyList()) is AnalysisOutcome.Invalid)
        }
    }

    @Test fun remoteGetsTrimmedTextAndCustomCategories() = runBlocking {
        val categories = listOf("Дім")
        val remote = BatchNoteRepository { text, received ->
            assertEquals("Хліб", text)
            assertEquals(categories, received)
            listOf(note)
        }
        assertEquals(AnalysisOutcome.Ready(listOf(note), "Хліб", false),
            AnalyzeNote(remote, unexpected)("  Хліб  ", categories))
    }

    @Test fun maximumUnicodeLengthIsAccepted() = runBlocking {
        val text = "😀".repeat(2000)
        val analyze = AnalyzeNote(BatchNoteRepository { _, _ -> listOf(note) }, unexpected)
        assertTrue(analyze(text, emptyList()) is AnalysisOutcome.Ready)
    }

    @Test fun remoteFailureUsesLocalResult() = runBlocking {
        val local = NoteRepository { text, categories ->
            assertEquals("Хліб", text)
            assertEquals(listOf("Дім"), categories)
            note
        }
        assertEquals(AnalysisOutcome.Ready(listOf(note), "Хліб", true),
            AnalyzeNote(offlineRemote, local)("Хліб", listOf("Дім")))
    }

    @Test fun bothFailuresGiveControlledError() = runBlocking {
        assertEquals(AnalysisOutcome.Unavailable, AnalyzeNote(offlineRemote, offline)("Хліб", emptyList()))
    }

    @Test fun coroutineCancellationSkipsFallback() = runBlocking {
        val interrupted = BatchNoteRepository { _, _ -> throw CancellationException("Scope closed") }
        try {
            AnalyzeNote(interrupted, unexpected)("Хліб", emptyList())
            fail("Очікувалося завершення корутини")
        } catch (e: CancellationException) {
            assertEquals("Scope closed", e.message)
        }
    }

    @Test fun needsTimeOutcomePassesThroughAnalyzeNote() = runBlocking {
        val pending = AnalyzedNote(
            title = "Здати звіт",
            category = "Робота",
            priority = "MEDIUM",
            formatType = "CHECKLIST",
            structuredContent = "- [ ] Здати звіт",
            hasReminder = false,
            reminderDatetime = null,
            reasoning = "Очікує час",
            reminderStatus = ReminderStatus.NEEDS_TIME,
            reminderDate = "2026-12-09"
        )
        val remote = BatchNoteRepository { _, _ -> listOf(pending) }
        val result = AnalyzeNote(remote, unexpected)("Нагадай завтра здати звіт", emptyList())
        assertEquals(AnalysisOutcome.Ready(listOf(pending), "Нагадай завтра здати звіт", false), result)
    }
}
