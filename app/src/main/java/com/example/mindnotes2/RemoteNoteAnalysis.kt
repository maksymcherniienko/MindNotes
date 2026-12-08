package com.example.mindnotes2

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

suspend fun callBackendApi(
    rawText: String,
    customCategories: List<String> = emptyList()
): AnalyzedNote = withContext(Dispatchers.IO) {
    val url = URL("https://mindnotes-agux.onrender.com/api/v1/notes/analyze")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        connectTimeout = 5000
        readTimeout = 15000
        doOutput = true
    }

    // Локальні дата/час і часовий пояс пристрою для коректного розрахунку відносних нагадувань.
    val clientDatetime = LocalDateTime.now()
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    val timezone = ZoneId.systemDefault().id

    val body = JSONObject().apply {
        put("text", rawText)
        put("client_datetime", clientDatetime)
        put("timezone", timezone)
        if (customCategories.isNotEmpty()) {
            put("custom_categories", JSONArray(customCategories))
        }
    }
    suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation {
            Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable { conn.disconnect() })
        }
        if (waiting.isActive) {
            waiting.resumeWith(runCatching { executeRequest(conn, body) })
        }
    }
}

private fun executeRequest(conn: HttpURLConnection, body: JSONObject): AnalyzedNote {
    return try {
        OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }

        val code = conn.responseCode
        if (code == HttpURLConnection.HTTP_OK) {
            val responseStr = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
            JSONObject(responseStr).toAnalyzedNote()
        } else {
            throw Exception("Код сервера: $code")
        }
    } finally {
        conn.disconnect()
    }
}

private fun JSONObject.toAnalyzedNote() = AnalyzedNote(
    title = getString("title"),
    category = getString("category"),
    priority = optString("priority", "MEDIUM"),
    formatType = getString("format_type"),
    structuredContent = getString("structured_content"),
    hasReminder = getBoolean("has_reminder"),
    reminderDatetime = if (isNull("reminder_datetime")) null else getString("reminder_datetime"),
    reasoning = getString("reasoning")
)
