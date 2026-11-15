package com.example.mindnotes2

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mindnotes2.data.local.AppDatabase
import com.example.mindnotes2.data.local.NoteEntity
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

// Стани інтерфейсу за вимогами методички
sealed class UiState {
    object Idle : UiState()
    object Loading : UiState()
    data class Success(val data: NoteResponse) : UiState()
    data class Error(val message: String) : UiState()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MindNotes2Theme(darkTheme = false) {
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

    fun sendRequest() {
        val trimmed = inputText.trim()
        if (trimmed.length < 3) {
            uiState = UiState.Error("Введіть щонайменше 3 символи")
            return
        }

        uiState = UiState.Loading
        scope.launch {
            try {
                val result = callBackendApi(trimmed)
                uiState = UiState.Success(result)
            } catch (e: Exception) {
                // Замість технічного e.localizedMessage виводимо зрозумілий текст
                uiState = UiState.Error(getReadableErrorMessage(e))
            }
        }
    }

    fun saveNote(data: NoteResponse) {
        scope.launch(Dispatchers.IO) {
            val entity = NoteEntity(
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
            snackbarHostState.showSnackbar("Нотатку збережено локально на пристрій!")
        }
    }

    fun deleteNote(note: NoteEntity) {
        scope.launch(Dispatchers.IO) {
            database.noteDao().delete(note)
            // Якщо видалена нотатка зараз відкрита — повернутись до списку
            if (selectedNote?.id == note.id) {
                selectedNote = null
            }
            snackbarHostState.showSnackbar("Нотатку видалено")
        }
    }

    fun updateNote(note: NoteEntity) {
        scope.launch(Dispatchers.IO) {
            database.noteDao().update(note)
            // Оновлюємо selectedNote щоб відобразити зміни
            selectedNote = note
            snackbarHostState.showSnackbar("Нотатку оновлено")
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        if (selectedNote != null) {
            // Детальний перегляд нотатки
            // Шукаємо актуальну версію нотатки зі списку (може бути оновлена через Flow)
            val currentNote = savedNotes.find { it.id == selectedNote!!.id } ?: selectedNote!!
            NoteDetailScreen(
                note = currentNote,
                onBack = { selectedNote = null },
                onDelete = { deleteNote(it) },
                onUpdate = { updateNote(it) },
                modifier = Modifier.padding(paddingValues)
            )
        } else {
            // Головний екран зі списком
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Text("MindNotes", fontSize = 22.sp, fontWeight = FontWeight.Bold)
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
                    Button(
                        onClick = { sendRequest() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = uiState !is UiState.Loading
                    ) {
                        Text("Зберегти...")
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    when (val state = uiState) {
                        is UiState.Idle -> {
                            Text("Введіть текст та натисніть кнопку для аналізу", color = Color.Gray)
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
                                    Text(state.data.structuredContent, fontWeight = FontWeight.Medium)
                                    if (state.data.hasReminder && state.data.reminderDatetime != null) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text("⏰ Нагадування: ${state.data.reminderDatetime}", color = Color(0xFFD32F2F))
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("💡 Пояснення AI: ${state.data.reasoning}", fontSize = 12.sp, color = Color.DarkGray)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = { saveNote(state.data) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("💾 Зберегти нотатку")
                                    }
                                }
                            }
                        }
                        is UiState.Error -> {
                            Text(state.message, color = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(onClick = { sendRequest() }) {
                                Text("Повторити спробу")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("📁 Збережені нотатки (${savedNotes.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (savedNotes.isEmpty()) {
                    item {
                        Text("Збережених нотаток ще немає.", color = Color.Gray, fontSize = 14.sp)
                    }
                } else {
                    items(savedNotes, key = { it.id }) { note ->
                        NotePreviewCard(
                            note = note,
                            onClick = { selectedNote = note }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Картка попереднього перегляду нотатки у списку.
 * Показує: заголовок, preview тексту (макс. 2 рядки), категорію, пріоритет та дату збереження.
 */
@Composable
fun NotePreviewCard(
    note: NoteEntity,
    onClick: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
    val formattedDate = remember(note.createdAt) { dateFormat.format(Date(note.createdAt)) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() },
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = note.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val (badgeText, badgeColor) = when (note.priority) {
                    "HIGH" -> "⚡ Високий" to Color(0xFFD32F2F)
                    "LOW" -> "☕ Низький" to Color(0xFF388E3C)
                    else -> "📌 Середній" to Color(0xFFF57C00)
                }
                Text(badgeText, color = badgeColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Spacer(modifier = Modifier.height(4.dp))
            // Попередній перегляд тексту — обмежений 2 рядками
            Text(
                text = note.structuredContent,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = Color.DarkGray
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🏷 ${note.category}", color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp)
                Text("🕐 $formattedDate", color = Color.Gray, fontSize = 11.sp)
            }
        }
    }
}

/**
 * Екран детального перегляду нотатки.
 * Містить: повний текст, кнопку видалення, кнопку редагування (олівець),
 * режим редагування з можливістю зберегти зміни.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteDetailScreen(
    note: NoteEntity,
    onBack: () -> Unit,
    onDelete: (NoteEntity) -> Unit,
    onUpdate: (NoteEntity) -> Unit,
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
        // Верхня панель з кнопками навігації та дій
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
            Row {
                // Кнопка редагування (олівець)
                IconButton(onClick = {
                    if (isEditing) {
                        // Скасувати редагування — відновити оригінальний текст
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
                // Кнопка видалення
                IconButton(onClick = { onDelete(note) }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Видалити нотатку",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Заголовок
        Text(
            text = note.title,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp
        )
        Spacer(modifier = Modifier.height(8.dp))

        // Категорія та пріоритет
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

        // Дата збереження
        Text("🕐 Збережено: $formattedDate", color = Color.Gray, fontSize = 12.sp)

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(12.dp))

        // Вміст нотатки: текст або поле редагування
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
            Text(
                text = note.structuredContent,
                fontSize = 16.sp,
                modifier = Modifier.weight(1f)
            )
        }

        // Нагадування
        if (note.hasReminder && note.reminderDatetime != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text("⏰ Нагадування: ${note.reminderDatetime}", color = Color(0xFFD32F2F), fontSize = 14.sp)
        }

        // Пояснення AI
        Spacer(modifier = Modifier.height(8.dp))
        Text("💡 Пояснення AI: ${note.reasoning}", fontSize = 12.sp, color = Color.DarkGray)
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
    // 10.0.2.2 — адреса localhost для Android Emulator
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
