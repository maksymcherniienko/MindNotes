---
trigger: model_decision
description: Архітектура Android/FastAPI, схема Room БД, потік даних та активні технічні обмеження.
---
# Архітектура та технічні обмеження

## Компоненти
- **Android UI (Jetpack Compose):** `MainScreen` (`Scaffold` + `NavigationBar` з вкладками `Створити нотатку` / `Усі нотатки`, `BackHandler` для навігації `NoteDetailScreen` → `selectionMode` → `CREATE_NOTE`), `AllNotesScreen` (`LazyVerticalStaggeredGrid`, пошук, фільтр-чіпи з іконками, multi-select), `NoteQueueCard`, `NoteDetailScreen` (перегляд/редагування заголовка, тексту, категорії, пріоритету та нагадувань; редагування чернетки з прев'ю AI перед збереженням; автопродовження пунктів чекліста `- [ ] ` на Enter у режимі редагування), `FormattedNoteContent` (інтерактивні чеклісти), `ReminderEditDialog`, `StatusBadge`, `SnackbarHost`. Стан аналізу через `sealed class UiState` (`Idle`, `Loading`, `Success`, `Error`).
- **Android Notifications & Alarms (`ReminderScheduler.kt`):** `ReminderScheduler` (`AlarmManager` exact/inexact + `NotificationChannel`), `ReminderReceiver` (публікація сповіщень з deep-link `EXTRA_OPEN_NOTE_ID`), `BootReceiver` (`BOOT_COMPLETED` перепланування з Room). Дозволи в `AndroidManifest.xml`: `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED`.
- **Android Persistence (Room SQLite v3 + KSP2):**
  - `NoteEntity` (таблиця `notes`): `id`, `rawText`, `status`, `title`, `category`, `priority`, `formatType`, `structuredContent`, `hasReminder`, `reminderDatetime`, `reasoning`, `createdAt`.
  - `NoteDao`: `insert`, `getAllNotes(): Flow<List<NoteEntity>>` (`ORDER BY createdAt DESC`), `getNoteById`, `delete`, `update`.
  - `AppDatabase`: Singleton (`getInstance`, `fallbackToDestructiveMigration`).
- **Android Network (`callBackendApi`):** `HttpURLConnection` у `Dispatchers.IO` (connect timeout: 5s, read timeout: 15s), мапінг винятків у `getReadableErrorMessage`.
- **Backend (`backend/main.py`):** FastAPI + Pydantic DTOs (`NoteAnalyzeRequest`, `NoteAnalyzeResponse`), каскад `google.genai` + резервний `local_analyze`.
- **Backend entrypoint (`backend/app.py`):** монтує Gradio UI на `/` через `gr.mount_gradio_app(...)`, зберігаючи маршрути FastAPI (`/health`, `/api/v1/notes/analyze`); запуск через `uvicorn` на порту `GRADIO_SERVER_PORT` (типово 7860).

## Потік даних
~~~text
MainScreen (UiState.Loading)
  └─► POST /api/v1/notes/analyze (Dispatchers.IO)
        ├─► [GEMINI_API_KEY є] ─► Gemini cascade ─► JSON
        └─► [Збій / без ключа] ─► local_analyze  ─► JSON
  └─► UiState.Success ─► NoteDao.insert (Room) ─► ReminderScheduler.scheduleReminder
        └─► Flow ─► MainScreen ("Останні 3") / AllNotesScreen (LazyVerticalStaggeredGrid)

ReminderReceiver (Notification Tap)
  └─► MainActivity (EXTRA_OPEN_NOTE_ID) ─► NoteDetailScreen
~~~

## Активні обмеження та техборг
- Хардкод продакшн-URL `https://mindnotes-agux.onrender.com/api/v1/notes/analyze` у клієнті (для локального бекенду потрібен `10.0.2.2` або інший хост).
- Відсутній шар `ViewModel`/`Repository` (виклики мережі та БД через `rememberCoroutineScope` у Composable).
- Монолітний `backend/main.py`; відсутні `pytest`-тести бекенду.
- `local_analyze` прив'язує час нагадувань лише до `10:00` або `now + 3h`.
- Часовий пояс залежить від коректності `client_datetime`/`timezone`, які передає клієнт; за відсутності або невалідності використовується `Europe/Kyiv`.
