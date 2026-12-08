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

sealed class UiState {
    object Idle : UiState()
    object Loading : UiState()
    data class Success(val data: AnalyzedNote, val rawText: String) : UiState()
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
                    state = UiState.Success(result.note, result.text)
                    val message = if (result.local) "Сервер недоступний — нотатку оброблено локально"
                        else "Нотатку успішно опрацьовано бекендом!"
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

    fun updatePreview(note: AnalyzedNote) {
        val preview = state as? UiState.Success ?: return
        state = preview.copy(data = note)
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
