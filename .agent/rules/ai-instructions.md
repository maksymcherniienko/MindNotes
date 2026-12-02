---
trigger: always_on
---
# Guardrails
- Виконуй лише точкові правки; не переписуй файли повністю для локальних задач.
- Не змінюй API-контракт (`api-contract.md`) без явного запиту та оновлення документації.
- Не додавай нові залежності без необхідності.
- Не зберігай секрети (`GEMINI_API_KEY`, `.env`) у коді, промптах або Git.
- Додавай або оновлюй тести (`pytest` / `NoteDaoTest`) при зміні бізнес-логіки чи схеми БД.
- Do NOT run builds, linters, or test suites (./gradlew, pytest) unless explicitly requested in the prompt.