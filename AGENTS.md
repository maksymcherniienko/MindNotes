# MindNotes — інструкції для Codex

## Guardrails (always on)

- Виконуй лише точкові правки; не переписуй файли повністю для локальних задач.
- Не змінюй API-контракт (`POST /api/v1/notes/analyze`, DTO) без явного запиту та оновлення `.agents/rules/api-contract.md`.
- Не додавай нові залежності без необхідності.
- Не зберігай секрети (`GEMINI_API_KEY`, `.env`) у коді, промптах, тестах або Git.
- Змінюєш бізнес-логіку, схему Room БД або мережевий шар → додай/онови відповідні тести (`pytest` для `backend/`, `NoteDaoTest`/JVM-тести для `app/`).
- **Не запускай** `./gradlew`, `pytest`, лінтери та тестові набори без прямого запиту в промпті. `testing.md` — це довідка про те, які тести мають існувати і як їх запускати, а не дозвіл на запуск.
- Мережеві виклики та операції Room — виключно у `Dispatchers.IO`. UI — українською, екран зафіксований у портретній орієнтації.

## Структура проєкту

- `app/` — Android (Jetpack Compose, Room SQLite v4 + KSP2, `AlarmManager` нагадування).
- `backend/` — FastAPI (`main.py` + Gradio entrypoint `app.py`), каскад Gemini з fallback `local_analyze`.
- `.agents/rules/` — детальні правила; читай відповідний файл перед роботою в його зоні.

## Коли читати детальні правила

- Архітектура, Room-схема, потік даних, активні обмеження → `.agents/rules/architecture.md`
- Будь-які правки в `backend/**`, Gemini-каскад, JSON-контракт, таймаути → `.agents/rules/api-contract.md`
- Вимоги, формати нотаток, категорії, backlog, DoD → `.agents/rules/requirements.md`
- Пишеш або правиш тести (`*Test*`, `test_*`) → `.agents/rules/testing.md`
- Загальні guardrails вище мають пріоритет над прикладами команд у цих файлах.
