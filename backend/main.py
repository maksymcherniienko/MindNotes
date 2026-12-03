import os
import re
import json
import asyncio
from datetime import datetime, timedelta
from typing import Optional, List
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

# --- Pydantic моделі ---
class NoteAnalyzeRequest(BaseModel):
    text: str = Field(
        ...,
        min_length=3,
        max_length=2000,
        description="Неструктурований текст нотатки від користувача",
        examples=["В п'ятницю о 16:00 треба купити молоко та доробити лабораторну"]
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
def local_analyze(text: str) -> NoteAnalyzeResponse:
    lower = text.lower()

    # Визначення категорії
    category = "Особисте"
    if any(w in lower for w in ["купити", "магазин", "молоко", "хліб", "ціна"]):
        category = "Покупки"
    elif any(w in lower for w in ["лабораторн", "пара", "універ", "викладач", "сесія", "іспит"]):
        category = "Навчання"
    elif any(w in lower for w in ["проєкт", "мітинг", "зустріч", "дедлайн", "робота"]):
        category = "Робота"
    elif any(w in lower for w in ["тренування", "зал", "лікар", "аптека"]):
        category = "Здоров'я"

    # Виявлення дати/часу
    # Динамічний розрахунок від поточного часу
    now = datetime.now().strftime("%Y-%m-%d %H:%M")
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
    elif any(w in lower for w in ["дедлайн", "зустріч", "о ", "в "]):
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


@app.post("/api/v1/notes/analyze", response_model=NoteAnalyzeResponse, status_code=status.HTTP_200_OK)
async def analyze_note(request: NoteAnalyzeRequest):
    """Основний ендпоінт для структурування нотатки через AI"""
    clean_text = request.text.strip()
    if not clean_text:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail="Текст нотатки не може бути порожнім"
        )

    api_key = os.getenv("GEMINI_API_KEY")
    if not api_key:
        # Fallback якщо ключ не налаштовано
        return local_analyze(clean_text)

    now_str = datetime.now().strftime("%Y-%m-%d %H:%M (%A)")

    prompt = f"""
        Ти — аналізатор нотаток.
        Поточний реальний час та дата на пристрої/сервері: {now_str}.
        Усі відносні дати ("завтра", "у п'ятницю", "післязавтра", "через 2 години") розраховуй виключно відносно цієї поточної дати!

        Оброби цей текст:
        "{clean_text}"

        Правила форматування (format_type та structured_content):
        - Використовуй format_type = "CHECKLIST" (кожен пункт з нового рядка у форматі `- [ ] <пункт>`) не лише для покупок, а й завжди, коли текст містить задачі, завдання, справи, плани, to-do, робочі/навчальні кроки або кілька дій, які можна виконати й відмітити.
        - Використовуй format_type = "TEXT" лише для оповідних думок, ідей або поодиноких недієвих тверджень.
        - Використовуй format_type = "BULLET_LIST" лише для довідкових списків без дій, які не потрібно відмічати як виконані.

        Поверни JSON строго у такій структурі:
        {{
            "title": "Короткий заголовок (3-5 слів)",
            "category": "Навчання" | "Робота" | "Покупки" | "Особисте" | "Плани" | "Здоров'я",
            "priority": "HIGH" | "MEDIUM" | "LOW",
            "format_type": "CHECKLIST" | "BULLET_LIST" | "TEXT",
            "structured_content": "відформатований текст списком або абзацами",
            "has_reminder": true чи false,
            "reminder_datetime": "YYYY-MM-DD HH:MM" або null,
            "reasoning": "коротке пояснення українською мовою"
        }}
        """

    last_error: Optional[Exception] = None
    try:
        client = genai.Client(api_key=api_key)
        for model_name in MODEL_CASCADE:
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
                    timeout=MODEL_TIMEOUT_SECONDS,
                )
                data = json.loads(response.text)
                return NoteAnalyzeResponse(**data)
            except Exception as e:
                # Перехід до наступної моделі каскаду при 429, 500/503, 403/404, таймауті або збої відповіді
                last_error = e
                continue
    except Exception as e:
        last_error = e

    # Якщо збій усіх моделей каскаду або мережі — повертаємо результат локального рушія
    fallback = local_analyze(clean_text)
    if last_error is not None:
        fallback.reasoning += f" (Збій AI: {str(last_error)[:50]})"
    return fallback