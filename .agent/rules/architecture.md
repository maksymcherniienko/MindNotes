---
trigger: model_decision
description: Архітектура Android/FastAPI, схема Room БД, потік даних та активні технічні обмеження.
---
# Архітектура та технічні обмеження

## Компоненти
- **Android UI (Jetpack Compose, portrait-locked):**
  - `MainActivity`: `android:screenOrientation="portrait"`, `windowSoftInputMode="adjustResize"`, `enableEdgeToEdge()`, обробка deep-link (`EXTRA_OPEN_NOTE_ID`, `EXTRA_OPEN_RESCHEDULE_DIALOG`).
  - `MainScreen`: `Scaffold` + `NavigationBar` (ховається при відкритій клавіатурі `isImeVisible` + `consumeWindowInsets(paddingValues)` і `imePadding()`), вкладки `Створити нотатку` / `Усі нотатки`, `BackHandler` (`NoteDetailScreen` → `selectionMode` → `CREATE_NOTE`).
  - Створення нотатки: кнопка `Аналізувати...` (AI-аналіз з fallback на `LocalNoteAnalyzer`), розділений ряд дій `Без аналізу` (пряме збереження зі статусом `Готово` та категорією `Без категорії`) і `В чергу` (статус `Очікує`); дворівневий тактильний відгук (`CONFIRM`/`VIRTUAL_KEY` для аналізу, `CLOCK_TICK` для перемикання вкладок); висококонтрастні рамки кнопок прев'ю у темній темі (`Color(0xFFD0D5DD)`).
  - `AllNotesScreen`: пошук, синхронізований дворядковий горизонтальний скрол категорій (`horizontalScroll(categoriesScrollState)` — вбудовані вгорі, користувацькі + кнопка `+` ширини чіпа `Усі` знизу), довге натискання на користувацьку категорію відкриває `DropdownMenu` (`Редагувати` / `Видалити` з підтвердженням), `LazyVerticalStaggeredGrid`, multi-select.
  - `NoteDetailScreen`: перегляд/редагування заголовка, тексту, категорії (вбудовані + користувацькі), пріоритету, нагадувань (`ReminderEditDialog`) та мітки `Відредаговано: ...` (`updatedAt`); редагування чернетки з прев'ю AI; `continueChecklistOnEnter` (автопродовження `-- `, сумісність з `- [ ] ` / `- [x] `).
  - `FormattedNoteContent` (інтерактивні чеклісти з нормалізацією знятих пунктів у `-- `), `NoteQueueCard`, `StatusBadge`, `SnackbarHost`. Стан аналізу: `sealed class UiState` (`Idle`, `Loading`, `Success`, `Error`).
- **Custom Categories (`SharedPreferences`):** `CustomCategoryStore` (`"mindnotes_prefs"`, ключ `"custom_categories"`) зберігає `CustomCategory(name, iconKey)` у JSON; `CategoryIconPalette` надає фіксовану палітру з 12 іконок `material-icons-core` і snapshot-реєстр для синхронного відображення.
- **Android Notifications & Alarms (`ReminderScheduler.kt`):** `ReminderScheduler` (`AlarmManager` exact/inexact + `NotificationChannel`), `ReminderReceiver` (публікація сповіщень з deep-link `EXTRA_OPEN_NOTE_ID` та кнопками дій: ліва `+10 хв` — broadcast `ACTION_SNOOZE_10M`, права `Інший час` — deep-link `EXTRA_OPEN_RESCHEDULE_DIALOG`), `BootReceiver` (`BOOT_COMPLETED` перепланування з Room). Дозволи в `AndroidManifest.xml`: `INTERNET`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`.
- **Android Persistence (Room SQLite v4 + KSP2):**
  - `NoteEntity` (таблиця `notes`): `id`, `rawText`, `status`, `title`, `category`, `priority`, `formatType`, `structuredContent`, `hasReminder`, `reminderDatetime`, `reasoning`, `createdAt`, `updatedAt: Long?`.
  - `NoteDao`: `insert`, `getAllNotes(): Flow<List<NoteEntity>>` (`ORDER BY createdAt DESC`), `getNoteById`, `delete`, `update`, `updateCategoryName(oldCategory, newCategory)`.
  - `AppDatabase`: Singleton (`getInstance`, `version = 4`, `fallbackToDestructiveMigration(dropAllTables = true)`).
- **Android Network & Offline Fallback:** `callBackendApi` (`HttpURLConnection` у `Dispatchers.IO`, connect timeout: 5s, read timeout: 15s, передає `text`, `client_datetime`, `timezone`, `custom_categories`) + `LocalNoteAnalyzer.kt` (локальний евристичний аналізатор на пристрої при недоступності бекенду/мережі).
- **Backend (`backend/main.py`):** FastAPI + Pydantic DTOs (`NoteAnalyzeRequest`, `NoteAnalyzeResponse`), каскад `google.genai` + резервний `local_analyze`.
- **Backend entrypoint (`backend/app.py`):** монтує Gradio UI на `/` через `gr.mount_gradio_app(...)`, зберігаючи маршрути FastAPI (`/health`, `/api/v1/notes/analyze`); запуск через `uvicorn` на порту `GRADIO_SERVER_PORT` (типово 7860).

Під час аналізу головного поля кнопка «Відмінити» викликає AnalysisViewModel.cancelAnalysis(). Редактор повертає фокус, зберігає поточний текст і показує снекбар «Аналіз скасовано». При звичайному відкритті MainScreen запитує дозволи нагадувань. UI-тест головного поля вимикає цей початковий запит через `requestReminderPermissionsOnEntry = false`. Мережевий адаптер закриває активне з’єднання, а ViewModel відкидає результат скасованої корутини.

## Потік даних
~~~text
MainScreen → AnalysisViewModel → AnalyzeNote → NoteRepository
  └─► POST /api/v1/notes/analyze (Dispatchers.IO, + custom_categories)
        ├─► [GEMINI_API_KEY є] ─► Gemini cascade ─► JSON
        ├─► [Збій / без ключа] ─► backend local_analyze ─► JSON
        └─► [Мережа / сервер недоступний] ─► LocalNoteAnalyzer (on-device) ─► AnalyzedNote
  └─► UiState.Success ─► прев’ю ─► підтвердження збереження ─► NoteDao.insert (Room v4)
        ├─► за наявності нагадування з датою ─► ReminderScheduler.scheduleReminder
        └─► Flow ─► MainScreen ("Останні нотатки") / AllNotesScreen (LazyVerticalStaggeredGrid)

ReminderReceiver
  ├─► [Tap] ─► MainActivity (EXTRA_OPEN_NOTE_ID) ─► NoteDetailScreen
  ├─► [+10 хв / ACTION_SNOOZE_10M] ─► NoteDao.update (+10 min) ─► ReminderScheduler.scheduleReminder
  └─► [Інший час / EXTRA_OPEN_RESCHEDULE_DIALOG] ─► NoteDetailScreen ─► ReminderEditDialog
~~~

## Активні обмеження та техборг
- Хардкод продакшн-URL `https://mindnotes-agux.onrender.com/api/v1/notes/analyze` у клієнті (для локального бекенду потрібен `10.0.2.2` або інший хост).
- Аналіз головного поля використовує ViewModel та інтерфейс репозиторію. Обробка черги та запис у Room залишаються в MainScreen.
- Монолітний `backend/main.py`; відсутні `pytest`-тести бекенду.
- `local_analyze` повертає результат без нагадування. Android-аналізатор окремо розпізнає дати та час на пристрої.
- Часовий пояс залежить від коректності `client_datetime`/`timezone`, які передає клієнт; для невалідної або відсутньої дати сервер бере поточний час у переданому валідному поясі, інакше — у `Europe/Kyiv`.
