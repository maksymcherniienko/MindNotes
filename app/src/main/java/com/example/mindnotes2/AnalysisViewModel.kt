package com.example.mindnotes2

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

data class NoteDraft(val id: Long, val note: AnalyzedNote, val storedId: Long? = null)

sealed class UiState {
    object Idle : UiState()
    object Loading : UiState()
    data class Success(
        val drafts: List<NoteDraft>,
        val rawText: String,
        val batchId: Long = drafts.first().id,
        val selectedDraftId: Long = batchId,
        val showSwipeHint: Boolean = drafts.size > 1
    ) : UiState()
    data class Error(val message: String, val canRetry: Boolean = false) : UiState()
}

class AnalysisViewModel : ViewModel {
    private val analyze: AnalyzeNote

    constructor(analyze: AnalyzeNote) : super() {
        this.analyze = analyze
    }

    internal constructor(analyze: AnalyzeNote, scope: CoroutineScope) : super(scope) {
        this.analyze = analyze
    }

    private var activeAnalysis: Job? = null
    private var nextDraftId = 0L
    var state by mutableStateOf<UiState>(UiState.Idle)
        private set
    private val notifications = Channel<String>(Channel.BUFFERED)
    val messages = notifications.receiveAsFlow()
    private var retryRequest: Pair<String, List<String>>? = null

    fun submit(text: String, categories: List<String>) {
        if (state is UiState.Loading) return
        retryRequest = null
        state = UiState.Loading
        activeAnalysis = viewModelScope.launch {
            val result = analyze(text, categories)
            ensureActive()
            when (result) {
                is AnalysisOutcome.Invalid -> showInputError(result.reason)
                AnalysisOutcome.Unavailable -> {
                    retryRequest = text to categories
                    state = UiState.Error("Не вдалося опрацювати нотатку", canRetry = true)
                }
                is AnalysisOutcome.Ready -> {
                    val drafts = result.notes.map { NoteDraft(nextDraftId++, it) }
                    state = UiState.Success(drafts, result.text)
                    val message = if (result.local) "Сервер недоступний — нотатку оброблено локально"
                        else if (drafts.size == 1) "Нотатку успішно опрацьовано бекендом!"
                        else "Аналіз завершено. Чернеток: ${drafts.size}"
                    notifications.send(message)
                }
            }
        }
    }

    fun cancelAnalysis() {
        if (state !is UiState.Loading) return
        activeAnalysis?.cancel()
        activeAnalysis = null
        reset()
        notifications.trySend("Аналіз скасовано")
    }

    fun showQueuedDrafts(notes: List<Pair<Long, AnalyzedNote>>, rawText: String) {
        require(notes.isNotEmpty())
        val drafts = notes.map { (storedId, note) -> NoteDraft(nextDraftId++, note, storedId) }
        retryRequest = null
        state = UiState.Success(drafts, rawText)
    }

    fun updatePreview(draftId: Long, note: AnalyzedNote) {
        val preview = state as? UiState.Success ?: return
        state = preview.copy(drafts = preview.drafts.map {
            if (it.id == draftId) it.copy(note = note) else it
        })
    }

    fun selectDraft(draftId: Long) {
        val preview = state as? UiState.Success ?: return
        if (draftId != preview.selectedDraftId && preview.drafts.any { it.id == draftId }) {
            state = preview.copy(selectedDraftId = draftId, showSwipeHint = false)
        }
    }

    fun removeSavedDraft(draftId: Long) {
        val preview = state as? UiState.Success ?: return
        val index = preview.drafts.indexOfFirst { it.id == draftId }
        if (index < 0) return
        val drafts = preview.drafts.filterNot { it.id == draftId }
        if (drafts.isEmpty()) {
            reset()
            return
        }
        val selectedDraftId = if (preview.selectedDraftId == draftId) {
            drafts[index.coerceAtMost(drafts.lastIndex)].id
        } else {
            preview.selectedDraftId
        }
        state = preview.copy(drafts = drafts, selectedDraftId = selectedDraftId)
    }

    fun retry() {
        retryRequest?.let { (text, categories) -> submit(text, categories) }
    }

    fun reset() {
        retryRequest = null
        state = UiState.Idle
    }

    fun showInputError(message: String) {
        retryRequest = null
        state = UiState.Error(message)
    }
}
