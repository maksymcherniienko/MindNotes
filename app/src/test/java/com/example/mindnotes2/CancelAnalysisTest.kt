package com.example.mindnotes2

import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class CancelAnalysisTest {
    @Test fun lateResponseCannotReplaceTheNextPreview() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val result = AnalyzedNote("Нотатка", "Дім", "MEDIUM", "TEXT", "Текст", false, null, "")
            lateinit var firstRequest: Continuation<List<AnalyzedNote>>
            val remote = BatchNoteRepository { text, _ ->
                if (text == "П’ятниця") suspendCoroutine { firstRequest = it }
                else listOf(result.copy(title = text))
            }
            val local = NoteRepository { _, _ -> throw AssertionError("Зайвий локальний аналіз") }
            val model = AnalysisViewModel(AnalyzeNote(remote, local), scope)
            model.submit("П’ятниця", emptyList())
            assertEquals(UiState.Loading, model.state)
            model.cancelAnalysis()
            assertEquals(UiState.Idle, model.state)
            assertEquals("Аналіз скасовано", model.messages.first())

            model.submit("Субота", emptyList())
            val expected = UiState.Success(listOf(NoteDraft(0L, result.copy(title = "Субота"))), "Субота")
            assertEquals(expected, model.state)
            firstRequest.resume(listOf(result))
            assertEquals(expected, model.state)
            model.cancelAnalysis()
            assertEquals(expected, model.state)
        } finally {
            scope.cancel()
        }
    }
}
