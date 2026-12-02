---
trigger: glob
glob: "**/*Test*, **/test_*"
---
# Тестування

## Команди запуску
- Backend всі тести / з покриттям: `pytest -v` | `pytest --cov=. --cov-report=term-missing`
- Backend healthcheck: `curl -X GET http://127.0.0.1:8000/health`
- Android JVM unit-тести: `./gradlew testDebugUnitTest`
- Android інструментальні тести: `./gradlew connectedDebugAndroidTest`
- Android Room DAO тести: `./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.mindnotes2.NoteDaoTest`

## Обов'язкові перевірки
- **API (`POST /api/v1/notes/analyze`):**
  - Список дій → `200 OK`, `format_type == "CHECKLIST"`, маркери `- [ ]`.
  - Часовий маркер → `has_reminder == true`, `reminder_datetime` у форматі `YYYY-MM-DD HH:MM`.
  - Суцільний текст → `format_type == "TEXT"`, абзаци через `\n\n`.
  - Невалідний ввід (`""`, `"  "`, `< 3` символів) → клієнт блокує відправку (`UiState.Error`), бекенд повертає `422`.
  - Відсутній `GEMINI_API_KEY` або таймаут → `200 OK` через `local_analyze` (без падіння у `500`).
- **Android UI & Room (`NoteDaoTest`):**
  - Помилка мережі → `UiState.Error` зі збереженням введеного тексту та кнопкою `Retry`.
  - `insert` / `getAllNotes().first()` / `delete` / збереження `priority == "HIGH"` у `Room.inMemoryDatabaseBuilder`.