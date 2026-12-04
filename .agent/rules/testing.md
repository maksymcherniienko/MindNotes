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
  - `custom_categories` → пріоритетний вибір тематичної користувацької категорії, очищення порожніх значень та ліміт до 50 елементів.
  - Невалідний ввід (`""`, `"  "`, `< 3` символів) → клієнт блокує відправку (`UiState.Error`), бекенд повертає `422`.
  - Відсутній `GEMINI_API_KEY`, мережевий збій, `401` або таймаут каскаду → `200 OK` через `local_analyze` (без падіння у `500`).
- **Android UI & Room (`NoteDaoTest`):**
  - Помилка мережі / недоступний сервер → автоперехід на `LocalNoteAnalyzer` (прев'ю `UiState.Success`), а при явному `UiState.Error` — збереження тексту та кнопка `Повторити`.
  - `insert` / `getAllNotes().first()` / `delete` / `updateCategoryName` / збереження `priority == "HIGH"` і `updatedAt` у `Room.inMemoryDatabaseBuilder`.