package com.example.mindnotes2

import kotlinx.coroutines.CancellationException

enum class ReminderStatus {
    NONE,
    READY,
    NEEDS_TIME;

    companion object {
        fun fromApi(value: String): ReminderStatus? = when (value) {
            "none" -> NONE
            "ready" -> READY
            "needs_time" -> NEEDS_TIME
            else -> null
        }
    }
}

data class AnalyzedNote(
    val title: String,
    val category: String,
    val priority: String = "MEDIUM",
    val formatType: String,
    val structuredContent: String,
    val hasReminder: Boolean,
    val reminderDatetime: String?,
    val reasoning: String,
    val reminderStatus: ReminderStatus = if (hasReminder && !reminderDatetime.isNullOrBlank()) {
        ReminderStatus.READY
    } else {
        ReminderStatus.NONE
    },
    val reminderDate: String? = null
)

fun noteLengthError(text: String): String? = when (text.codePointCount(0, text.length)) {
    in 0..2 -> "Введіть щонайменше 3 символи"
    in 3..2000 -> null
    else -> "Скоротіть текст до 2000 символів"
}

fun interface NoteRepository {
    suspend fun analyze(text: String, categories: List<String>): AnalyzedNote
}

fun interface BatchNoteRepository {
    suspend fun analyze(text: String, categories: List<String>): List<AnalyzedNote>
}

sealed interface AnalysisOutcome {
    data class Ready(val notes: List<AnalyzedNote>, val text: String, val local: Boolean) : AnalysisOutcome
    data class Invalid(val reason: String) : AnalysisOutcome
    object Unavailable : AnalysisOutcome
}

class AnalyzeNote(private val remote: BatchNoteRepository, private val local: NoteRepository) {
    suspend operator fun invoke(input: String, categories: List<String>): AnalysisOutcome {
        val text = input.trim()
        noteLengthError(text)?.let { return AnalysisOutcome.Invalid(it) }
        return try {
            val notes = remote.analyze(text, categories)
            require(notes.isNotEmpty())
            AnalysisOutcome.Ready(notes, text, local = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            try {
                AnalysisOutcome.Ready(listOf(local.analyze(text, categories)), text, local = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AnalysisOutcome.Unavailable
            }
        }
    }
}
