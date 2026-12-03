import os
import gradio as gr
import uvicorn
from main import app

with gr.Blocks(title="MindNotes2 API") as demo:
    gr.Markdown("### MindNotes2 Backend\nСтатус: активний. Ендпоінти: `GET /health`, `POST /api/v1/notes/analyze`")

# Монтуємо Gradio на корінь "/", щоб HF бачив інтерфейс і переводив Space у статус Running,
# при цьому всі маршрути FastAPI (/health, /api/v1/notes/analyze) продовжують працювати напряму
app = gr.mount_gradio_app(app, demo, path="/")

if __name__ == "__main__":
    port = int(os.environ.get("GRADIO_SERVER_PORT", 7860))
    uvicorn.run(app, host="0.0.0.0", port=port)