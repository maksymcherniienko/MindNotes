# 🧠 MindNotes — AI-Powered Smart Note Organizer

**MindNotes** — інтелектуальний мобільний додаток для швидкої фіксації та автоматичного впорядкування думок. Додаток перетворює неструктурований сирий текст на охайні структуровані нотатки з автоматичною категоризацією, чеклістами завдань, розпізнаванням дедлайнів та локальним збереженням на пристрої.

> **Архітектурна концепція:** *«Користувач пише, AI структурує, користувач підтверджує та зберігає»*.

Додаток розрізняє три стани нагадувань: повне нагадування (`ready`), запит нагадування з датою без часу (`needs_time` → прев'ю `«О котрій нагадати?»` з вибором часу або збереженням без нагадування) та звичайну нотатку зі згадкою дати (`none`). Активний аналіз можна скасувати з головного поля, не втрачаючи введений текст.

Джерело моделі — Google Gemini API через серверний SDK Google Gen AI. Для реального AI-аналізу потрібні мережа, чинний серверний GEMINI_API_KEY і доступна квота моделі. Передавайте ключ через змінну середовища або секрет хостингу. Ключ не потрібен Android-клієнту, локальному аналізатору та автономним тестам.

---

## 🚀 Ключові можливості

* **Швидка фіксація:** Введення вільного потоку думок (3–2000 символів), пряме збереження без AI (**«Без аналізу»**) або додавання до офлайн-черги (**«В чергу»**).
* **Автоматична категоризація та пріоритизація:** Визначення категорії, лаконічного заголовка та рівня важливості (`HIGH`, `MEDIUM`, `LOW`).
* **Власні категорії («теми»):** Створення, перейменування та видалення користувацьких категорій із вибором іконок (`material-icons-core`), синхронізованим дворядковим скролом та пріоритетом під час AI-аналізу.
* **Розумне структурування:** Інтерактивні чеклісти зі спрощеним скороченням `-- ` (сумісним із `- [ ] `) та автопродовженням списку на Enter.
* **Виявлення дедлайнів, уточнення часу і push-дії:** Розпізнавання відносного часу («завтра о 15:30», «через 30 хвилин») у формат `YYYY-MM-DD HH:MM` (`reminder_status="ready"`), запитів без години («Нагадай завтра здати звіт» → `reminder_status="needs_time"`, `reminder_date="YYYY-MM-DD"` із діалогом вибору часу без вигадування години за замовчуванням) та звичайних нотаток із датою (`reminder_status="none"`). Локальні нагадування з кнопками швидких дій **`+10 хв`** та **`Інший час`**.
* **Локальне сховище (Room SQLite v4):** Збереження нотаток на пристрої, відстеження часу редагування (`updatedAt`), пошук, сітка `LazyVerticalStaggeredGrid` та пакетне видалення.
* **Відмовостійкість (Fallback Engine):** Каскад моделей Gemini на бекенді з переходом на `local_analyze`, а при недоступності сервера/мережі — локальний аналізатор `LocalNoteAnalyzer` на пристрої.
* **Продуманий UI:** Українська локалізація (Material 3), портретна фіксація екрана, приховування нижньої навігації при відкритій клавіатурі, висококонтрастні рамки у темній темі та дворівневий тактильний відгук.

---

## 📱 Як користуватися додатком

1. **Введіть сиру думку:**
   * У текстове поле на головному екрані запишіть будь-які плани, завдання чи покупки.
2. **Оберіть дію:**
   * **«Аналізувати...»** — відправка на AI-бекенд (або локальна обробка через `LocalNoteAnalyzer`, якщо сервер недоступний).
   * **«Без аналізу»** — миттєве збереження нотатки на пристрій у категорію «Без категорії».
   * **«В чергу»** — збереження чернетки зі статусом «Очікує» для подальшої відправки.
3. **Перегляньте або відредагуйте прев'ю AI:**
   * Перевірте заголовок, категорію, чекліст і нагадування, за потреби натисніть **«Змінити»** та збережіть (**«💾 Зберегти»**).
4. **Керуйте нотатками у «Усі нотатки»:**
   * Фільтруйте за базовими чи власними категоріями (довгий тап на своїй категорії відкриває меню редагування/видалення), шукайте за текстом або утримуйте картку для пакетного видалення.

### ✍️ Чеклісти, теми та нагадування

* **Швидке створення чекліста:** наберіть `-- ` на початку рядка — Enter автоматично продовжить список новим пунктом `-- `, а Enter на порожньому пункті завершить список.
* **Інтерактивні чекбокси:** у режимі перегляду натисніть на пункт, щоб позначити його виконаним (`- [x] `) або повернути в `-- `. Коли всі пункти виконано, додаток запропонує видалити нотатку.
* **Власні категорії:** натисніть `+` у нижньому рядку фільтрів, введіть назву та оберіть іконку. При видаленні теми нотатки автоматично переносяться в «Без категорії».
* **Нагадування та сповіщення:** у сповіщенні доступні швидкі дії **`+10 хв`** (відкласти без відкриття додатку) та **`Інший час`** (одразу відкриває діалог вибору часу).
* **Довгі нотатки та клавіатура:** екрани прокручуються вертикально, а нижня панель навігації ховається, коли відкрита віртуальна клавіатура.

---

## 🛠 Технологічний стек

* **Mobile:** Android, Kotlin 2.2, Jetpack Compose, Material 3, Coroutines, Flow, `SharedPreferences` (`CustomCategoryStore`).
* **Local Database:** Room 2.7 SQLite (v4) + Google KSP2 (`com.google.devtools.ksp`).
* **Backend:** Python 3.10+, FastAPI, Pydantic, Uvicorn, Gradio (entrypoint для Hugging Face Space).
* **AI Engine:** Каскад Google Gemini (`gemini-2.5-flash`, `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite`, `gemini-2.5-flash-lite`) через `google-genai` SDK + двосторонній Fallback (`local_analyze` на бекенді + `LocalNoteAnalyzer` на пристрої).

---

## 📂 Структура репозиторію

```text
MindNotes2/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   └── java/com/example/mindnotes2/
│   │       ├── MainActivity.kt        # Compose UI, CustomCategoryStore, мережевий клієнт
│   │       ├── ReminderScheduler.kt   # AlarmManager, ReminderReceiver (+10 хв / Інший час), BootReceiver
│   │       ├── LocalNoteAnalyzer.kt   # Офлайн-аналізатор на пристрої
│   │       └── data/local/            # NoteEntity.kt, NoteDao.kt, AppDatabase.kt (Room v4)
│   └── src/androidTest/               # Інструментальні тести бази даних (NoteDaoTest)
├── backend/
│   ├── main.py                        # FastAPI (/health, /api/v1/notes/analyze), Gemini-каскад, local_analyze
│   ├── app.py                         # Точка входу: монтує Gradio UI на "/" і запускає uvicorn (порт 7860)
│   └── requirements.txt               # Залежності Python
├── AGENTS.md                          # Інструкції для AI-агентів (Codex)
├── .agents/                           # rules/ (архітектура, API, вимоги, тести) + skills/
└── README.md
```

---

## 🌐 API Ендпоінти та контракт

* `GET /health` — перевірка доступності сервісу (`200 OK`).
* `POST /api/v1/notes/analyze` — аналіз тексту нотатки. Приймає `text` (3–2000 символів), опційні `client_datetime` (`YYYY-MM-DD HH:MM`), `timezone` (IANA, напр. `Europe/Kyiv`) та `custom_categories` (`List[str]`, до 50 значень). Повертає `title`, `category`, `priority`, `format_type`, `structured_content`, `has_reminder`, `reminder_datetime`, `reminder_status` (`"none"` | `"ready"` | `"needs_time"`), `reminder_date` (`YYYY-MM-DD` або `null`), `reasoning`.

| `reminder_status` | `has_reminder` | `reminder_datetime` | `reminder_date` | Приклад вводу |
|---|---|---|---|---|
| `none` | `false` | `null` | `null` | «Завтра вихідний» |
| `ready` | `true` | `YYYY-MM-DD HH:MM` | `null` | «Нагадай завтра о 15:30 здати звіт» |
| `needs_time` | `false` | `null` | `YYYY-MM-DD` | «Нагадай завтра здати звіт» |

### Потік даних аналізу нотатки
```text
MainScreen → AnalysisViewModel → AnalyzeNote → RemoteNoteAnalysis (POST /api/v1/notes/analyze)
  ├─► [GEMINI_API_KEY є] → Gemini (30 с сумарно на всі спроби; Android: 10 с на з’єднання, 30 с на читання відповіді)
  │     └─► validate_and_build_response → JSON (none / ready / needs_time)
  ├─► [Немає ключа / збій] → backend local_analyze(reference_now) → JSON (none / ready / needs_time)
  └─► [Мережа недоступна] → Android LocalNoteAnalyzer(referenceNow) → AnalyzedNote
        ├─► ready → прев'ю з датою/часом → Save → Room + ReminderScheduler
        ├─► needs_time → «О котрій нагадати?» → TimePickerDialog (ready) або «Зберегти без нагадування» (none)
        └─► none → звичайне прев'ю → Save → Room (без будильника)
```

---

## ⚡ Інструкція з запуску та тестування

### 1. Запуск Backend (FastAPI)
1. Перейдіть у директорію бекенду та встановіть залежності:
   ```bash
   cd backend
   pip install -r requirements.txt
   ```
2. Створіть файл `.env` із ключем (опціонально; за відсутності ключа працює автономний Fallback-рушій):
   ```text
   GEMINI_API_KEY=ваш_ключ_тут
   ```
3. Запустіть сервер. Для локальної розробки лише FastAPI:
   ```bash
   uvicorn main:app --reload --host 0.0.0.0 --port 8000
   ```

   Для запуску повного застосунку з Gradio UI, змонтованим на `/` (як на Hugging Face Spaces):
   ```bash
   python app.py
   ```
   `app.py` слухає порт `GRADIO_SERVER_PORT` (типово `7860`).

### 2. Запуск Android-додатку
1. Відкрийте проєкт у Android Studio.
2. Запустіть емулятор Android (API 26+) або підключіть фізичний пристрій.
3. Натисніть кнопку **Run 'app'** (Shift + F10) або виконайте:
   ```bash
   ./gradlew installDebug
   ```
   Для локальної E2E-перевірки з оновленим FastAPI-бекендом на емуляторі (debug-збірка):
   ```bash
   ./gradlew installDebug -PMINDNOTES_DEBUG_BACKEND_URL=http://10.0.2.2:8000/api/v1/notes/analyze
   ```

### 3. Запуск тестів
* **Backend unit/API тести (`pytest`):**
  ```bash
  pytest backend/tests/test_reminder_analysis.py -v
  ```
* **Android JVM unit-тести та збірка:**
  ```bash
  ./gradlew :app:testDebugUnitTest :app:assembleDebug
  ```
* **Інструментальні тести (`NoteDaoTest`, `MainFieldAnalysisTest`):**
  * В Android Studio: правий клік на `app/src/androidTest/java/.../NoteDaoTest.kt` $\to$ **Run 'NoteDaoTest'**.
  * Або через термінал:
    ```bash
    ./gradlew :app:connectedDebugAndroidTest
    ```
* **Перевірка доступності сервера (Healthcheck):**
  * Локальний FastAPI (`uvicorn main:app`):
    ```bash
    curl http://127.0.0.1:8000/health
    ```
  * Повний застосунок через `app.py` (Gradio на `/`):
    ```bash
    curl http://127.0.0.1:7860/health
    ```            
