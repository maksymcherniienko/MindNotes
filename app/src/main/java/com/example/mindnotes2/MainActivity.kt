package com.example.mindnotes2

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mindnotes2.data.local.AppDatabase
import com.example.mindnotes2.data.local.NoteEntity
import com.example.mindnotes2.data.local.NoteStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import com.example.mindnotes2.ui.theme.MindNotes2Theme

// Модель відповіді від нашого FastAPI бекенду
data class NoteResponse(
    val title: String,
    val category: String,
    val priority: String = "MEDIUM",
    val formatType: String,
    val structuredContent: String,
    val hasReminder: Boolean,
    val reminderDatetime: String?,
    val reasoning: String
)

// Стани інтерфейсу для форми аналізу
sealed class UiState {
    object Idle : UiState()
    object Loading : UiState()
    data class Success(val data: NoteResponse, val rawText: String) : UiState()
    data class Error(val message: String, val rawText: String = "") : UiState()
}

enum class AppTab {
    CREATE_NOTE,
    ALL_NOTES
}

fun categoryIcon(category: String): ImageVector = when (category) {
    "Навчання" -> Icons.Default.Star
    "Робота" -> Icons.Default.Home
    "Покупки" -> Icons.Default.ShoppingCart
    "Особисте" -> Icons.Default.Person
    "Плани" -> Icons.Default.DateRange
    "Здоров'я" -> Icons.Default.Favorite
    else -> Icons.Default.Info
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MindNotes2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen()
                }
            }
        }
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val database = remember { AppDatabase.getInstance(context) }
    val savedNotes by database.noteDao().getAllNotes().collectAsState(initial = emptyList())

    var inputText by remember { mutableStateOf("") }
    var uiState by remember { mutableStateOf<UiState>(UiState.Idle) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Стан для детального перегляду нотатки (null = список, non-null = деталі)
    var selectedNote by remember { mutableStateOf<NoteEntity?>(null) }
    var currentTab by remember { mutableStateOf(AppTab.CREATE_NOTE) }

    // ─── ДВОРІВНЕВИЙ ЗАХИСТ ВІД RACE CONDITION ──────────────────────────────────
    // Логічний рівень: потокобезпечний набір ID активних запитів, що виконуються зараз.
    // UI рівень спостерігає за activeSendingIds і блокує відповідні кнопки.
    val activeSendingIds = remember { mutableStateListOf<Long>() }

    /**
     * Показ снекбара без блокування корутини та з миттєвим скиданням попереднього повідомлення.
     */
    fun showAppSnackbar(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    /**
     * Відправка запиту в режимі реального часу (онлайн).
     */
    fun sendOnlineRequest() {
        val trimmed = inputText.trim()
        if (trimmed.length < 3) {
            uiState = UiState.Error("Введіть щонайменше 3 символи", trimmed)
            return
        }

        uiState = UiState.Loading
        scope.launch {
            try {
                val result = callBackendApi(trimmed)
                uiState = UiState.Success(result, trimmed)
                showAppSnackbar("Нотатку успішно опрацьовано бекендом!")
            } catch (e: Exception) {
                if (e is SocketTimeoutException) {
                    showAppSnackbar("⏳ Перевищено час очікування відповіді від сервера.")
                }
                uiState = UiState.Error(getReadableErrorMessage(e), trimmed)
            }
        }
    }

    /**
     * Сценарій 1: Зберегти запит локально в чергу (офлайн/відкладено) у статусі "Очікує".
     */
    fun saveDraftToQueue(customText: String? = null) {
        val textToSave = (customText ?: inputText).trim()
        if (textToSave.length < 3) {
            uiState = UiState.Error("Введіть щонайменше 3 символи", textToSave)
            return
        }

        scope.launch(Dispatchers.IO) {
            val pendingEntity = NoteEntity(
                rawText = textToSave,
                status = NoteStatus.PENDING,
                title = if (textToSave.length > 30) textToSave.take(30) + "..." else textToSave,
                category = "Чернетка",
                structuredContent = textToSave
            )
            database.noteDao().insert(pendingEntity)
            withContext(Dispatchers.Main) {
                if (customText == null) {
                    inputText = ""
                }
                uiState = UiState.Idle
            }
        }
    }

    /**
     * Збереження вже обробленої нотатки (з онлайн-режиму).
     */
    fun saveNote(data: NoteResponse, rawText: String) {
        scope.launch(Dispatchers.IO) {
            val entity = NoteEntity(
                rawText = rawText,
                status = NoteStatus.COMPLETED,
                title = data.title,
                category = data.category,
                priority = data.priority,
                formatType = data.formatType,
                structuredContent = data.structuredContent,
                hasReminder = data.hasReminder,
                reminderDatetime = data.reminderDatetime,
                reasoning = data.reasoning
            )
            database.noteDao().insert(entity)
            withContext(Dispatchers.Main) {
                uiState = UiState.Idle
                inputText = ""
            }
        }
    }

    /**
     * Скінченний автомат (FSM) та відправка відкладеного запиту з черги:
     * Очікує / Помилка ->  Надіслати-> Надсилається -> Успіх -> Готово
     *                                                  -> Збій -> Помилка
     */
    fun processQueueItem(note: NoteEntity) {
        // Рівень 2 захисту: перевірка логічного стану та блокування за ID
        if (note.status == NoteStatus.SENDING || activeSendingIds.contains(note.id)) {
            // Повторний або паралельний виклик блокується
            return
        }

        // Реєстрація активного запиту
        activeSendingIds.add(note.id)

        scope.launch(Dispatchers.IO) {
            try {
                // 1. Перехід у стан "Надсилається"
                val sendingNote = note.copy(status = NoteStatus.SENDING)
                database.noteDao().update(sendingNote)

                // 2. Виконання мережевого запиту до backend
                val queryText = if (note.rawText.isNotBlank()) note.rawText else note.structuredContent
                val result = callBackendApi(queryText)

                // 3. Стан "Готово": прив'язка результату та збереження в історію
                val completedNote = sendingNote.copy(
                    status = NoteStatus.COMPLETED,
                    title = result.title,
                    category = result.category,
                    priority = result.priority,
                    formatType = result.formatType,
                    structuredContent = result.structuredContent,
                    hasReminder = result.hasReminder,
                    reminderDatetime = result.reminderDatetime,
                    reasoning = result.reasoning
                )
                database.noteDao().update(completedNote)

                withContext(Dispatchers.Main) {
                    showAppSnackbar("Нотатку «${completedNote.title}» успішно опрацьовано бекендом!")
                }
            } catch (e: Exception) {
                // 4. Стан "Помилка": локальні дані не втрачаються, залишається для повтору
                val errorNote = note.copy(status = NoteStatus.ERROR)
                database.noteDao().update(errorNote)

                if (e is SocketTimeoutException) {
                    withContext(Dispatchers.Main) {
                        showAppSnackbar("⏳ Перевищено час очікування відповіді від сервера.")
                    }
                }
            } finally {
                // Звільнення блокування
                activeSendingIds.remove(note.id)
            }
        }
    }

    fun deleteNote(note: NoteEntity) {
        scope.launch(Dispatchers.IO) {
            database.noteDao().delete(note)
            if (selectedNote?.id == note.id) {
                selectedNote = null
            }
        }
    }

    fun updateNote(note: NoteEntity) {
        scope.launch(Dispatchers.IO) {
            database.noteDao().update(note)
            selectedNote = note
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (selectedNote == null) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentTab == AppTab.CREATE_NOTE,
                        onClick = { currentTab = AppTab.CREATE_NOTE },
                        icon = { Icon(Icons.Default.Add, contentDescription = "Create note") },
                        label = { Text("Create note") }
                    )
                    NavigationBarItem(
                        selected = currentTab == AppTab.ALL_NOTES,
                        onClick = { currentTab = AppTab.ALL_NOTES },
                        icon = { Icon(Icons.Default.List, contentDescription = "All notes") },
                        label = { Text("All notes") }
                    )
                }
            }
        }
    ) { paddingValues ->
        if (selectedNote != null) {
            val currentNote = savedNotes.find { it.id == selectedNote!!.id } ?: selectedNote!!
            NoteDetailScreen(
                note = currentNote,
                isSending = activeSendingIds.contains(currentNote.id),
                onBack = { selectedNote = null },
                onDelete = { deleteNote(it) },
                onUpdate = { updateNote(it) },
                onSend = { processQueueItem(it) },
                modifier = Modifier.padding(paddingValues)
            )
        } else if (currentTab == AppTab.ALL_NOTES) {
            AllNotesScreen(
                notes = savedNotes,
                onNoteClick = { selectedNote = it },
                modifier = Modifier.padding(paddingValues)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Text("MindNotes", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        label = { Text("Введіть сиру думку чи плани...") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 5
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // Дві кнопки: онлайн-аналіз або відкладене збереження в чергу
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { sendOnlineRequest() },
                            modifier = Modifier.weight(1f),
                            enabled = uiState !is UiState.Loading
                        ) {
                            Text("Аналізувати...")
                        }
                        OutlinedButton(
                            onClick = { saveDraftToQueue() },
                            modifier = Modifier.weight(1f),
                            enabled = uiState !is UiState.Loading && inputText.trim().isNotBlank()
                        ) {
                            Text("⏳ В чергу (офлайн)")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    when (val state = uiState) {
                        is UiState.Idle -> {
                            Text(
                                "Введіть текст та натисніть «Аналізувати» або збережіть в чергу для відкладеної відправки.",
                                color = Color.Gray,
                                fontSize = 13.sp
                            )
                        }
                        is UiState.Loading -> {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Бекенд обробляє запит через Gemini...")
                        }
                        is UiState.Success -> {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "📌 Заголовок: ${state.data.title}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { uiState = UiState.Idle }) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Закрити"
                                            )
                                        }
                                    }
                                    Text("🏷 Категорія: ${state.data.category}", color = MaterialTheme.colorScheme.primary)
                                    val (priorityLabel, priorityColor) = when (state.data.priority) {
                                        "HIGH" -> "⚡ Високий" to Color(0xFFD32F2F)
                                        "LOW" -> "☕ Низький" to Color(0xFF388E3C)
                                        else -> "📌 Середній" to Color(0xFFF57C00)
                                    }
                                    Text("⚡ Пріоритет: $priorityLabel", color = priorityColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("📝 Структурований текст:")
                                    FormattedNoteContent(
                                        content = state.data.structuredContent,
                                        formatType = state.data.formatType,
                                        onContentChange = { updated ->
                                            uiState = state.copy(
                                                data = state.data.copy(structuredContent = updated)
                                            )
                                        }
                                    )
                                    if (state.data.hasReminder && state.data.reminderDatetime != null) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text("⏰ Нагадування: ${state.data.reminderDatetime}", color = Color(0xFFD32F2F))
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("💡 Пояснення AI: ${state.data.reasoning}", fontSize = 12.sp, color = Color.DarkGray)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = { saveNote(state.data, state.rawText) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("💾 Зберегти нотатку")
                                    }
                                }
                            }
                        }
                        is UiState.Error -> {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(
                                        text = state.message,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { sendOnlineRequest() },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Повторити")
                                        }
                                        if (state.rawText.isNotBlank()) {
                                            Button(
                                                onClick = { saveDraftToQueue(state.rawText) },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Зберегти в чергу")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AllNotesScreen(
    notes: List<NoteEntity>,
    onNoteClick: (NoteEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val baseCategories = listOf("Усі", "Навчання", "Робота", "Покупки", "Особисте", "Плани", "Здоров'я")
    val hasUncategorized = remember(notes) { notes.any { it.category == "Без категорії" } }
    val categories = remember(hasUncategorized) {
        if (hasUncategorized) baseCategories + "Без категорії" else baseCategories
    }
    var selectedCategory by remember { mutableStateOf("Усі") }

    val filteredNotes = remember(notes, selectedCategory) {
        val list = if (selectedCategory == "Усі") notes else notes.filter { it.category == selectedCategory }
        list.sortedByDescending { it.createdAt }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(categories) { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { selectedCategory = category },
                    label = { Text(category) }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (filteredNotes.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("Записів ще немає.", color = Color.Gray, fontSize = 14.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                gridItems(filteredNotes, key = { it.id }) { note ->
                    NoteGridCard(
                        note = note,
                        onClick = { onNoteClick(note) }
                    )
                }
            }
        }
    }
}

@Composable
fun NoteGridCard(
    note: NoteEntity,
    onClick: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
    val formattedDate = remember(note.createdAt) { dateFormat.format(Date(note.createdAt)) }
    val bodyText = note.structuredContent
        .ifBlank { note.rawText }
        .replace("- [ ] ", "☐ ")
        .replace("- [x] ", "☑ ")
        .replace("- [X] ", "☑ ")

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = note.title.ifBlank { "Без заголовка" },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = categoryIcon(note.category),
                    contentDescription = note.category,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.weight(1f))

            if (note.hasReminder && note.reminderDatetime != null) {
                Text(
                    text = "⏰ Нагадування: ${note.reminderDatetime}",
                    color = Color(0xFFD32F2F),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = formattedDate,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Картка запису в черзі/історії з відображенням станів FSM:
 * - Очікує (pending): кнопка «Надіслати» активна
 * - Надсилається (sending): спінер, текст «Надсилається...», кнопка disabled (захист від double-click)
 * - Готово (completed): клікабельна картка для відкриття повного вигляду
 * - Помилка (error): кнопка «Повторити» активна для ручної відправки
 */
@Composable
fun NoteQueueCard(
    note: NoteEntity,
    isSending: Boolean,
    onClick: () -> Unit,
    onSend: () -> Unit,
    onDelete: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
    val formattedDate = remember(note.createdAt) { dateFormat.format(Date(note.createdAt)) }

    val isPending = note.status == NoteStatus.PENDING
    val isError = note.status == NoteStatus.ERROR
    val isCompleted = note.status == NoteStatus.COMPLETED

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable(enabled = isCompleted) { onClick() },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Верхній рядок: назва + статус + кнопка видалення
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (note.title.isNotBlank()) note.title else note.rawText.take(30),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Бейдж статусу FSM
                StatusBadge(status = note.status, isSending = isSending)

                IconButton(
                    onClick = onDelete,
                    enabled = !isSending
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Видалити",
                        tint = if (isSending) Color.Gray else MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Попередній перегляд тексту (максимум 2 рядки згідно з попередньою вимогою)
            val previewText = when {
                note.structuredContent.isNotBlank() -> note.structuredContent
                note.rawText.isNotBlank() -> note.rawText
                else -> ""
            }
            Text(
                text = previewText,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = Color.DarkGray
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Нижній рядок: категорія/пріоритет/дата та кнопка дії FSM
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    if (isCompleted) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("🏷 ${note.category}", color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp)
                            val (badgeText, badgeColor) = when (note.priority) {
                                "HIGH" -> "⚡ Високий" to Color(0xFFD32F2F)
                                "LOW" -> "☕ Низький" to Color(0xFF388E3C)
                                else -> "📌 Середній" to Color(0xFFF57C00)
                            }
                            Text(badgeText, color = badgeColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    Text("🕐 $formattedDate", color = Color.Gray, fontSize = 11.sp)
                }

                // Кнопки управління відправкою для станів Очікує / Надсилається / Помилка
                if (!isCompleted) {
                    when {
                        isSending -> {
                            // Рівень 1 захисту від Race Condition: disabled + спінер
                            Button(
                                onClick = {},
                                enabled = false,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Надсилається...", fontSize = 12.sp)
                            }
                        }
                        isPending -> {
                            // Стан "Очікує": активна кнопка «Надіслати»
                            Button(
                                onClick = onSend,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Надіслати",
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Надіслати", fontSize = 12.sp)
                            }
                        }
                        isError -> {
                            // Стан "Помилка": активна кнопка «Повторити»
                            OutlinedButton(
                                onClick = onSend,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Повторити",
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Повторити", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Відображення кольорового бейджа статусу FSM.
 */
@Composable
fun StatusBadge(status: String, isSending: Boolean) {
    val displayStatus = if (isSending) NoteStatus.SENDING else status
    if (displayStatus == NoteStatus.COMPLETED) return

    val (label, bg, fg) = when (displayStatus) {
        NoteStatus.PENDING -> Triple("⏳ Очікує", Color(0xFFFFF3E0), Color(0xFFE65100))
        NoteStatus.SENDING -> Triple("🔄 Надсилається", Color(0xFFE3F2FD), Color(0xFF0D47A1))
        NoteStatus.ERROR -> Triple("❌ Помилка", Color(0xFFFFEBEE), Color(0xFFC62828))
        else -> return
    }

    Surface(
        color = bg,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

/**
 * Екран детального перегляду нотатки.
 */
@Composable
fun NoteDetailScreen(
    note: NoteEntity,
    isSending: Boolean,
    onBack: () -> Unit,
    onDelete: (NoteEntity) -> Unit,
    onUpdate: (NoteEntity) -> Unit,
    onSend: (NoteEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var isEditing by remember { mutableStateOf(false) }
    var editedContent by remember(note.structuredContent) { mutableStateOf(note.structuredContent) }

    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
    val formattedDate = remember(note.createdAt) { dateFormat.format(Date(note.createdAt)) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Назад"
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(status = note.status, isSending = isSending)

                if (note.status == NoteStatus.COMPLETED) {
                    IconButton(onClick = {
                        if (isEditing) {
                            editedContent = note.structuredContent
                        }
                        isEditing = !isEditing
                    }) {
                        Icon(
                            imageVector = if (isEditing) Icons.Default.Close else Icons.Default.Edit,
                            contentDescription = if (isEditing) "Скасувати редагування" else "Редагувати нотатку",
                            tint = if (isEditing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                }

                IconButton(
                    onClick = { onDelete(note) },
                    enabled = !isSending
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Видалити нотатку",
                        tint = if (isSending) Color.Gray else MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = if (note.title.isNotBlank()) note.title else "Чернетка запиту",
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (note.category.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🏷 ${note.category}", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
                val (priorityLabel, priorityColor) = when (note.priority) {
                    "HIGH" -> "⚡ Високий" to Color(0xFFD32F2F)
                    "LOW" -> "☕ Низький" to Color(0xFF388E3C)
                    else -> "📌 Середній" to Color(0xFFF57C00)
                }
                Text(priorityLabel, color = priorityColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        Text("🕐 Створено: $formattedDate", color = Color.Gray, fontSize = 12.sp)

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(12.dp))

        if (isEditing) {
            OutlinedTextField(
                value = editedContent,
                onValueChange = { editedContent = it },
                label = { Text("Редагувати текст нотатки") },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                minLines = 5
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    val updatedNote = note.copy(structuredContent = editedContent)
                    onUpdate(updatedNote)
                    isEditing = false
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("💾 Зберегти зміни")
            }
        } else {
            Column(modifier = Modifier.weight(1f)) {
                if (note.rawText.isNotBlank() && note.status != NoteStatus.COMPLETED) {
                    Text("Вхідний запит:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(note.rawText, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                if (note.structuredContent.isNotBlank()) {
                    FormattedNoteContent(
                        content = note.structuredContent,
                        formatType = note.formatType,
                        onContentChange = { updated ->
                            onUpdate(note.copy(structuredContent = updated))
                        }
                    )
                }
            }
        }

        if (note.hasReminder && note.reminderDatetime != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("⏰ Нагадування: ${note.reminderDatetime}", color = Color(0xFFD32F2F), fontSize = 14.sp)
        }

        if (note.reasoning.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("💡 Пояснення AI: ${note.reasoning}", fontSize = 12.sp, color = Color.DarkGray)
        }

        if (note.status != NoteStatus.COMPLETED) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { onSend(note) },
                enabled = !isSending,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Надсилається...")
                } else {
                    Text(if (note.status == NoteStatus.ERROR) "Повторити відправку" else "Надіслати зараз")
                }
            }
        }
    }
}

@Composable
fun FormattedNoteContent(
    content: String,
    formatType: String,
    onContentChange: (String) -> Unit
) {
    val lines = remember(content) { content.split("\n") }
    val isChecklist = remember(content, formatType) {
        formatType == "CHECKLIST" || lines.any { it.startsWith("- [ ] ") || it.startsWith("- [x] ") || it.startsWith("- [X] ") }
    }

    if (!isChecklist) {
        Text(content, fontSize = 16.sp)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEachIndexed { index, line ->
            val isChecked = line.startsWith("- [x] ") || line.startsWith("- [X] ")
            val isUncheckedCheckbox = line.startsWith("- [ ] ")
            val isPlainListItem = formatType == "CHECKLIST" && (line.startsWith("- ") || line.startsWith("* ")) && !isChecked && !isUncheckedCheckbox

            if (isChecked || isUncheckedCheckbox || isPlainListItem) {
                val itemText = when {
                    isChecked || isUncheckedCheckbox -> line.substring(6)
                    else -> line.substring(2)
                }
                val toggleLine = {
                    val updatedLines = lines.toMutableList()
                    updatedLines[index] = if (isChecked) "- [ ] $itemText" else "- [x] $itemText"
                    onContentChange(updatedLines.joinToString("\n"))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toggleLine() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = isChecked,
                        onCheckedChange = { toggleLine() }
                    )
                    Text(
                        text = itemText,
                        fontSize = 16.sp,
                        textDecoration = if (isChecked) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (isChecked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Text(line, fontSize = 16.sp)
            }
        }
    }
}

fun getReadableErrorMessage(e: Throwable): String {
    return when (e) {
        is ConnectException ->
            "🔌 Сервер недоступний. Переконайтеся, що бекенд запущено на комп'ютері."
        is SocketTimeoutException ->
            "⏳ Час очікування вичерпано. Сервер або ШІ відповідають занадто довго. Спробуйте ще раз."
        is UnknownHostException ->
            "📡 Немає підключення до мережі. Перевірте з'єднання."
        else -> {
            val msg = e.message ?: ""
            when {
                msg.contains("422") ->
                    "Текст нотатки занадто короткий або некоректний. Напишіть детальніше."
                msg.contains("500") ->
                    "Тимчасовий збій обробки штучним інтелектом. Спробуйте перефразувати запит."
                else ->
                    "Не вдалося отримати відповідь. Будь ласка, спробуйте ще раз."
            }
        }
    }
}

// Функція виклику бекенду
suspend fun callBackendApi(rawText: String): NoteResponse = withContext(Dispatchers.IO) {
    val url = URL("http://127.0.0.1:8000/api/v1/notes/analyze")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        connectTimeout = 5000
        readTimeout = 15000
        doOutput = true
    }

    val body = JSONObject().apply { put("text", rawText) }
    OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }

    val code = conn.responseCode
    if (code == HttpURLConnection.HTTP_OK) {
        val responseStr = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
        val json = JSONObject(responseStr)

        return@withContext NoteResponse(
            title = json.getString("title"),
            category = json.getString("category"),
            priority = json.optString("priority", "MEDIUM"),
            formatType = json.getString("format_type"),
            structuredContent = json.getString("structured_content"),
            hasReminder = json.getBoolean("has_reminder"),
            reminderDatetime = if (json.isNull("reminder_datetime")) null else json.getString("reminder_datetime"),
            reasoning = json.getString("reasoning")
        )
    } else {
        throw Exception("Код сервера: $code")
    }
}
