import os
import re
import json
import ssl
import time
import asyncio
from datetime import date, datetime, timedelta
from typing import Literal, Optional, List
from zoneinfo import ZoneInfo
from fastapi import FastAPI, HTTPException, status
from pydantic import BaseModel, Field, model_validator
from dotenv import load_dotenv
from google import genai
from google.genai import types

load_dotenv()

app = FastAPI(
    title="MindNotes AI Backend",
    version="1.0.0",
    description="Backend API для обробки та структурування нотаток за допомогою AI"
)

BASE_CATEGORIES = ("Навчання", "Робота", "Покупки", "Особисте", "Плани", "Здоров'я")

# --- Pydantic моделі ---
class NoteAnalyzeRequest(BaseModel):
    text: str = Field(
        ...,
        min_length=3,
        max_length=2000,
        description="Неструктурований текст нотатки від користувача",
        examples=["В п'ятницю о 16:00 треба купити молоко та доробити лабораторну"]
    )
    client_datetime: Optional[str] = Field(
        default=None,
        description="Локальні дата та час пристрою користувача у форматі 'YYYY-MM-DD HH:MM'",
        examples=["2026-12-03 14:30"]
    )
    timezone: Optional[str] = Field(
        default=None,
        description="IANA-ідентифікатор часового поясу пристрою користувача",
        examples=["Europe/Kyiv"]
    )
    custom_categories: Optional[List[str]] = Field(
        default=None,
        description="Користувацькі категорії (теми), які AI може обрати замість базових",
        examples=[["Спорт", "Подорожі"]]
    )

class NoteAnalyzeResponse(BaseModel):
    id: int
    title: str
    category: str
    priority: str = "MEDIUM"  # HIGH, MEDIUM, LOW
    format_type: str  # TEXT, CHECKLIST, BULLET_LIST
    structured_content: str
    has_reminder: bool
    reminder_datetime: Optional[str] = None
    reminder_status: Literal["none", "ready", "needs_time"] = "none"
    reminder_date: Optional[str] = None
    reasoning: str

    @model_validator(mode="after")
    def validate_reminder_contract(self) -> "NoteAnalyzeResponse":
        if self.reminder_status == "none":
            if self.has_reminder or self.reminder_datetime is not None or self.reminder_date is not None:
                raise ValueError("reminder_status='none' вимагає has_reminder=False, reminder_datetime=None, reminder_date=None")
        elif self.reminder_status == "ready":
            if not self.has_reminder or not self.reminder_datetime or self.reminder_date is not None:
                raise ValueError("reminder_status='ready' вимагає has_reminder=True, валідний reminder_datetime та reminder_date=None")
            try:
                datetime.strptime(self.reminder_datetime, "%Y-%m-%d %H:%M")
            except ValueError as exc:
                raise ValueError("reminder_datetime має бути реальною датою у форматі YYYY-MM-DD HH:MM") from exc
        elif self.reminder_status == "needs_time":
            if self.has_reminder or self.reminder_datetime is not None or not self.reminder_date:
                raise ValueError("reminder_status='needs_time' вимагає has_reminder=False, reminder_datetime=None та валідний reminder_date")
            try:
                datetime.strptime(self.reminder_date, "%Y-%m-%d")
            except ValueError as exc:
                raise ValueError("reminder_date має бути реальною датою у форматі YYYY-MM-DD") from exc
        return self

class BatchNoteAnalyzeResponse(BaseModel):
    items: list[NoteAnalyzeResponse] = Field(min_length=1)

# --- Fallback NLP функція (офлайн/без API ключа) ---
def resolve_reference_now(client_datetime: Optional[str], timezone_name: Optional[str]) -> datetime:
    """Повертає локальний час клієнта як опорну точку для відносних дат."""
    tz: Optional[ZoneInfo] = None
    if timezone_name:
        try:
            tz = ZoneInfo(timezone_name)
        except Exception:
            tz = None

    if client_datetime:
        try:
            parsed = datetime.strptime(client_datetime, "%Y-%m-%d %H:%M")
            if tz is not None:
                parsed = parsed.replace(tzinfo=tz)
            return parsed
        except (ValueError, TypeError):
            pass

    if tz is not None:
        return datetime.now(tz)

    return datetime.now(ZoneInfo("Europe/Kyiv"))


_REMINDER_INTENT_TOKENS = (
    "нагадай", "нагадати", "нагадайте", "нагадування", "нагадуванням", "не забути", "не забудь"
)
_WEEKDAYS_UK = {
    "понеділок": 0,
    "вівторок": 1,
    "середа": 2,
    "середу": 2,
    "четвер": 3,
    "п'ятниця": 4,
    "п'ятницю": 4,
    "п’ятниця": 4,
    "п’ятницю": 4,
    "субота": 5,
    "суботу": 5,
    "неділя": 6,
    "неділю": 6,
}
_DURATION_MINUTES_RE = re.compile(r"через\s+(\d+)\s+(?:хв|хвилин[аиу]?|хвилину)")
_DURATION_HOURS_RE = re.compile(r"через\s+(\d+)\s+(?:год|годин[аиу]?|годину)")
_EXPLICIT_DATE_RE = re.compile(r"(?<![\d.])(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?(?![\d.])")
_TIME_WITH_MINUTES_RE = re.compile(r"(?:о|об|в|на)?\s*(\d{1,2})[:.](\d{2})", re.IGNORECASE)
_TIME_HOUR_ONLY_RE = re.compile(r"(?:о|об)\s*(\d{1,2})(?:\s*год)?(?![\d.:])", re.IGNORECASE)
_TIME_PREFIX_RE = re.compile(r"(?:^|\s)(?:о|об|в|на)$", re.IGNORECASE)


def _has_reminder_intent(lower_text: str) -> bool:
    return any(
        re.search(rf"(?<![^\W\d_]){re.escape(token)}(?![^\W\d_])", lower_text, re.UNICODE)
        for token in _REMINDER_INTENT_TOKENS
    )


def _next_weekday(today: date, target_weekday: int) -> date:
    days_ahead = (target_weekday - today.weekday()) % 7
    if days_ahead == 0:
        days_ahead = 7
    return today + timedelta(days=days_ahead)


def _extract_candidate_dates(text: str, lower_text: str, today: date) -> tuple[list[date], list[tuple[int, int]]]:
    """Повертає список унікальних розпізнаних дат та span-и числових дат для виключення з пошуку часу."""
    found_dates: list[date] = []
    date_spans: list[tuple[int, int]] = []

    cleaned_for_relative = lower_text
    if re.search(r"(?<![^\W\d_])післязавтра(?![^\W\d_])", cleaned_for_relative, re.UNICODE):
        found_dates.append(today + timedelta(days=2))
        cleaned_for_relative = re.sub(r"(?<![^\W\d_])післязавтра(?![^\W\d_])", " ", cleaned_for_relative, flags=re.UNICODE)
    if re.search(r"(?<![^\W\d_])завтра(?![^\W\d_])", cleaned_for_relative, re.UNICODE):
        found_dates.append(today + timedelta(days=1))
    if re.search(r"(?<![^\W\d_])сьогодні(?![^\W\d_])", cleaned_for_relative, re.UNICODE):
        found_dates.append(today)

    for weekday_word, weekday_idx in _WEEKDAYS_UK.items():
        if re.search(rf"(?<![^\W\d_]){re.escape(weekday_word)}(?![^\W\d_])", lower_text, re.UNICODE):
            candidate = _next_weekday(today, weekday_idx)
            if candidate not in found_dates:
                found_dates.append(candidate)

    for match in _EXPLICIT_DATE_RE.finditer(text):
        prefix = text[:match.start()].rstrip()
        if _TIME_PREFIX_RE.search(prefix):
            continue
        day_val = int(match.group(1))
        month_val = int(match.group(2))
        year_str = match.group(3)
        has_year = bool(year_str)
        year_val = int(year_str) if has_year else today.year
        try:
            parsed_date = date(year_val, month_val, day_val)
        except ValueError:
            continue
        if not has_year and parsed_date < today:
            parsed_date = date(year_val + 1, month_val, day_val)
        date_spans.append(match.span())
        if parsed_date not in found_dates:
            found_dates.append(parsed_date)

    return found_dates, date_spans


def _extract_time_from_text(text: str, date_spans: list[tuple[int, int]]) -> Optional[tuple[int, int]]:
    masked = text
    for start, end in sorted(date_spans, reverse=True):
        masked = masked[:start] + (" " * (end - start)) + masked[end:]

    for match in _TIME_WITH_MINUTES_RE.finditer(masked):
        hour, minute = int(match.group(1)), int(match.group(2))
        if 0 <= hour <= 23 and 0 <= minute <= 59:
            return hour, minute

    for match in _TIME_HOUR_ONLY_RE.finditer(masked):
        hour = int(match.group(1))
        if 0 <= hour <= 23:
            return hour, 0

    return None


def _resolve_local_reminder(
    text: str,
    lower_text: str,
    reference_now: datetime,
) -> tuple[str, bool, Optional[str], Optional[str]]:
    """Розпізнає нагадування за єдиним контрактом (reminder_status, has_reminder, reminder_datetime, reminder_date)."""
    ref_naive = reference_now.replace(tzinfo=None)

    minutes_match = _DURATION_MINUTES_RE.search(lower_text)
    if minutes_match:
        minutes = int(minutes_match.group(1))
        if minutes > 0:
            target = ref_naive + timedelta(minutes=minutes)
            return "ready", True, target.strftime("%Y-%m-%d %H:%M"), None

    hours_match = _DURATION_HOURS_RE.search(lower_text)
    if hours_match:
        hours = int(hours_match.group(1))
        if hours > 0:
            target = ref_naive + timedelta(hours=hours)
            return "ready", True, target.strftime("%Y-%m-%d %H:%M"), None

    found_dates, date_spans = _extract_candidate_dates(text, lower_text, ref_naive.date())
    parsed_time = _extract_time_from_text(text, date_spans)

    if len(found_dates) > 1:
        return "none", False, None, None

    if len(found_dates) == 1 and parsed_time is not None:
        target = datetime(
            found_dates[0].year,
            found_dates[0].month,
            found_dates[0].day,
            parsed_time[0],
            parsed_time[1],
        )
        if target > ref_naive:
            return "ready", True, target.strftime("%Y-%m-%d %H:%M"), None
        return "none", False, None, None

    if len(found_dates) == 0 and parsed_time is not None:
        today_candidate = datetime(
            ref_naive.year,
            ref_naive.month,
            ref_naive.day,
            parsed_time[0],
            parsed_time[1],
        )
        target = today_candidate if today_candidate > ref_naive else today_candidate + timedelta(days=1)
        return "ready", True, target.strftime("%Y-%m-%d %H:%M"), None

    if len(found_dates) == 1 and parsed_time is None:
        if _has_reminder_intent(lower_text) and found_dates[0] >= ref_naive.date():
            return "needs_time", False, None, found_dates[0].strftime("%Y-%m-%d")
        return "none", False, None, None

    return "none", False, None, None


# def local_analyze(
#     text: str,
#     custom_categories: Optional[List[str]] = None,
#     reference_now: Optional[datetime] = None,
# ) -> NoteAnalyzeResponse:
#     lower = text.lower()
#     ref_now = reference_now or resolve_reference_now(None, None)
#
#     # Визначення категорії
#     category = "Особисте"
#     matched_custom = next(
#         (
#             name.strip()
#             for name in (custom_categories or [])
#             if name and name.strip() and name.strip().lower() in lower
#         ),
#         None,
#     )
#     if matched_custom:
#         category = matched_custom
#     elif any(w in lower for w in ["купити", "магазин", "молоко", "хліб", "ціна"]):
#         category = "Покупки"
#     elif any(w in lower for w in ["лабораторн", "пара", "універ", "викладач", "сесія", "іспит"]):
#         category = "Навчання"
#     elif any(w in lower for w in ["проєкт", "мітинг", "зустріч", "дедлайн", "робота", "звіт"]):
#         category = "Робота"
#     elif any(w in lower for w in ["тренування", "зал", "лікар", "аптека"]):
#         category = "Здоров'я"
#
#     # Форматування списку
#     lines = [item.strip() for item in re.split(r"[,;\n]", text) if item.strip()]
#     action_keywords = (
#         "задачі", "завдання", "плани", "треба", "потрібно",
#         "зробити", "купити", "написати", "здати", "підготувати"
#     )
#     has_action_intent = any(kw in lower for kw in action_keywords)
#     is_checklist_category = category in ("Покупки", "Плани", "Робота", "Навчання")
#     if len(lines) >= 2 or (has_action_intent and (len(lines) >= 2 or is_checklist_category or len(lines) == 1)):
#         format_type = "CHECKLIST"
#         structured_content = "\n".join(f"- [ ] {l.capitalize()}" for l in lines)
#     else:
#         format_type = "TEXT"
#         structured_content = text.strip()
#
#     title = " ".join(text.split()[:4]).capitalize()
#     reminder_status, has_reminder, reminder_datetime, reminder_date = _resolve_local_reminder(
#         text, lower, ref_now
#     )
#
#     return NoteAnalyzeResponse(
#         title=title,
#         category=category,
#         priority="HIGH" if any(w in lower for w in ["терміново", "важливо", "дедлайн", "аварійно", "негайно"]) else ("LOW" if category == "Покупки" else "MEDIUM"),
#         format_type=format_type,
#         structured_content=structured_content,
#         has_reminder=has_reminder,
#         reminder_datetime=reminder_datetime,
#         reminder_status=reminder_status,
#         reminder_date=reminder_date,
#         reasoning="Оброблено локальним евристичним рушієм бекенду"
#     )
#

# --- Ендпоінти ---
@app.get("/health", status_code=status.HTTP_200_OK)
def health_check():
    """Перевірка працездатності сервера"""
    return {"status": "ok", "service": "mindnotes-backend"}


MODEL_CASCADE = (
    "gemini-2.5-flash",
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    "gemini-2.5-flash-lite",
)
MODEL_TIMEOUT_SECONDS = 60
MODEL_TIMEOUT_MS = int(MODEL_TIMEOUT_SECONDS * 1000)
CASCADE_TOTAL_BUDGET_SECONDS = 90


def _is_non_transient_gemini_error(exc: Exception) -> bool:
    """Network/DNS/SSL failures and invalid credentials cannot be fixed by
    trying another model, so the cascade should stop immediately."""
    if isinstance(exc, (OSError, ConnectionError, TimeoutError, asyncio.TimeoutError, ssl.SSLError)):
        return True

    error_name = type(exc).__name__.lower()
    if any(
        token in error_name
        for token in ("connecterror", "connecttimeout", "readtimeout", "timeout", "networkerror", "proxyerror")
    ):
        return True

    code = getattr(exc, "code", None) or getattr(exc, "status_code", None)
    code_text = str(code).lower() if code is not None else ""
    if "401" in code_text or "unauthenticated" in code_text:
        return True

    message = str(exc).lower()
    if any(token in message for token in ("api_key_invalid", "api key not valid", "401 unauthorized", "unauthenticated")):
        return True
    if "invalid_argument" in message and any(token in message for token in ("api key", "api_key", "key")):
        return True
    return False


def prepare_analysis_input(request: NoteAnalyzeRequest) -> tuple[str, list[str], datetime]:
    """Валідує вхідний текст, нормалізує користувацькі категорії та визначає опорний час."""
    clean_text = request.text.strip()
    if not clean_text:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Текст нотатки не може бути порожнім"
        )
    custom_categories = [
        name.strip()
        for name in (request.custom_categories or [])
        if name and name.strip()
    ][:50]
    reference_now = resolve_reference_now(request.client_datetime, request.timezone)
    return clean_text, custom_categories, reference_now


def build_analysis_prompt(
    clean_text: str,
    reference_now: datetime,
    timezone_name: Optional[str],
    custom_categories: list[str],
) -> str:
    """Формує інструкцію для Gemini з контрактом статусів нагадування."""
    now_str = reference_now.strftime("%Y-%m-%d %H:%M (%A)")
    custom_categories_hint = ""
    if custom_categories:
        custom_categories_hint = (
            "\n        Користувацькі категорії (теми): "
            + ", ".join(f'"{name}"' for name in custom_categories)
            + ". Обирай одну з них лише тоді, коли текст справді відповідає її темі; "
            "інакше використовуй базову категорію з цього списку: {BASE_CATEGORIES}"
        )

    return f"""
        Ти — аналізатор нотаток.
        Поточний реальний час та дата на пристрої користувача: {now_str} (часовий пояс: {timezone_name or "Europe/Kyiv"}).
        Усі відносні дати ("завтра", "у п'ятницю", "післязавтра", "через 30 хвилин") розраховуй виключно відносно цієї поточної дати!
        {custom_categories_hint}

        Оброби цей текст:
        "{clean_text}"

        Правила вибору категорії (category — суворий пріоритет):
        - ПРІОРИТЕТ 1 (Користувацькі категорії): Спочатку обов'язково перевір, чи підходить текст нотатки за змістом або темою до однієї з користувацьких категорій (якщо вони передані вище). Якщо є хоча б дотичний тематичний зв'язок — ОБОВ'ЯЗКОВО обирай користувацьку категорію, навіть якщо нотатка одночасно підходить під вбудовану.
        - ПРІОРИТЕТ 2 (Вбудовані категорії): Обирай одну зі стандартних категорій ("Навчання", "Робота", "Покупки", "Особисте", "Плани", "Здоров'я") ТІЛЬКИ тоді, коли користувацьких категорій немає або жодна з них не стосується змісту нотатки.
        - Повертай точну назву обраної категорії без зміни регістру чи слів.

        Правила форматування (format_type та structured_content):
        - Використовуй format_type = "CHECKLIST" (кожен пункт з нового рядка у форматі `- [ ] <пункт>`) для покупок, задач, завдань, справ, планів, to-do, робочих/навчальних кроків або дій, які можна виконати.
        - Використовуй format_type = "TEXT" для оповідних думок, ідей або поодиноких недієвих тверджень.
        - Використовуй format_type = "BULLET_LIST" для довідкових списків без дій.

        Правила визначення нагадування (СУВОРИЙ КОНТРАКТ):
        - НІКОЛИ не вигадуй час за замовчуванням (наприклад 09:00 чи 10:00), якщо користувач не вказав годину або відносну тривалість!
        - "ready": є намір нагадування/запланованої дії І є точний майбутній час або повна відносна тривалість ("о 15:30", "через 30 хвилин"). Тоді: reminder_status="ready", has_reminder=true, reminder_datetime="YYYY-MM-DD HH:MM", reminder_date=null.
        - "needs_time": є одна однозначно визначена дата, а з контексту зрозуміло, що користувач планує дію, має зобов’язання або хоче отримати нагадування. Обирай цей стан, якщо для планування потрібен точний час, а його пропущено або описано приблизно ("вранці", "після обіду", "увечері"). Слова "нагадай", "нагадати" та "постав нагадування" підсилюють висновок. Дію також може виражати формулювання на кшталт "треба здати", "маю забрати" або "подзвонити завтра". Звичайна згадка дати без дії або наміру нагадати відповідає "none".
        Тоді: reminder_status="needs_time", has_reminder=false, reminder_datetime=null, reminder_date="YYYY-MM-DD".
        - Ніколи не налаштовуй reminder_datetime щоб воно було раніше ніж час користувача на даний момент: {now_str}
        Приклад користувач планує задачу наприклад на понеділок, а сьогодні вівторок, середа, четвер, п'ятниця, субота або неділя, то треба налаштовувати нагадування на найближчий у майбутньому понеділок, так само і з будь яким іншим днем тижня
        Якщо користувач пише що у нього якийсь план або задача на час який вже пройшов цього дня, вважай це тим що він планує це на цей же день наступного тижня
        Наприклад: (Сьогодні вівторок 18:00) "У вівторок треба о другій дня допомогти бабусі з її велосипедом". Ти маєш створити нагадування на НАСТУПНИЙ вівторок на цей же час

        - "Завтра треба здати звіт" → "needs_time", reminder_date — завтрашня дата.
        - "Завтра ввечері подзвонити мамі" → "needs_time", reminder_date — завтрашня дата.
        - "Побачив гарного кота на вулиці" → "none".        - "none": звичайна нотатка (навіть якщо згадано дату, напр. "Завтра вихідний", "15.12 день народження у друга"), або запит нагадування без дати / з суперечливими датами. Тоді: reminder_status="none", has_reminder=false, reminder_datetime=null, reminder_date=null.

        Приклади:
        1) "Сьогодні почуваю себе погано, напевно захворів" -> reminder_status="none", has_reminder=false, reminder_datetime=null, reminder_date=null.
        2) "Нагадай завтра здати звіт" -> reminder_status="needs_time", has_reminder=false, reminder_datetime=null, reminder_date="YYYY-MM-DD" (завтрашня дата).
        3) "Нагадай завтра о 15:30 здати звіт" -> reminder_status="ready", has_reminder=true, reminder_datetime="YYYY-MM-DD 15:30", reminder_date=null.
        4) "Через 30 хвилин випити воду" -> reminder_status="ready", has_reminder=true, reminder_datetime="YYYY-MM-DD HH:MM" (+30 хв), reminder_date=null.


        Під час обробки запиту, якщо текст/задачі/список не можна охарактеризувати однією категорією, ти маєш розділити його на блоки по різним категоріям та створити на кожну відповідну категорію нотатку з відповідною частиною тексту яку необхідно обробити

        Приклад 1: На четвер треба дочитати «Захара Беркута» й вибрати дві цитати для обговорення. Одну я вже позначив олівцем, тільки не пам’ятаю сторінку. На зворотному шляху зайду в магазин по молоко, банани й корм для кота. Ще хочу записати ідею для коміксу, поки пам’ятаю. У ньому кіт щоночі приносить додому ключ, а одного ранку господар помічає у квартирі зайві двері. І нагадай ввечері написати Марку й запитати, чи підемо в суботу на скеледром.
        Категорії(якщо такі наявні в списках доступних категорій наведених вище): Навчання, Покупки, Ідеї, Плани

        Приклад 2: З історії на четвер треба підготувати розповідь про одну стару будівлю нашого міста. Я вибрав вокзал і вже знайшов фото, але ще треба з’ясувати, коли добудували другий поверх. Дорогою додому зайду в магазин по хліб, яблука й батарейки для мишки. Яблук візьму побільше, бо тато хоче спекти пиріг. А на суботу ми з друзями домовилися поїхати електричкою до озера. Треба глянути, коли їде остання назад, і скинути час у наш чат.
        Категорії: Навчання, Покупки, Плани

        Приклад 3: На зміні в книгарні треба перевірити коробку з новими коміксами. За накладною їх дванадцять, а на полицю вчора виставили тільки десять. Коли закінчу, маю написати адміністраторці, скільки примірників знайшлося. З англійської треба записати хвилинну розповідь про книжку, яку я порадив би другу. Текст уже є в зошиті, лишилося потренувати вимову й записати голосове. А ввечері хочемо з братом сходити в кіно. Він звільниться о сьомій, тож подивись, які сеанси починаються пізніше.
        Категорії: Робота, Навчання, Плани

        Кожна окрема нотатка за категорією має мати свій окремий час (за наявності, якщо треба виставити час у нотатку де багато завдань пов'язаних з часом то постав найближчий час з наявних), та в цілому всі вони мають бути оброблені за однаковими правилами описаними вище


        Поверни JSON у такій структурі, (кожна окремо визначена категорія це новий айтем, у якого айді на 1 більше за попередній):
        {{
            "items": [
                {{
                "id": "айді в форматі інт починаючи з 1"
                "title": "Короткий заголовок (3-5 слів)",
                "category": "точна назва підходящої користувацької категорії або одна з базових категорій",
                "priority": "HIGH" | "MEDIUM" | "LOW",
                "format_type": "CHECKLIST" | "BULLET_LIST" | "TEXT",
                "structured_content": "відформатований текст списком або абзацами",
                "has_reminder": "true чи false",
                "reminder_datetime": "YYYY-MM-DD HH:MM" або null,
                "reminder_status": "none" | "ready" | "needs_time",
                "reminder_date": "YYYY-MM-DD" або null,
                "reasoning": "коротке пояснення українською мовою"
                }},
            ]
        }}
        """


def validate_and_build_response(
    data: dict,
    reference_now: datetime,
    allowed_categories: set[str],
) -> NoteAnalyzeResponse:
    """Перевіряє відповідь моделі на відповідність контракту нагадувань і часовим межам."""
    if not isinstance(data, dict):
        raise ValueError("Відповідь моделі не є JSON-об'єктом")

    normalized = dict(data)
    if normalized.get("category") not in allowed_categories:
        normalized["category"] = "Особисте"

    response = NoteAnalyzeResponse(**normalized)
    ref_naive = reference_now.replace(tzinfo=None)

    if response.reminder_status == "ready":
        parsed_dt = datetime.strptime(response.reminder_datetime, "%Y-%m-%d %H:%M")
        if parsed_dt <= ref_naive:
            raise ValueError(f"reminder_datetime має бути в майбутньому відносно reference_now час зараз: {ref_naive}, час нагадування: {parsed_dt}")
    elif response.reminder_status == "needs_time":
        parsed_date = datetime.strptime(response.reminder_date, "%Y-%m-%d").date()
        if parsed_date < ref_naive.date():
            raise ValueError("reminder_date не може бути в минулому відносно reference_now")

    return response


async def invoke_gemini_cascade(
    prompt: str,
    api_key: str,
    reference_now: datetime,
    allowed_categories: set[str],
) -> tuple[Optional[NoteAnalyzeResponse], list[str]]:
    """Виконує каскадний виклик Gemini в межах обмеженого часового бюджету."""
    failures: list[str] = []
    cascade_started_at = time.monotonic()

    try:
        client = genai.Client(
            api_key=api_key,
            http_options=types.HttpOptions(timeout=MODEL_TIMEOUT_MS),
        )
        for model_name in MODEL_CASCADE:
            elapsed = time.monotonic() - cascade_started_at
            remaining_budget = CASCADE_TOTAL_BUDGET_SECONDS - elapsed
            if remaining_budget <= 0:
                break

            try:
                response = await asyncio.wait_for(
                    client.aio.models.generate_content(
                        model=model_name,
                        contents=prompt,
                        config=types.GenerateContentConfig(
                            response_mime_type="application/json",
                            temperature=0.2,
                        ),
                    ),
                    timeout=min(MODEL_TIMEOUT_SECONDS, remaining_budget),
                )

                data = json.loads(response.text)

                if not isinstance(data, dict) or not isinstance(data.get("items"), list):
                    raise ValueError("Gemini response must contain an items array")


                validated = []
                for index, item in enumerate(data['items'], start=1):
                    if not isinstance(item,dict):
                        raise ValueError(f'Item {index} must be an object')

                    item_with_id = {**item, "id": index}
                    validated.append(
                        validate_and_build_response(
                            item_with_id, reference_now, allowed_categories
                        )
                    )


                return BatchNoteAnalyzeResponse(items=validated), failures
            except Exception as e:
                failures.append(f"{model_name} — {type(e).__name__}: {e}".rstrip(": "))
                if _is_non_transient_gemini_error(e):
                    break
                continue
    except Exception as e:
        failures.append(f"Клієнт Gemini — {type(e).__name__}: {e}".rstrip(": "))

    return None, failures


@app.post("/api/v1/notes/analyze", response_model=BatchNoteAnalyzeResponse, status_code=status.HTTP_200_OK)
async def analyze_note(request: NoteAnalyzeRequest):
    """Основний ендпоінт для структурування нотатки через AI"""
    clean_text, custom_categories, reference_now = prepare_analysis_input(request)
    api_key = (os.getenv("GEMINI_API_KEY") or "").strip()

    if not api_key:
        print("NO API KEY")

    prompt = build_analysis_prompt(clean_text, reference_now, request.timezone, custom_categories)
    allowed_categories = set(BASE_CATEGORIES) | set(custom_categories)
    ai_response, failures = await invoke_gemini_cascade(prompt, api_key, reference_now, allowed_categories)

    if ai_response is None:
        for failure in failures:
            print(failure)  # Діагностика в локальній консолі Uvicorn
        raise HTTPException(
            status_code=502,
            detail="Не вдалося отримати коректну відповідь Gemini",
        )
    return ai_response


#     try:
#         fallback = local_analyze(clean_text, custom_categories, reference_now)
#     except Exception as fallback_error:
#         failures.append(f"Локальний аналіз — {type(fallback_error).__name__}: {fallback_error}".rstrip(": "))
#         fallback = NoteAnalyzeResponse(
#             title=" ".join(clean_text.split()[:4]).capitalize(),
#             category="Особисте",
#             priority="MEDIUM",
#             format_type="TEXT",
#             structured_content=clean_text,
#             has_reminder=False,
#             reminder_datetime=None,
#             reminder_status="none",
#             reminder_date=None,
#             reasoning="Локальний аналіз недоступний; збережено сирий текст.",
#         )
    return with_diagnostics(fallback)
