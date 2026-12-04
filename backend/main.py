import os
import re
import json
import ssl
import time
import asyncio
from datetime import datetime, timedelta
from typing import Optional, List
from zoneinfo import ZoneInfo
from fastapi import FastAPI, HTTPException, status
from pydantic import BaseModel, Field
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
    title: str
    category: str
    priority: str = "MEDIUM"  # HIGH, MEDIUM, LOW
    format_type: str  # TEXT, CHECKLIST, BULLET_LIST
    structured_content: str
    has_reminder: bool
    reminder_datetime: Optional[str] = None
    reasoning: str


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


def local_analyze(
    text: str,
    now: Optional[datetime] = None,
    custom_categories: Optional[List[str]] = None,
) -> NoteAnalyzeResponse:
    lower = text.lower()

    if now is None:
        now = datetime.now(ZoneInfo("Europe/Kyiv"))

    # Визначення категорії
    category = "Особисте"
    matched_custom = next(
        (
            name.strip()
            for name in (custom_categories or [])
            if name and name.strip() and name.strip().lower() in lower
        ),
        None,
    )
    if matched_custom:
        category = matched_custom
    elif any(w in lower for w in ["купити", "магазин", "молоко", "хліб", "ціна"]):
        category = "Покупки"
    elif any(w in lower for w in ["лабораторн", "пара", "універ", "викладач", "сесія", "іспит"]):
        category = "Навчання"
    elif any(w in lower for w in ["проєкт", "мітинг", "зустріч", "дедлайн", "робота"]):
        category = "Робота"
    elif any(w in lower for w in ["тренування", "зал", "лікар", "аптека"]):
        category = "Здоров'я"

    # Виявлення дати/часу
    # Динамічний розрахунок від локального часу клієнта (або сервера)
    has_reminder = False
    reminder_time = None
    if "завтра" in lower:
        target_date = now + timedelta(days=1)
        reminder_time = target_date.strftime("%Y-%m-%d 10:00")
        has_reminder = True
    elif "післязавтра" in lower:
        target_date = now + timedelta(days=2)
        reminder_time = target_date.strftime("%Y-%m-%d 10:00")
        has_reminder = True
    elif re.search(r"\bдедлайн\b|\bзустріч\b|\b[ов]\s+\d{1,2}(?::\d{2})?\b", lower):
        target_date = now + timedelta(hours=3)
        reminder_time = target_date.strftime("%Y-%m-%d %H:00")
        has_reminder = True

    # Форматування списку
    lines = [item.strip() for item in re.split(r"[,;\n]", text) if item.strip()]
    action_keywords = (
        "задачі", "завдання", "плани", "треба", "потрібно",
        "зробити", "купити", "написати", "здати", "підготувати"
    )
    has_action_intent = any(kw in lower for kw in action_keywords)
    is_checklist_category = category in ("Покупки", "Плани", "Робота", "Навчання")
    if len(lines) >= 2 or (has_action_intent and (len(lines) >= 2 or is_checklist_category or len(lines) == 1)):
        format_type = "CHECKLIST"
        structured_content = "\n".join(f"- [ ] {l.capitalize()}" for l in lines)
    else:
        format_type = "TEXT"
        structured_content = text.strip()

    title = " ".join(text.split()[:4]).capitalize()

    return NoteAnalyzeResponse(
        title=title,
        category=category,
        priority="HIGH" if any(w in lower for w in ["терміново", "важливо", "дедлайн", "аварійно", "негайно"]) else ("LOW" if category == "Покупки" and not has_reminder else "MEDIUM"),
        format_type=format_type,
        structured_content=structured_content,
        has_reminder=has_reminder,
        reminder_datetime=reminder_time,
        reasoning="Оброблено локальним евристичним рушієм бекенду"
    )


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
MODEL_TIMEOUT_SECONDS = 3.5
MODEL_TIMEOUT_MS = int(MODEL_TIMEOUT_SECONDS * 1000)
CASCADE_TOTAL_BUDGET_SECONDS = 9.0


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


@app.post("/api/v1/notes/analyze", response_model=NoteAnalyzeResponse, status_code=status.HTTP_200_OK)
async def analyze_note(request: NoteAnalyzeRequest):
    """Основний ендпоінт для структурування нотатки через AI"""
    clean_text = request.text.strip()
    if not clean_text:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Текст нотатки не може бути порожнім"
        )

    api_key = (os.getenv("GEMINI_API_KEY") or "").strip()
    reference_now = resolve_reference_now(request.client_datetime, request.timezone)
    custom_categories = [
        name.strip()
        for name in (request.custom_categories or [])
        if name and name.strip()
    ][:50]
    if not api_key:
        # Fallback якщо ключ не налаштовано
        return local_analyze(clean_text, reference_now, custom_categories)

    now_str = reference_now.strftime("%Y-%m-%d %H:%M (%A)")

    custom_categories_hint = ""
    if custom_categories:
        custom_categories_hint = (
            "\n        Користувацькі категорії (теми): "
            + ", ".join(f'"{name}"' for name in custom_categories)
            + ". Обирай одну з них лише тоді, коли текст справді відповідає її темі; "
            "інакше використовуй базову категорію."
        )

    prompt = f"""
        Ти — аналізатор нотаток.
        Поточний реальний час та дата на пристрої користувача: {now_str} (часовий пояс: {request.timezone or "Europe/Kyiv"}).
        Усі відносні дати ("завтра", "у п'ятницю", "післязавтра", "через 2 години") розраховуй виключно відносно цієї поточної дати!
        {custom_categories_hint}

        Оброби цей текст:
        "{clean_text}"

        Правила вибору категорії (category — суворий пріоритет):
- ПРІОРИТЕТ 1 (Користувацькі категорії): Спочатку обов'язково перевір, чи підходить текст нотатки за змістом або темою до однієї з користувацьких категорій (якщо вони передані вище). Якщо є хоча б дотичний тематичний зв'язок — ОБОВ'ЯЗКОВО обирай користувацьку категорію, навіть якщо нотатка одночасно підходить під вбудовану (наприклад, покупки, задачі чи плани по цій темі).
- ПРІОРИТЕТ 2 (Вбудовані категорії): Обирай одну зі стандартних категорій ("Навчання", "Робота", "Покупки", "Особисте", "Плани", "Здоров'я") ТІЛЬКИ тоді, коли користувацьких категорій немає або жодна з них не стосується змісту нотатки.
- Повертай точну назву обраної категорії без зміни регістру чи слів.

        Правила форматування (format_type та structured_content):
- Використовуй format_type = "CHECKLIST" (кожен пункт з нового рядка у форматі `- [ ] <пункт>`) не лише для покупок, а й завжди, коли текст містить задачі, завдання, справи, плани, to-do, робочі/навчальні кроки або кілька дій, які можна виконати й відмітити.
- Використовуй format_type = "TEXT" лише для оповідних думок, ідей або поодиноких недієвих тверджень.
- Використовуй format_type = "BULLET_LIST" лише для довідкових списків без дій, які не потрібно відмічати як виконані.

        Поверни JSON строго у такій структурі:
        {{
            "title": "Короткий заголовок (3-5 слів)",
            "category": "точна назва підходящої користувацької категорії" | "Навчання" | "Робота" | "Покупки" | "Особисте" | "Плани" | "Здоров'я",
            "priority": "HIGH" | "MEDIUM" | "LOW",
            "format_type": "CHECKLIST" | "BULLET_LIST" | "TEXT",
            "structured_content": "відформатований текст списком або абзацами",
            "has_reminder": true чи false,
            "reminder_datetime": "YYYY-MM-DD HH:MM" або null,
            "reasoning": "коротке пояснення українською мовою"
        }}
        """

    last_error: Optional[Exception] = None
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
                allowed_categories = set(BASE_CATEGORIES) | set(custom_categories)
                if data.get("category") not in allowed_categories:
                    data["category"] = "Особисте"
                return NoteAnalyzeResponse(**data)
            except Exception as e:
                last_error = e
                # Мережа/таймаут/невалідний ключ не виправляться іншою моделлю —
                # одразу переходимо до локального рушія.
                if _is_non_transient_gemini_error(e):
                    break
                # Інші збої (429, 500/503, 403/404, невалідний JSON) — пробуємо наступну модель.
                continue
    except Exception as e:
        last_error = e

    # Якщо збій усіх моделей каскаду або мережі — повертаємо результат локального рушія
    try:
        fallback = local_analyze(clean_text, reference_now, custom_categories)
    except Exception as fallback_error:
        last_error = fallback_error
        fallback = NoteAnalyzeResponse(
            title=" ".join(clean_text.split()[:4]).capitalize(),
            category="Особисте",
            priority="MEDIUM",
            format_type="TEXT",
            structured_content=clean_text,
            has_reminder=False,
            reminder_datetime=None,
            reasoning="Локальний аналіз недоступний; збережено сирий текст.",
        )
    if last_error is not None:
        fallback.reasoning += f" (Збій AI: {str(last_error)[:50]})"
    return fallback