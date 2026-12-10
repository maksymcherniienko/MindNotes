package com.example.mindnotes2

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.core.content.ContextCompat
import com.example.mindnotes2.data.local.AppDatabase
import com.example.mindnotes2.data.local.NoteEntity
import com.example.mindnotes2.data.local.NoteStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Date
import java.util.Locale
import com.example.mindnotes2.ui.theme.MindNotes2Theme

enum class AppTab {
    CREATE_NOTE,
    ALL_NOTES
}

/** A user-created category with a chosen icon key from [CategoryIconPalette]. */
data class CustomCategory(
    val name: String,
    val iconKey: String = CategoryIconPalette.DEFAULT_ICON
)

/**
 * Fixed palette limited to icons available in material-icons-core.
 * Keys are persisted; vectors are resolved at render time.
 */
object CategoryIconPalette {
    const val DEFAULT_ICON = "Star"

    val iconKeys = listOf(
        "Star", "Favorite", "Home", "Build", "ShoppingCart", "DateRange",
        "Place", "Person", "CheckCircle", "Create", "Notifications", "Face"
    )

    fun iconFor(key: String): ImageVector = when (key) {
        "Favorite" -> Icons.Default.Favorite
        "Home" -> Icons.Default.Home
        "Build" -> Icons.Default.Build
        "ShoppingCart" -> Icons.Default.ShoppingCart
        "DateRange" -> Icons.Default.DateRange
        "Place" -> Icons.Default.Place
        "Person" -> Icons.Default.Person
        "CheckCircle" -> Icons.Default.CheckCircle
        "Create" -> Icons.Default.Create
        "Notifications" -> Icons.Default.Notifications
        "Face" -> Icons.Default.Face
        else -> Icons.Default.Star
    }

    // Snapshot-backed registry so the context-free categoryIcon(...) can resolve custom
    // icons across every screen and stay in sync when an icon is edited.
    private val customIconKeys = mutableStateMapOf<String, String>()

    fun sync(categories: List<CustomCategory>) {
        customIconKeys.clear()
        categories.forEach { category ->
            customIconKeys[category.name] = category.iconKey
        }
    }

    fun iconForCategory(category: String): ImageVector? =
        customIconKeys[category]?.let { key -> iconFor(key) }
}

fun categoryIcon(category: String): ImageVector {
    CategoryIconPalette.iconForCategory(category)?.let { return it }
    return when (category) {
        "Навчання" -> Icons.Default.Star
        "Робота" -> Icons.Default.Home
        "Покупки" -> Icons.Default.ShoppingCart
        "Особисте" -> Icons.Default.Person
        "Плани" -> Icons.Default.DateRange
        "Здоров'я" -> Icons.Default.Favorite
        "Без категорії" -> Icons.Default.Info
        else -> Icons.Default.Star
    }
}

/**
 * Persists user-created ("теми") categories in SharedPreferences instead of Room,
 * so adding them never requires a schema migration that could wipe existing notes.
 */
object CustomCategoryStore {
    private const val PREFS_NAME = "mindnotes_prefs"
    private const val KEY_CUSTOM_CATEGORIES = "custom_categories"

    val builtInCategories = listOf(
        "Усі", "Навчання", "Робота", "Покупки", "Особисте", "Плани", "Здоров'я", "Без категорії"
    )

    fun load(context: Context): List<CustomCategory> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_CATEGORIES, null)
            ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                when (val item = array.opt(index)) {
                    is JSONObject -> {
                        val name = item.optString("name").trim()
                        if (name.isEmpty()) {
                            null
                        } else {
                            val iconKey = item.optString("icon")
                                .takeIf { it.isNotBlank() }
                                ?: CategoryIconPalette.DEFAULT_ICON
                            CustomCategory(name, iconKey)
                        }
                    }
                    is String -> item.trim()
                        .takeIf { it.isNotEmpty() }
                        ?.let { CustomCategory(it, CategoryIconPalette.DEFAULT_ICON) }
                    else -> null
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun save(context: Context, categories: List<CustomCategory>) {
        val array = JSONArray()
        categories.forEach { category ->
            array.put(
                JSONObject().apply {
                    put("name", category.name)
                    put("icon", category.iconKey)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_CATEGORIES, array.toString())
            .apply()
    }

    fun isDuplicate(context: Context, name: String, exclude: String? = null): Boolean {
        val normalized = name.trim().lowercase(Locale.getDefault())
        if (normalized.isEmpty()) return true
        if (builtInCategories.any { it.lowercase(Locale.getDefault()) == normalized }) return true
        return load(context).any { existing ->
            existing.name.lowercase(Locale.getDefault()) == normalized &&
                !existing.name.equals(exclude, ignoreCase = true)
        }
    }

    /** Returns the updated list, or null when the name is empty/duplicate. */
    fun add(context: Context, name: String, iconKey: String): List<CustomCategory>? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || isDuplicate(context, trimmed)) return null
        val updated = load(context) + CustomCategory(trimmed, iconKey)
        save(context, updated)
        return updated
    }

    /** Returns the updated list, or null when the new name is empty/duplicate. */
    fun rename(
        context: Context,
        oldName: String,
        newName: String,
        iconKey: String
    ): List<CustomCategory>? {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || isDuplicate(context, trimmed, exclude = oldName)) return null
        val updated = load(context).map { existing ->
            if (existing.name == oldName) {
                CustomCategory(trimmed, iconKey)
            } else {
                existing
            }
        }
        save(context, updated)
        return updated
    }

    fun delete(context: Context, name: String): List<CustomCategory> {
        val updated = load(context).filterNot { it.name == name }
        save(context, updated)
        return updated
    }
}

/**
 * Converts markdown checklist prefixes into compact preview symbols.
 * Interactive checkboxes in note details are intentionally not affected.
 */
fun formatChecklistPreview(text: String): String =
    text.lines().joinToString("\n") { line ->
        when {
            line.startsWith("- [ ] ") || line.startsWith("-- ") || line.startsWith("☐ ") ->
                "\u2610 " + line.removePrefix("- [ ] ").removePrefix("-- ").removePrefix("☐ ")
            line.startsWith("- [x] ") || line.startsWith("- [X] ") ->
                "\u2611 " + line.removePrefix("- [x] ").removePrefix("- [X] ")
            else -> line
        }
    }

private val reminderDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

private fun defaultReminderDatetime(): String =
    LocalDateTime.now().plusHours(1).withMinute(0).format(reminderDateTimeFormatter)

private fun toEditableChecklistContent(text: String): String =
    text.lines().joinToString("\n") { line ->
        if (line.startsWith("- [ ] ")) {
            "-- " + line.removePrefix("- [ ] ")
        } else {
            line
        }
    }

fun isReminderPast(reminderDatetime: String?): Boolean {
    if (reminderDatetime.isNullOrBlank()) return false
    return try {
        LocalDateTime.parse(reminderDatetime, reminderDateTimeFormatter)
            .isBefore(LocalDateTime.now())
    } catch (_: Exception) {
        false
    }
}

private val checklistItemPrefixes = listOf("-- ", "- [ ] ", "- [x] ", "- [X] ")

/**
 * Auto-continues checklist items when Enter is pressed in the note editor.
 * Returns the (possibly adjusted) value with the cursor placed after the new prefix.
 */
fun continueChecklistOnEnter(
    oldValue: TextFieldValue,
    newValue: TextFieldValue
): TextFieldValue {
    val newText = newValue.text
    val newCursor = newValue.selection.end
    if (newText.length <= oldValue.text.length || newCursor <= 0) return newValue
    if (newText[newCursor - 1] != '\n') return newValue

    // Extract the line that ends with the just-inserted newline.
    val lineEnd = newCursor - 1
    val lineStart = if (lineEnd == 0) 0 else newText.lastIndexOf('\n', lineEnd - 1) + 1
    val line = newText.substring(lineStart, lineEnd)
    val leadingWhitespace = line.takeWhile { it == ' ' || it == '\t' }
    val trimmedLine = line.substring(leadingWhitespace.length)

    val prefix = checklistItemPrefixes.firstOrNull { trimmedLine.startsWith(it) }
    if (prefix == null && trimmedLine != "--") return newValue

    val itemText = if (prefix != null) trimmedLine.substring(prefix.length) else ""

    if (itemText.isBlank()) {
        // Enter on an empty checkbox removes the prefix and exits the list.
        val updatedText = newText.substring(0, lineStart) +
            leadingWhitespace +
            newText.substring(lineEnd)
        val cursor = lineStart + leadingWhitespace.length
        return TextFieldValue(text = updatedText, selection = TextRange(cursor))
    }

    // Continue the list with a fresh unchecked item and place the cursor after its prefix.
    val insertedPrefix = "-- "
    val updatedText = newText.substring(0, newCursor) +
        insertedPrefix +
        newText.substring(newCursor)
    return TextFieldValue(
        text = updatedText,
        selection = TextRange(newCursor + insertedPrefix.length)
    )
}

@Composable
fun ReminderEditDialog(
    initialDatetime: String,
    onDismiss: () -> Unit,
    onConfirm: (newDatetime: String) -> Unit,
    onDeleteReminder: () -> Unit
) {
    val context = LocalContext.current
    val parsedInitial = remember(initialDatetime) {
        try {
            LocalDateTime.parse(initialDatetime, reminderDateTimeFormatter)
        } catch (_: Exception) {
            LocalDateTime.now()
        }
    }
    var selectedDate by remember(initialDatetime) { mutableStateOf(parsedInitial.toLocalDate()) }
    var selectedTime by remember(initialDatetime) { mutableStateOf(parsedInitial.toLocalTime()) }
    val dateFormatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd") }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редагування нагадування") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, year, month, dayOfMonth ->
                                selectedDate = LocalDate.of(year, month + 1, dayOfMonth)
                            },
                            selectedDate.year,
                            selectedDate.monthValue - 1,
                            selectedDate.dayOfMonth
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedDate.format(dateFormatter))
                }

                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, hourOfDay, minute ->
                                selectedTime = LocalTime.of(hourOfDay, minute)
                            },
                            selectedTime.hour,
                            selectedTime.minute,
                            true
                        ).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(selectedTime.format(timeFormatter))
                }

                TextButton(
                    onClick = {
                        onDeleteReminder()
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Видалити нагадування")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        LocalDateTime.of(selectedDate, selectedTime)
                            .format(reminderDateTimeFormatter)
                    )
                    onDismiss()
                }
            ) {
                Text("Зберегти")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Скасувати")
            }
        }
    )
}

class MainActivity : ComponentActivity() {
    private val analysisModel by viewModels<AnalysisViewModel> {
        viewModelFactory {
            initializer {
                AnalysisViewModel(AnalyzeNote(BatchNoteRepository(::callBackendApi), NoteRepository(LocalNoteAnalyzer::analyze)))
            }
        }
    }

    private val pendingOpenNoteId = mutableLongStateOf(-1L)
    private val pendingRescheduleNoteId = mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ReminderScheduler.createNotificationChannel(this)

        val id = intent?.getLongExtra(ReminderScheduler.EXTRA_OPEN_NOTE_ID, -1L) ?: -1L
        if (id != -1L) {
            pendingOpenNoteId.longValue = id
            if (intent?.getBooleanExtra(ReminderScheduler.EXTRA_OPEN_RESCHEDULE_DIALOG, false) == true) {
                pendingRescheduleNoteId.longValue = id
            }
        }

        setContent {
            MindNotes2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen(
                        analysisModel = analysisModel,
                        pendingOpenNoteId = pendingOpenNoteId,
                        pendingRescheduleNoteId = pendingRescheduleNoteId
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        val id = intent.getLongExtra(ReminderScheduler.EXTRA_OPEN_NOTE_ID, -1L)
        if (id != -1L) {
            pendingOpenNoteId.longValue = id
            if (intent.getBooleanExtra(ReminderScheduler.EXTRA_OPEN_RESCHEDULE_DIALOG, false)) {
                pendingRescheduleNoteId.longValue = id
            }
        }
    }
}

@Composable
fun MainScreen(
    analysisModel: AnalysisViewModel,
    requestReminderPermissionsOnEntry: Boolean = true,
    pendingOpenNoteId: MutableLongState = mutableLongStateOf(-1L),
    pendingRescheduleNoteId: MutableLongState = mutableLongStateOf(-1L)
) {
    val context = LocalContext.current
    val view = LocalView.current
    val database = remember { AppDatabase.getInstance(context) }
    val savedNotes by database.noteDao().getAllNotes().collectAsState(initial = emptyList())
    var customCategories by remember {
        val loaded = CustomCategoryStore.load(context)
        CategoryIconPalette.sync(loaded)
        mutableStateOf(loaded)
    }

    var showExactAlarmDialog by remember { mutableStateOf(false) }

    fun requestExactAlarmPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                showExactAlarmDialog = true
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Step 2: ask for exact-alarm access once the notification prompt is resolved.
        requestExactAlarmPermissionIfNeeded()
    }

    fun requestReminderPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestExactAlarmPermissionIfNeeded()
        }
    }

    // Запитуємо дозволи на сповіщення та точні будильники під час першого запуску.
    LaunchedEffect(requestReminderPermissionsOnEntry) {
        if (requestReminderPermissionsOnEntry) requestReminderPermissionsIfNeeded()
    }

    var inputText by remember { mutableStateOf(TextFieldValue("")) }
    val uiState = analysisModel.state
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Стан для детального перегляду нотатки (null = список, non-null = деталі)
    var selectedNote by remember { mutableStateOf<NoteEntity?>(null) }
    var editingDraftId by remember { mutableStateOf<Long?>(null) }
    val savingDraftIds = remember { mutableStateListOf<Long>() }
    var currentTab by remember { mutableStateOf(AppTab.CREATE_NOTE) }
    var selectedNoteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val isSelectionMode = selectedNoteIds.isNotEmpty()
    val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    // Відкриваємо нотатку з push-сповіщення (холодний старт або вже запущений застосунок).
    var autoOpenReschedule by remember { mutableStateOf(false) }
    val noteIdToOpen = pendingOpenNoteId.longValue
    LaunchedEffect(noteIdToOpen, savedNotes) {
        if (noteIdToOpen == -1L) return@LaunchedEffect
        val targetNote = savedNotes.find { it.id == noteIdToOpen } ?: return@LaunchedEffect

        selectedNoteIds = emptySet()
        selectedNote = targetNote

        val openReschedule = pendingRescheduleNoteId.longValue == targetNote.id
        if (openReschedule) {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.cancel(targetNote.id.toInt())
        }
        autoOpenReschedule = openReschedule

        (context as? ComponentActivity)?.intent?.removeExtra(ReminderScheduler.EXTRA_OPEN_NOTE_ID)
        (context as? ComponentActivity)?.intent?.removeExtra(ReminderScheduler.EXTRA_OPEN_RESCHEDULE_DIALOG)
        pendingRescheduleNoteId.longValue = -1L
        pendingOpenNoteId.longValue = -1L
    }

    // Вибір у "All notes" скидається під час переходу на іншу вкладку.
    LaunchedEffect(currentTab) {
        if (currentTab != AppTab.ALL_NOTES) {
            selectedNoteIds = emptySet()
        }
    }

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val noteInputFocusRequester = remember { FocusRequester() }
    var focusInputTrigger by remember { mutableIntStateOf(0) }

    // Системна кнопка/жест Back: деталі -> попередній екран, "All notes" -> "Create note".
    // На "Create note" без відкритої нотатки обробник вимкнено, тому застосунок згортається штатно.
    BackHandler(enabled = selectedNote != null || currentTab == AppTab.ALL_NOTES) {
        when {
            selectedNote != null -> selectedNote = null
            isSelectionMode -> selectedNoteIds = emptySet()
            currentTab == AppTab.ALL_NOTES -> currentTab = AppTab.CREATE_NOTE
        }
    }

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

    fun validateInput(text: String): Boolean {
        val error = noteLengthError(text) ?: return true
        analysisModel.showInputError(error)
        return false
    }

    /**
     * Відправка запиту в режимі реального часу (онлайн).
     */
    fun sendOnlineRequest() {
        if (noteLengthError(inputText.text.trim()) == null) {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
        analysisModel.submit(inputText.text, customCategories.map { it.name })
    }

    LaunchedEffect(analysisModel) {
        analysisModel.messages.collect { showAppSnackbar(it) }
    }

    /**
     * Сценарій 1: Зберегти запит локально в чергу (офлайн/відкладено) у статусі "Очікує".
     */
    fun saveDraftToQueue() {
        val textToSave = inputText.text.trim()
        if (!validateInput(textToSave)) return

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
                inputText = TextFieldValue("")
                analysisModel.reset()
            }
        }
    }

    /**
     * Сценарій: зберегти нотатку напряму без AI-аналізу у статусі "Готово".
     */
    fun saveNoteWithoutAnalysis() {
        val trimmed = inputText.text.trim()
        if (!validateInput(trimmed)) return

        focusManager.clearFocus()
        keyboardController?.hide()

        scope.launch(Dispatchers.IO) {
            val firstLine = trimmed.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
            val cleanFirstLine = firstLine
                .removePrefix("-- ")
                .removePrefix("- [ ] ")
                .removePrefix("- [x] ")
                .removePrefix("- [X] ")
                .trim()
            val title = cleanFirstLine
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
                .take(5)
                .joinToString(" ")
                .ifBlank { "Без назви" }
                .take(40)
            val isChecklist = trimmed.lines().any { line ->
                line.startsWith("-- ") ||
                    line.startsWith("- [ ] ") ||
                    line.startsWith("- [x] ") ||
                    line.startsWith("- [X] ")
            }

            val entity = NoteEntity(
                rawText = trimmed,
                status = NoteStatus.COMPLETED,
                title = title,
                category = "Без категорії",
                priority = "MEDIUM",
                formatType = if (isChecklist) "CHECKLIST" else "TEXT",
                structuredContent = trimmed,
                hasReminder = false,
                reminderDatetime = null,
                reasoning = "",
                createdAt = System.currentTimeMillis(),
                updatedAt = null
            )
            database.noteDao().insert(entity)

            withContext(Dispatchers.Main) {
                inputText = TextFieldValue("")
                analysisModel.reset()
                showAppSnackbar("Нотатку збережено")
            }
        }
    }

    /**
     * Збереження вже обробленої нотатки (з онлайн-режиму).
     */
    fun saveNote(draftId: Long, data: AnalyzedNote, rawText: String) {
        val activePreview = analysisModel.state as? UiState.Success ?: return
        val draft = activePreview.drafts.firstOrNull { it.id == draftId } ?: return
        if (draftId in savingDraftIds) return
        savingDraftIds.add(draftId)
        val submittedInput = inputText
        scope.launch {
            try {
                val canSchedule = data.reminderStatus == ReminderStatus.READY &&
                    data.hasReminder &&
                    !data.reminderDatetime.isNullOrBlank()
                val entity = NoteEntity(
                    rawText = rawText,
                    status = NoteStatus.COMPLETED,
                    title = data.title,
                    category = data.category,
                    priority = data.priority,
                    formatType = data.formatType,
                    structuredContent = data.structuredContent,
                    hasReminder = canSchedule,
                    reminderDatetime = if (canSchedule) data.reminderDatetime else null,
                    reasoning = data.reasoning
                )
                val insertedId = withContext(Dispatchers.IO) {
                    draft.storedId?.let { database.noteDao().confirmReview(it, entity) }
                        ?: database.noteDao().insert(entity)
                }
                val preview = analysisModel.state as? UiState.Success
                if (preview?.drafts?.any { it.id == draftId } == true) {
                    analysisModel.removeSavedDraft(draftId)
                    if (draft.storedId == null && analysisModel.state == UiState.Idle && inputText == submittedInput) {
                        inputText = TextFieldValue("")
                    }
                }
                val reminderDatetime = entity.reminderDatetime
                if (canSchedule && !reminderDatetime.isNullOrBlank()) {
                    withContext(Dispatchers.IO) {
                        ReminderScheduler.scheduleReminder(
                            context = context,
                            noteId = insertedId,
                            title = entity.title,
                            content = entity.structuredContent.ifBlank { entity.rawText },
                            reminderDatetime = reminderDatetime
                        )
                    }
                    requestReminderPermissionsIfNeeded()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showAppSnackbar(getReadableErrorMessage(e))
            } finally {
                savingDraftIds.remove(draftId)
            }
        }
    }

    fun applyDraftEdits(note: NoteEntity) {
        val draftId = editingDraftId ?: return
        val preview = analysisModel.state as? UiState.Success ?: return
        val original = preview.drafts.firstOrNull { it.id == draftId }?.note ?: return
        val status = when {
            note.hasReminder && !note.reminderDatetime.isNullOrBlank() -> ReminderStatus.READY
            original.reminderStatus == ReminderStatus.NEEDS_TIME -> ReminderStatus.NEEDS_TIME
            else -> ReminderStatus.NONE
        }
        analysisModel.updatePreview(draftId, original.copy(
            title = note.title,
            category = note.category,
            priority = note.priority,
            formatType = note.formatType,
            structuredContent = note.structuredContent,
            hasReminder = status == ReminderStatus.READY,
            reminderDatetime = note.reminderDatetime.takeIf { status == ReminderStatus.READY },
            reminderStatus = status,
            reminderDate = original.reminderDate.takeIf { status == ReminderStatus.NEEDS_TIME }
        ))
        editingDraftId = null
        selectedNote = null
    }

    fun showQueuePreview(rows: List<NoteEntity>) {
        if (rows.isEmpty()) return
        val current = analysisModel.state
        if (current is UiState.Success || current is UiState.Loading) {
            if (current is UiState.Success && current.drafts.any { it.storedId == rows.first().id }) {
                selectedNote = null
                currentTab = AppTab.CREATE_NOTE
            } else {
                showAppSnackbar("Чернетки доступні в черзі. Спочатку завершіть поточний перегляд.")
            }
            return
        }
        val drafts = rows.map { row ->
            val status = when {
                row.reminderDatetime != null -> ReminderStatus.READY
                row.pendingReminderDate != null -> ReminderStatus.NEEDS_TIME
                else -> ReminderStatus.NONE
            }
            row.id to AnalyzedNote(
                title = row.title, category = row.category, priority = row.priority,
                formatType = row.formatType, structuredContent = row.structuredContent,
                hasReminder = status == ReminderStatus.READY, reminderDatetime = row.reminderDatetime,
                reasoning = row.reasoning, reminderStatus = status, reminderDate = row.pendingReminderDate
            )
        }
        analysisModel.showQueuedDrafts(drafts, rows.first().rawText)
        selectedNote = null
        selectedNoteIds = emptySet()
        currentTab = AppTab.CREATE_NOTE
    }

    fun openStoredNote(note: NoteEntity) {
        val groupId = note.reviewGroupId
        if (groupId == null) {
            selectedNote = note
        } else {
            scope.launch {
                val drafts = withContext(Dispatchers.IO) { database.noteDao().reviewDrafts(groupId) }
                showQueuePreview(drafts)
            }
        }
    }

    fun processQueueItem(note: NoteEntity) {
        if (note.id in activeSendingIds) return
        val queryText = note.rawText.ifBlank { note.structuredContent }.trim()
        noteLengthError(queryText)?.let { showAppSnackbar(it); return }
        val categories = customCategories.map { it.name }
        activeSendingIds.add(note.id)
        scope.launch {
            try {
                val results = callBackendApi(queryText, categories)
                val drafts = results.map { data ->
                    note.copy(
                        rawText = queryText, title = data.title, category = data.category,
                        priority = data.priority, formatType = data.formatType,
                        structuredContent = data.structuredContent, reasoning = data.reasoning,
                        reminderDatetime = data.reminderDatetime, pendingReminderDate = data.reminderDate
                    )
                }
                val rows = withContext(Dispatchers.IO) { database.noteDao().storeQueueResult(note, drafts) }
                showQueuePreview(rows)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { database.noteDao().markQueueError(note.id) }
                showAppSnackbar(getReadableErrorMessage(e))
            } finally {
                activeSendingIds.remove(note.id)
            }
        }
    }

    fun deleteNote(note: NoteEntity) {
        scope.launch(Dispatchers.IO) {
            database.noteDao().delete(note)
            ReminderScheduler.cancelReminder(context, note.id)
            withContext(Dispatchers.Main) {
                selectedNoteIds = selectedNoteIds - note.id
                if (selectedNote?.id == note.id) {
                    selectedNote = null
                }
            }
        }
    }

    fun deleteNotes(ids: Set<Long>) {
        if (ids.isEmpty()) return
        selectedNoteIds = emptySet()
        scope.launch(Dispatchers.IO) {
            savedNotes.filter { it.id in ids }.forEach { note ->
                database.noteDao().delete(note)
                ReminderScheduler.cancelReminder(context, note.id)
            }
        }
    }

    fun updateNote(note: NoteEntity) {
        scope.launch(Dispatchers.IO) {
            database.noteDao().update(note)
            withContext(Dispatchers.Main) {
                selectedNote = note
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (selectedNote == null && !isImeVisible) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentTab == AppTab.CREATE_NOTE,
                        onClick = {
                            if (currentTab != AppTab.CREATE_NOTE) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            currentTab = AppTab.CREATE_NOTE
                            focusInputTrigger++
                        },
                        icon = { Icon(Icons.Default.Add, contentDescription = "Створити нотатку") },
                        label = { Text("Створити нотатку") }
                    )
                    NavigationBarItem(
                        selected = currentTab == AppTab.ALL_NOTES,
                        onClick = {
                            if (currentTab != AppTab.ALL_NOTES) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            currentTab = AppTab.ALL_NOTES
                        },
                        icon = { Icon(Icons.Default.List, contentDescription = "Усі нотатки") },
                        label = { Text("Усі нотатки") }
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
                initialEditMode = currentNote.id == 0L,
                onSaveDraft = ::applyDraftEdits,
                autoOpenReschedule = autoOpenReschedule,
                onAutoOpenRescheduleHandled = { autoOpenReschedule = false },
                onShowMessage = { showAppSnackbar(it) },
                customCategories = customCategories,
                modifier = Modifier
                    .padding(paddingValues)
                    .consumeWindowInsets(paddingValues)
            )
        } else if (currentTab == AppTab.ALL_NOTES) {
            AllNotesScreen(
                notes = savedNotes,
                selectedNoteIds = selectedNoteIds,
                onSelectionChange = { selectedNoteIds = it },
                onNoteClick = ::openStoredNote,
                onBatchDelete = { deleteNotes(it) },
                customCategories = customCategories,
                onCustomCategoriesChange = {
                    customCategories = it
                    CategoryIconPalette.sync(it)
                },
                onRenameCategoryInNotes = { oldName, newName ->
                    scope.launch(Dispatchers.IO) {
                        database.noteDao().updateCategoryName(oldName, newName)
                    }
                },
                onDeleteCategoryInNotes = { categoryName, fallback ->
                    scope.launch(Dispatchers.IO) {
                        database.noteDao().updateCategoryName(categoryName, fallback)
                    }
                },
                modifier = Modifier.padding(paddingValues)
            )
        } else {
            LaunchedEffect(focusInputTrigger) {
                if (focusInputTrigger > 0) {
                    noteInputFocusRequester.requestFocus()
                    keyboardController?.show()
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .consumeWindowInsets(paddingValues)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("MindNotes", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { newValue ->
                        inputText = continueChecklistOnEnter(inputText, newValue)
                    },
                    label = { Text("Введіть сиру думку чи плани...") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(noteInputFocusRequester),
                    minLines = 3,
                    maxLines = 5
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Основна дія: онлайн-аналіз на всю ширину.
                Button(
                    onClick = {
                        if (uiState is UiState.Loading) {
                            analysisModel.cancelAnalysis()
                            focusInputTrigger++
                        } else {
                            val analyzeHaptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                HapticFeedbackConstants.CONFIRM
                            } else {
                                HapticFeedbackConstants.VIRTUAL_KEY
                            }
                            view.performHapticFeedback(analyzeHaptic)
                            sendOnlineRequest()
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (uiState is UiState.Loading) "Відмінити" else "Аналізувати...")
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Другорядні дії: пряме збереження або відкладена черга.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { saveNoteWithoutAnalysis() },
                        modifier = Modifier.weight(1f),
                        enabled = uiState !is UiState.Loading
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Без аналізу",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { saveDraftToQueue() },
                        modifier = Modifier.weight(1f),
                        enabled = uiState !is UiState.Loading && inputText.text.trim().isNotBlank()
                    ) {
                        Text(
                            text = "В чергу",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                when (val state = uiState) {
                    is UiState.Idle -> {
                        Text(
                            "Введіть текст та натисніть «Аналізувати», збережіть без аналізу або поставте в чергу для відкладеної відправки.",
                            color = Color.Gray,
                            fontSize = 13.sp
                        )
                    }
                    is UiState.Loading -> {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Бекенд обробляє запит через Gemini...")
                    }
                    is UiState.Success -> DraftPreviewPager(state, analysisModel::selectDraft) { draft, pageModifier ->
                        val data = draft.note
                        val isSaving = draft.id in savingDraftIds
                        var showReminderEditor by remember(data.reminderDatetime, data.reminderStatus) {
                            mutableStateOf(false)
                        }
                        var pendingTimeError by remember(data.reminderDate, data.reminderStatus) {
                            mutableStateOf<String?>(null)
                        }
                        val isDarkTheme = isSystemInDarkTheme() ||
                            MaterialTheme.colorScheme.surface.luminance() < 0.5f
                        val previewButtonBorder = BorderStroke(
                            1.dp,
                            if (isDarkTheme) Color(0xFFD0D5DD) else MaterialTheme.colorScheme.outline
                        )
                        Card(
                            modifier = pageModifier,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "📌 Заголовок: ${data.title}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { analysisModel.reset() }) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Закрити"
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = categoryIcon(data.category),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Категорія: ${data.category}",
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                val (priorityLabel, priorityColor) = when (data.priority) {
                                    "HIGH" -> "⚡ Високий" to Color(0xFFD32F2F)
                                    "LOW" -> "☕ Низький" to Color(0xFF388E3C)
                                    else -> "📌 Середній" to Color(0xFFF57C00)
                                }
                                Text("⚡ Пріоритет: $priorityLabel", color = priorityColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("📝 Структурований текст:")
                                FormattedNoteContent(
                                    content = data.structuredContent,
                                    formatType = data.formatType,
                                    onContentChange = { updated ->
                                        analysisModel.updatePreview(draft.id, data.copy(structuredContent = updated))
                                    }
                                )
                                val reminderDatetime = data.reminderDatetime
                                val pendingDate = data.reminderDate
                                if (data.reminderStatus == ReminderStatus.NEEDS_TIME && !pendingDate.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "📅 Дата нагадування: $pendingDate",
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            Text(
                                                text = "О котрій нагадати?",
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                            pendingTimeError?.let { errorText ->
                                                Text(
                                                    text = errorText,
                                                    color = MaterialTheme.colorScheme.error,
                                                    fontSize = 13.sp
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    val parsedPendingDate = runCatching { LocalDate.parse(pendingDate) }.getOrNull()
                                                    if (parsedPendingDate == null) {
                                                        pendingTimeError = "Некоректна дата нагадування. Оберіть дату вручну."
                                                    } else {
                                                        val defaultTime = LocalTime.now().plusHours(1).withMinute(0)
                                                        TimePickerDialog(
                                                            context,
                                                            { _, hourOfDay, minute ->
                                                                val selected = LocalDateTime.of(
                                                                    parsedPendingDate,
                                                                    LocalTime.of(hourOfDay, minute)
                                                                )
                                                                if (selected.isAfter(LocalDateTime.now())) {
                                                                    pendingTimeError = null
                                                                    analysisModel.updatePreview(
                                                                        draft.id,
                                                                        data.copy(
                                                                            hasReminder = true,
                                                                            reminderDatetime = selected.format(reminderDateTimeFormatter),
                                                                            reminderStatus = ReminderStatus.READY,
                                                                            reminderDate = null
                                                                        )
                                                                    )
                                                                } else {
                                                                    pendingTimeError = "Оберіть майбутній час для дати $pendingDate"
                                                                }
                                                            },
                                                            defaultTime.hour,
                                                            defaultTime.minute,
                                                            true
                                                        ).show()
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                border = previewButtonBorder
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Notifications,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("Обрати час")
                                            }
                                            TextButton(
                                                onClick = {
                                                    val withoutReminder = data.copy(
                                                        hasReminder = false,
                                                        reminderDatetime = null,
                                                        reminderStatus = ReminderStatus.NONE,
                                                        reminderDate = null
                                                    )
                                                    saveNote(draft.id, withoutReminder, state.rawText)
                                                },
                                                enabled = !isSaving,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("Зберегти без нагадування")
                                            }
                                        }
                                    }
                                } else if (data.hasReminder && reminderDatetime != null) {
                                    val reminderPast = isReminderPast(reminderDatetime)
                                    val reminderColor = if (reminderPast) {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                    } else {
                                        Color(0xFFFF4545)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showReminderEditor = true },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "⏰: $reminderDatetime",
                                            color = reminderColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "Редагувати нагадування",
                                            tint = reminderColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        IconButton(
                                            onClick = {
                                                analysisModel.updatePreview(draft.id, data.copy(
                                                        hasReminder = false,
                                                        reminderDatetime = null,
                                                        reminderStatus = ReminderStatus.NONE,
                                                        reminderDate = null
                                                    ))
                                                showReminderEditor = false
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Видалити нагадування",
                                                tint = reminderColor
                                            )
                                        }
                                    }

                                    if (showReminderEditor) {
                                        ReminderEditDialog(
                                            initialDatetime = reminderDatetime,
                                            onDismiss = { showReminderEditor = false },
                                            onConfirm = { newDatetime ->
                                                analysisModel.updatePreview(draft.id, data.copy(
                                                        hasReminder = true,
                                                        reminderDatetime = newDatetime,
                                                        reminderStatus = ReminderStatus.READY,
                                                        reminderDate = null
                                                    ))
                                            },
                                            onDeleteReminder = {
                                                analysisModel.updatePreview(draft.id, data.copy(
                                                        hasReminder = false,
                                                        reminderDatetime = null,
                                                        reminderStatus = ReminderStatus.NONE,
                                                        reminderDate = null
                                                    ))
                                            }
                                        )
                                    }
                                } else {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { showReminderEditor = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        border = previewButtonBorder
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Notifications,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Додати нагадування")
                                    }

                                    if (showReminderEditor) {
                                        ReminderEditDialog(
                                            initialDatetime = defaultReminderDatetime(),
                                            onDismiss = { showReminderEditor = false },
                                            onConfirm = { newDatetime ->
                                                analysisModel.updatePreview(draft.id, data.copy(
                                                        hasReminder = true,
                                                        reminderDatetime = newDatetime,
                                                        reminderStatus = ReminderStatus.READY,
                                                        reminderDate = null
                                                    ))
                                                showReminderEditor = false
                                            },
                                            onDeleteReminder = {
                                                analysisModel.updatePreview(draft.id, data.copy(
                                                        hasReminder = false,
                                                        reminderDatetime = null,
                                                        reminderStatus = ReminderStatus.NONE,
                                                        reminderDate = null
                                                    ))
                                                showReminderEditor = false
                                            }
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            editingDraftId = draft.id
                                            selectedNote = NoteEntity(
                                                id = 0L,
                                                rawText = state.rawText,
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
                                        },
                                        enabled = !isSaving,
                                        modifier = Modifier.weight(1f),
                                        border = previewButtonBorder
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Змінити")
                                    }
                                    Button(
                                        onClick = {
                                            if (data.reminderStatus == ReminderStatus.NEEDS_TIME) {
                                                pendingTimeError = "Оберіть час нагадування або натисніть «Зберегти без нагадування»"
                                            } else {
                                                saveNote(draft.id, data, state.rawText)
                                            }
                                        },
                                        enabled = !isSaving,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(text = "💾 Зберегти",
                                            textAlign = TextAlign.Center,
                                            maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    is UiState.Error -> {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Text(
                                text = state.message,
                                modifier = Modifier.padding(14.dp),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontSize = 14.sp
                            )
                            if (state.canRetry) {
                                TextButton(onClick = analysisModel::retry) { Text("Повторити") }
                            }
                        }
                    }
                }

                if (savedNotes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(24.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Останні нотатки",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (savedNotes.isNotEmpty()) {
                    savedNotes.take(3).forEach { note ->
                        val isItemSending = activeSendingIds.contains(note.id)
                        NoteQueueCard(
                            note = note,
                            isSending = isItemSending,
                            onClick = { openStoredNote(note) },
                            onSend = { processQueueItem(note) },
                            onDelete = { deleteNote(note) }
                        )
                    }
                }
            }
        }
    }

    if (showExactAlarmDialog) {
        AlertDialog(
            onDismissRequest = { showExactAlarmDialog = false },
            title = { Text("Дозвіл на будильники та нагадування") },
            text = {
                Text(
                    "Щоб сповіщення приходили вчасно, надайте застосунку дозвіл " +
                        "на створення будильників і нагадувань у налаштуваннях."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExactAlarmDialog = false
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }
                ) {
                    Text("Налаштування")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExactAlarmDialog = false }) {
                    Text("Пізніше")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DraftPreviewPager(
    preview: UiState.Success,
    onDraftVisible: (Long) -> Unit,
    content: @Composable (NoteDraft, Modifier) -> Unit
) {
    val requester = remember { BringIntoViewRequester() }
    val previewModifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)
    LaunchedEffect(preview.batchId) {
        if (preview.drafts.first().storedId != null) requester.bringIntoView()
    }
    if (preview.drafts.size == 1) {
        content(preview.drafts.single(), previewModifier)
        return
    }

    key(preview.batchId) {
        val pagerState = rememberPagerState(
            initialPage = preview.drafts.indexOfFirst { it.id == preview.selectedDraftId }
                .coerceAtLeast(0),
            pageCount = { preview.drafts.size }
        )
        val scope = rememberCoroutineScope()
        val peek = with(LocalDensity.current) { 5f.toDp() }

        LaunchedEffect(pagerState.settledPage) {
            preview.drafts.getOrNull(pagerState.settledPage)?.let { onDraftVisible(it.id) }
        }

        Box(previewModifier) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().testTag("draftPager"),
                contentPadding = PaddingValues(horizontal = peek),
                verticalAlignment = Alignment.Top,
                key = { preview.drafts[it].id }
            ) { page ->
                content(
                    preview.drafts[page],
                    Modifier.fillMaxWidth().drawWithContent {
                        drawContent()
                        if (page != pagerState.currentPage) drawRect(Color.Black.copy(alpha = 0.24f))
                    }
                )
            }
            if (preview.showSwipeHint && pagerState.currentPage == 0) {
                FilledTonalIconButton(
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Наступна чернетка")
                }
            }
        }
    }
}

@Composable
private fun CategoryIconPicker(
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Оберіть значок", style = MaterialTheme.typography.labelMedium)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CategoryIconPalette.iconKeys.chunked(6).forEach { rowKeys ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowKeys.forEach { key ->
                        val isSelected = key == selectedKey
                        Surface(
                            onClick = { onSelect(key) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            contentColor = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                )
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = CategoryIconPalette.iconFor(key),
                                    contentDescription = key,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AllNotesScreen(
    notes: List<NoteEntity>,
    selectedNoteIds: Set<Long>,
    onSelectionChange: (Set<Long>) -> Unit,
    onNoteClick: (NoteEntity) -> Unit,
    onBatchDelete: (Set<Long>) -> Unit,
    customCategories: List<CustomCategory> = emptyList(),
    onCustomCategoriesChange: (List<CustomCategory>) -> Unit = {},
    onRenameCategoryInNotes: (oldName: String, newName: String) -> Unit = { _, _ -> },
    onDeleteCategoryInNotes: (categoryName: String, fallback: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val baseCategories = listOf("Усі", "Навчання", "Робота", "Покупки", "Особисте", "Плани", "Здоров'я")
    val hasUncategorized = remember(notes) { notes.any { it.category == "Без категорії" } }
    val categories = remember(hasUncategorized) {
        if (hasUncategorized) baseCategories + "Без категорії" else baseCategories
    }
    var selectedCategory by remember { mutableStateOf("Усі") }
    var searchQuery by remember { mutableStateOf("") }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var showRenameCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteCategoryDialog by remember { mutableStateOf(false) }
    var categoryMenuName by remember { mutableStateOf<String?>(null) }
    var categoryNameInput by remember { mutableStateOf("") }
    var categoryError by remember { mutableStateOf<String?>(null) }
    var categoryBeingEdited by remember { mutableStateOf<String?>(null) }
    var selectedCategoryIcon by remember {
        mutableStateOf(CategoryIconPalette.DEFAULT_ICON)
    }
    var allChipWidthPx by remember { mutableIntStateOf(0) }
    val categoriesScrollState = rememberScrollState()
    val allChipWidthDp = if (allChipWidthPx > 0) {
        with(density) { allChipWidthPx.toDp() }
    } else {
        72.dp
    }
    val isSelectionMode = selectedNoteIds.isNotEmpty()
    val hapticFeedback = LocalHapticFeedback.current

    val filteredNotes = remember(notes, selectedCategory, searchQuery) {
        val keywords = if (searchQuery.isBlank()) {
            emptyList()
        } else {
            searchQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        }

        notes
            .filter { note ->
                val categoryMatches = selectedCategory == "Усі" || note.category == selectedCategory
                val keywordMatches = keywords.isEmpty() || keywords.all { keyword ->
                    note.title.contains(keyword, ignoreCase = true) ||
                        note.structuredContent.contains(keyword, ignoreCase = true) ||
                        note.rawText.contains(keyword, ignoreCase = true)
                }
                categoryMatches && keywordMatches
            }
            .sortedByDescending { it.createdAt }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (isSelectionMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { onSelectionChange(emptySet()) }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Скасувати вибір"
                    )
                }
                Text(
                    text = "Обрано: ${selectedNoteIds.size}",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showBatchDeleteDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Видалити обрані",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        } else {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = { Text("Пошук за назвою або текстом...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Пошук"
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Очистити пошук"
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(categoriesScrollState),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    categories.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            leadingIcon = if (category != "Усі") {
                                {
                                    Icon(
                                        imageVector = categoryIcon(category),
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize)
                                    )
                                }
                            } else {
                                null
                            },
                            label = { Text(category) },
                            modifier = if (category == "Усі") {
                                Modifier.onGloballyPositioned { coordinates ->
                                    allChipWidthPx = coordinates.size.width
                                }
                            } else {
                                Modifier
                            }
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            categoryNameInput = ""
                            categoryError = null
                            selectedCategoryIcon = CategoryIconPalette.DEFAULT_ICON
                            showAddCategoryDialog = true
                        },
                        shape = FilterChipDefaults.shape,
                        color = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .width(allChipWidthDp)
                            .height(32.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Додати категорію",
                                modifier = Modifier.size(FilterChipDefaults.IconSize)
                            )
                        }
                    }

                    customCategories.forEach { category ->
                        val categoryName = category.name
                        val isSelected = selectedCategory == categoryName
                        Box {
                            Surface(
                                shape = FilterChipDefaults.shape,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    Color.Transparent
                                },
                                contentColor = if (isSelected) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                border = if (isSelected) {
                                    null
                                } else {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                },
                                modifier = Modifier
                                    .height(FilterChipDefaults.Height)
                                    .combinedClickable(
                                        onClick = { selectedCategory = categoryName },
                                        onLongClick = {
                                            view.performHapticFeedback(
                                                HapticFeedbackConstants.LONG_PRESS
                                            )
                                            categoryMenuName = categoryName
                                        }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = CategoryIconPalette.iconFor(category.iconKey),
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = categoryName,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = categoryMenuName == categoryName,
                                onDismissRequest = { categoryMenuName = null }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Редагувати") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        categoryBeingEdited = categoryName
                                        categoryNameInput = categoryName
                                        selectedCategoryIcon = category.iconKey
                                        categoryError = null
                                        categoryMenuName = null
                                        showRenameCategoryDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Видалити") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        categoryBeingEdited = categoryName
                                        categoryMenuName = null
                                        showDeleteCategoryDialog = true
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (filteredNotes.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (notes.isNotEmpty()) "Нічого не знайдено" else "Записів ще немає.",
                    color = Color.Gray,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalItemSpacing = 10.dp,
                modifier = Modifier.fillMaxSize()
            ) {
                staggeredItems(filteredNotes, key = { it.id }) { note ->
                    NoteGridCard(
                        note = note,
                        isSelected = note.id in selectedNoteIds,
                        onClick = {
                            if (isSelectionMode) {
                                onSelectionChange(
                                    if (note.id in selectedNoteIds) {
                                        selectedNoteIds - note.id
                                    } else {
                                        selectedNoteIds + note.id
                                    }
                                )
                            } else {
                                onNoteClick(note)
                            }
                        },
                        onLongClick = {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSelectionChange(setOf(note.id))
                        }
                    )
                }
            }
        }
    }

    if (showBatchDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteDialog = false },
            title = { Text("Видалити обрані нотатки?") },
            text = { Text("Ви впевнені, що хочете видалити обрані нотатки (${selectedNoteIds.size})?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val idsToDelete = selectedNoteIds
                        showBatchDeleteDialog = false
                        onBatchDelete(idsToDelete)
                    }
                ) {
                    Text("Видалити")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteDialog = false }) {
                    Text("Скасувати")
                }
            }
        )
    }

    if (showAddCategoryDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddCategoryDialog = false
                categoryNameInput = ""
                categoryError = null
            },
            title = { Text("Нова категорія") },
            text = {
                Column {
                    OutlinedTextField(
                        value = categoryNameInput,
                        onValueChange = {
                            categoryNameInput = it
                            categoryError = null
                        },
                        label = { Text("Назва категорії") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CategoryIconPicker(
                        selectedKey = selectedCategoryIcon,
                        onSelect = { selectedCategoryIcon = it }
                    )
                    categoryError?.let { error ->
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = categoryNameInput.trim()
                        when {
                            name.isEmpty() -> categoryError = "Введіть назву категорії"
                            CustomCategoryStore.isDuplicate(context, name) ->
                                categoryError = "Така категорія вже існує"
                            else -> {
                                CustomCategoryStore.add(context, name, selectedCategoryIcon)
                                    ?.let(onCustomCategoriesChange)
                                showAddCategoryDialog = false
                                categoryNameInput = ""
                                categoryError = null
                            }
                        }
                    }
                ) {
                    Text("Створити")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAddCategoryDialog = false
                        categoryNameInput = ""
                        categoryError = null
                    }
                ) {
                    Text("Скасувати")
                }
            }
        )
    }

    if (showRenameCategoryDialog) {
        val oldName = categoryBeingEdited
        AlertDialog(
            onDismissRequest = {
                showRenameCategoryDialog = false
                categoryError = null
            },
            title = { Text("Редагувати категорію") },
            text = {
                Column {
                    OutlinedTextField(
                        value = categoryNameInput,
                        onValueChange = {
                            categoryNameInput = it
                            categoryError = null
                        },
                        label = { Text("Назва категорії") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    CategoryIconPicker(
                        selectedKey = selectedCategoryIcon,
                        onSelect = { selectedCategoryIcon = it }
                    )
                    categoryError?.let { error ->
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = categoryNameInput.trim()
                        when {
                            oldName == null -> showRenameCategoryDialog = false
                            name.isEmpty() -> categoryError = "Введіть назву категорії"
                            CustomCategoryStore.isDuplicate(context, name, exclude = oldName) ->
                                categoryError = "Така категорія вже існує"
                            else -> {
                                CustomCategoryStore.rename(
                                    context,
                                    oldName,
                                    name,
                                    selectedCategoryIcon
                                )?.let { updated ->
                                    onCustomCategoriesChange(updated)
                                    if (selectedCategory == oldName) {
                                        selectedCategory = name
                                    }
                                    onRenameCategoryInNotes(oldName, name)
                                }
                                showRenameCategoryDialog = false
                                categoryError = null
                            }
                        }
                    }
                ) {
                    Text("Зберегти")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRenameCategoryDialog = false
                        categoryError = null
                    }
                ) {
                    Text("Скасувати")
                }
            }
        )
    }

    if (showDeleteCategoryDialog) {
        val nameToDelete = categoryBeingEdited
        AlertDialog(
            onDismissRequest = { showDeleteCategoryDialog = false },
            title = { Text("Видалити категорію?") },
            text = {
                Text(
                    "Нотатки з категорії «${nameToDelete.orEmpty()}» буде " +
                        "переміщено до «Без категорії»."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (nameToDelete != null) {
                            onCustomCategoriesChange(
                                CustomCategoryStore.delete(context, nameToDelete)
                            )
                            if (selectedCategory == nameToDelete) {
                                selectedCategory = "Усі"
                            }
                            onDeleteCategoryInNotes(nameToDelete, "Без категорії")
                        }
                        showDeleteCategoryDialog = false
                    }
                ) {
                    Text("Видалити")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCategoryDialog = false }) {
                    Text("Скасувати")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteGridCard(
    note: NoteEntity,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
    val formattedDate = remember(note.createdAt) { dateFormat.format(Date(note.createdAt)) }
    val bodyText = formatChecklistPreview(
        note.structuredContent.ifBlank { note.rawText }
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 140.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                minLines = 4,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(8.dp))

            if (note.hasReminder && note.reminderDatetime != null) {
                Text(
                    text = "⏰: ${note.reminderDatetime}",
                    color = if (isReminderPast(note.reminderDatetime)) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    } else {
                        Color(0xFFFF4545)
                    },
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

    val isPending = note.status == NoteStatus.PENDING || note.status == NoteStatus.SENDING
    val isReview = note.status == NoteStatus.REVIEW
    val isError = note.status == NoteStatus.ERROR
    val isCompleted = note.status == NoteStatus.COMPLETED

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable(enabled = isCompleted || isReview) { onClick() },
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
            val previewText = formatChecklistPreview(
                when {
                    note.structuredContent.isNotBlank() -> note.structuredContent
                    note.rawText.isNotBlank() -> note.rawText
                    else -> ""
                }
            )
            Text(
                text = previewText,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
            )

            if (note.hasReminder && note.reminderDatetime != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "⏰: ${note.reminderDatetime}",
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (isReminderPast(note.reminderDatetime)) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    } else {
                        Color(0xFFFF4545)
                    }
                )
            }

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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = categoryIcon(note.category),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = note.category,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontSize = 12.sp
                                )
                            }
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
                        isReview -> {
                            OutlinedButton(onClick = onClick) { Text("Переглянути") }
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
        NoteStatus.REVIEW -> Triple("На перегляді", MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer)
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
    initialEditMode: Boolean = false,
    onSaveDraft: (NoteEntity) -> Unit = {},
    autoOpenReschedule: Boolean = false,
    onAutoOpenRescheduleHandled: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    customCategories: List<CustomCategory> = emptyList(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isEditing by remember { mutableStateOf(initialEditMode) }
    var editedTitle by remember(note.id) { mutableStateOf(note.title) }
    var editedContent by remember(note.id) { mutableStateOf(TextFieldValue(toEditableChecklistContent(note.structuredContent))) }
    var editedPriority by remember(note.id) { mutableStateOf(note.priority) }
    var editedCategory by remember(note.id) { mutableStateOf(note.category) }
    var editedHasReminder by remember(note.id, note.hasReminder) { mutableStateOf(note.hasReminder) }
    var editedReminderDatetime by remember(note.id, note.reminderDatetime) { mutableStateOf(note.reminderDatetime) }
    var priorityMenuExpanded by remember { mutableStateOf(false) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var showReminderEditor by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showAllDoneDialog by remember { mutableStateOf(false) }

    LaunchedEffect(autoOpenReschedule) {
        if (autoOpenReschedule) {
            showReminderEditor = true
            onAutoOpenRescheduleHandled()
        }
    }

    fun resetEditedFields() {
        editedTitle = note.title
        editedContent = TextFieldValue(toEditableChecklistContent(note.structuredContent))
        editedPriority = note.priority
        editedCategory = note.category
        editedHasReminder = note.hasReminder
        editedReminderDatetime = note.reminderDatetime
        priorityMenuExpanded = false
        categoryMenuExpanded = false
        showReminderEditor = false
    }

    // Синхронізуємо локальні поля, коли Room доставляє зовнішнє оновлення цієї
    // нотатки (наприклад, ACTION_SNOOZE_10M змінює нагадування), щоб зміни
    // відображалися одразу без закриття та повторного відкриття екрана.
    LaunchedEffect(note.id, note.updatedAt, note.hasReminder, note.reminderDatetime) {
        // Поля нагадування оновлюємо завжди, навіть під час редагування.
        editedHasReminder = note.hasReminder
        editedReminderDatetime = note.reminderDatetime
        if (!isEditing) {
            editedTitle = note.title
            editedContent = TextFieldValue(toEditableChecklistContent(note.structuredContent))
            editedPriority = note.priority
            editedCategory = note.category
        }
    }

    // У режимі редагування системний Back скасовує редагування, не закриваючи екран.
    // Для чернетки з прев'ю AI (id == 0L) Back одразу повертає до прев'ю.
    BackHandler(enabled = isEditing) {
        if (note.id == 0L) {
            onBack()
        } else {
            resetEditedFields()
            isEditing = false
        }
    }

    val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }
    val formattedDate = remember(note.createdAt) { dateFormat.format(Date(note.createdAt)) }
    val categoryOptions = remember(customCategories) {
        buildList {
            CustomCategoryStore.builtInCategories
                .filterNot { it == "Усі" }
                .forEach { add(it) }
            customCategories.forEach { custom ->
                val name = custom.name.trim()
                if (name.isNotEmpty() && none { it.equals(name, ignoreCase = true) }) {
                    add(name)
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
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
                        resetEditedFields()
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
                    onClick = { showDeleteDialog = true },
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

        if (!isEditing) {
            Text(
                text = if (note.title.isNotBlank()) note.title else "Чернетка запиту",
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (isEditing || note.category.isNotBlank()) {
            val displayedCategory = (if (isEditing) editedCategory else note.category)
                .ifBlank { "Без категорії" }
            val displayedPriority = if (isEditing) editedPriority else note.priority
            val (priorityLabel, priorityColor) = when (displayedPriority) {
                "HIGH" -> "⚡ Високий" to Color(0xFFD32F2F)
                "LOW" -> "☕ Низький" to Color(0xFF388E3C)
                else -> "📌 Середній" to Color(0xFFF57C00)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    Row(
                        modifier = Modifier
                            .clickable(enabled = isEditing) { categoryMenuExpanded = true }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = categoryIcon(displayedCategory),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = displayedCategory,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 14.sp
                        )
                    }
                    DropdownMenu(
                        expanded = isEditing && categoryMenuExpanded,
                        onDismissRequest = { categoryMenuExpanded = false }
                    ) {
                        categoryOptions.forEach { category ->
                            DropdownMenuItem(
                                text = { Text(category) },
                                onClick = {
                                    editedCategory = category
                                    categoryMenuExpanded = false
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = categoryIcon(category),
                                        contentDescription = null
                                    )
                                }
                            )
                        }
                    }
                }

                Box {
                    Text(
                        text = priorityLabel,
                        color = priorityColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clickable(enabled = isEditing) { priorityMenuExpanded = true }
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                    )
                    DropdownMenu(
                        expanded = isEditing && priorityMenuExpanded,
                        onDismissRequest = { priorityMenuExpanded = false }
                    ) {
                        listOf(
                            "Низький" to "LOW",
                            "Середній" to "MEDIUM",
                            "Високий" to "HIGH"
                        ).forEach { (label, value) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    editedPriority = value
                                    priorityMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }

        Text("🕐 Створено: $formattedDate", color = Color.Gray, fontSize = 12.sp)
        val updatedAt = note.updatedAt
        if (!isEditing && updatedAt != null) {
            val formattedUpdatedDate = remember(updatedAt) { dateFormat.format(Date(updatedAt)) }
            Text("Відредаговано: $formattedUpdatedDate", color = Color.Gray, fontSize = 12.sp)
        }

        Spacer(modifier = Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(12.dp))

        if (isEditing) {
            OutlinedTextField(
                value = editedTitle,
                onValueChange = { editedTitle = it },
                label = { Text("Назва нотатки") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = editedContent,
                onValueChange = { newValue ->
                    editedContent = continueChecklistOnEnter(editedContent, newValue)
                },
                label = { Text("Редагувати текст нотатки") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 5
            )

            val editedReminder = editedReminderDatetime
            if (editedHasReminder && editedReminder != null) {
                val reminderPast = isReminderPast(editedReminder)
                val reminderColor = if (reminderPast) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                } else {
                    Color(0xFFFF4545)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showReminderEditor = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⏰: $editedReminder",
                        color = reminderColor,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Редагувати нагадування",
                        tint = reminderColor,
                        modifier = Modifier.size(18.dp)
                    )
                    IconButton(
                        onClick = {
                            editedHasReminder = false
                            editedReminderDatetime = null
                            showReminderEditor = false
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Видалити нагадування",
                            tint = reminderColor
                        )
                    }
                }

                if (showReminderEditor) {
                    ReminderEditDialog(
                        initialDatetime = editedReminder,
                        onDismiss = { showReminderEditor = false },
                        onConfirm = { newDatetime ->
                            editedReminderDatetime = newDatetime
                        },
                        onDeleteReminder = {
                            editedHasReminder = false
                            editedReminderDatetime = null
                        }
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showReminderEditor = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Notifications,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Додати нагадування")
                }

                if (showReminderEditor) {
                    ReminderEditDialog(
                        initialDatetime = defaultReminderDatetime(),
                        onDismiss = { showReminderEditor = false },
                        onConfirm = { newDatetime ->
                            editedHasReminder = true
                            editedReminderDatetime = newDatetime
                            showReminderEditor = false
                        },
                        onDeleteReminder = {
                            editedHasReminder = false
                            editedReminderDatetime = null
                            showReminderEditor = false
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    val updatedTitle = editedTitle.trim().ifEmpty { note.title }
                    val updatedContent = editedContent.text
                    val hasChecklistLines = updatedContent.lines().any { line ->
                        line.startsWith("-- ") ||
                            line.startsWith("- [ ] ") ||
                            line.startsWith("- [x] ") ||
                            line.startsWith("- [X] ")
                    }
                    val updatedFormatType = when {
                        hasChecklistLines -> "CHECKLIST"
                        note.formatType == "CHECKLIST" -> "TEXT"
                        else -> note.formatType
                    }
                    val updatedNote = note.copy(
                        title = updatedTitle,
                        category = editedCategory,
                        priority = editedPriority,
                        formatType = updatedFormatType,
                        structuredContent = updatedContent,
                        hasReminder = editedHasReminder,
                        reminderDatetime = editedReminderDatetime
                    )

                    if (note.id == 0L) {
                        // Повертаємо відредаговану чернетку в прев’ю.
                        onSaveDraft(updatedNote)
                    } else {
                        onUpdate(updatedNote.copy(updatedAt = System.currentTimeMillis()))

                        val reminderDatetime = editedReminderDatetime
                        if (editedHasReminder && reminderDatetime != null && !isReminderPast(reminderDatetime)) {
                            ReminderScheduler.scheduleReminder(
                                context = context,
                                noteId = note.id,
                                title = updatedTitle,
                                content = updatedContent,
                                reminderDatetime = reminderDatetime
                            )
                        } else {
                            ReminderScheduler.cancelReminder(context, note.id)
                        }
                    }
                    isEditing = false
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (note.id == 0L) "Застосувати зміни" else "💾 Зберегти зміни")
            }
        } else {
            Column {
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

                            val checkboxLines = updated.lines().filter {
                                it.startsWith("-- ") ||
                                    it.startsWith("- [ ] ") ||
                                    it.startsWith("- [x] ") ||
                                    it.startsWith("- [X] ")
                            }
                            if (checkboxLines.isNotEmpty() && checkboxLines.none {
                                    it.startsWith("-- ") || it.startsWith("- [ ] ")
                                }) {
                                showAllDoneDialog = true
                            }
                        }
                    )
                }
            }
        }

        if (!isEditing && note.hasReminder && note.reminderDatetime != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "⏰: ${note.reminderDatetime}",
                color = if (isReminderPast(note.reminderDatetime)) {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                } else {
                    Color(0xFFFF4545)
                },
                fontSize = 14.sp
            )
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

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Видалити нотатку?") },
            text = { Text("Ви впевнені, що хочете видалити цю нотатку?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete(note)
                    }
                ) {
                    Text("Видалити")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Скасувати")
                }
            }
        )
    }

    if (showAllDoneDialog) {
        AlertDialog(
            onDismissRequest = { showAllDoneDialog = false },
            title = { Text("Усі пункти виконано") },
            text = { Text("Усі чекбокси в цій нотатці виконано. Видалити нотатку?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAllDoneDialog = false
                        onDelete(note)
                    }
                ) {
                    Text("Видалити")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAllDoneDialog = false }) {
                    Text("Залишити")
                }
            }
        )
    }

    if (!isEditing && showReminderEditor) {
        ReminderEditDialog(
            initialDatetime = note.reminderDatetime ?: defaultReminderDatetime(),
            onDismiss = { showReminderEditor = false },
            onConfirm = { newDatetime ->
                showReminderEditor = false
                onUpdate(
                    note.copy(
                        hasReminder = true,
                        reminderDatetime = newDatetime
                    )
                )
                ReminderScheduler.scheduleReminder(
                    context = context,
                    noteId = note.id,
                    title = note.title,
                    content = note.structuredContent.ifBlank { note.rawText },
                    reminderDatetime = newDatetime
                )
                onShowMessage("Нагадування перенесено на $newDatetime")
            },
            onDeleteReminder = {
                showReminderEditor = false
                onUpdate(
                    note.copy(
                        hasReminder = false,
                        reminderDatetime = null
                    )
                )
                ReminderScheduler.cancelReminder(context, note.id)
            }
        )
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
        formatType == "CHECKLIST" || lines.any {
            it.startsWith("-- ") ||
                it.startsWith("- [ ] ") ||
                it.startsWith("- [x] ") ||
                it.startsWith("- [X] ")
        }
    }

    if (!isChecklist) {
        Text(content, fontSize = 16.sp)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEachIndexed { index, line ->
            val isChecked = line.startsWith("- [x] ") || line.startsWith("- [X] ")
            val isUncheckedCheckbox = line.startsWith("-- ") || line.startsWith("- [ ] ")
            val isPlainListItem = formatType == "CHECKLIST" && (line.startsWith("- ") || line.startsWith("* ")) && !isChecked && !isUncheckedCheckbox

            if (isChecked || isUncheckedCheckbox || isPlainListItem) {
                val itemText = when {
                    line.startsWith("- [x] ") || line.startsWith("- [X] ") -> line.substring(6)
                    line.startsWith("- [ ] ") -> line.substring(6)
                    line.startsWith("-- ") -> line.substring(3)
                    else -> line.substring(2)
                }
                val toggleLine = {
                    val updatedLines = lines.toMutableList()
                    updatedLines[index] = if (isChecked) "-- $itemText" else "- [x] $itemText"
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
