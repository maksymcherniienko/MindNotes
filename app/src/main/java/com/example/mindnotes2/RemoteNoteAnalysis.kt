package com.example.mindnotes2

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

suspend fun callBackendApi(
    rawText: String,
    customCategories: List<String> = emptyList()
): List<AnalyzedNote> = withContext(Dispatchers.IO) {
    val url = URL(BuildConfig.BACKEND_ANALYZE_URL)
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        connectTimeout = 10000
        readTimeout = 30000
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

internal suspend fun callBackendApiForSingleNote(
    rawText: String,
    customCategories: List<String>
): AnalyzedNote = callBackendApi(rawText, customCategories).singleOrNull()
    ?: error("Бекенд повернув кілька нотаток для одиночного аналізу")

private fun executeRequest(conn: HttpURLConnection, body: JSONObject): List<AnalyzedNote> {
    return try {
        OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }

        val code = conn.responseCode
        if (code == HttpURLConnection.HTTP_OK) {
            val responseStr = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
            parseAnalyzeResponse(responseStr, body.getString("text"))
        } else {
            throw Exception("Код сервера: $code")
        }
    } finally {
        conn.disconnect()
    }
}

private val strictDateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
    .withResolverStyle(ResolverStyle.STRICT)
private val strictDateFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd")
    .withResolverStyle(ResolverStyle.STRICT)

internal fun parseAnalyzeResponse(
    responseJson: String,
    rawText: String,
    referenceNow: LocalDateTime = LocalDateTime.now()
): List<AnalyzedNote> {
    val json = JSONObject(responseJson)
    if (!json.has("items")) {
        return listOf(parseAnalyzeFields(json.toFieldMap(), rawText, referenceNow))
    }

    val items = json.getJSONArray("items")
    require(items.length() > 0) { "Масив items не може бути порожнім" }
    return List(items.length()) { index ->
        val fields = items.getJSONObject(index).toFieldMap()
        require(fields.containsKey("reminder_status")) {
            "Відсутнє поле reminder_status у нотатці ${index + 1}"
        }
        parseAnalyzeFields(fields, rawText, referenceNow)
    }
}

private fun JSONObject.toFieldMap(): Map<String, Any?> = buildMap {
    val keys = keys()
    while (keys.hasNext()) {
        val key = keys.next()
        put(key, if (isNull(key)) null else get(key))
    }
}

internal fun parseAnalyzeFields(
    fields: Map<String, Any?>,
    rawText: String,
    referenceNow: LocalDateTime = LocalDateTime.now()
): AnalyzedNote {
    fun requiredString(key: String): String =
        fields[key] as? String ?: throw IllegalArgumentException("Відсутнє або некоректне поле: $key")

    val title = requiredString("title")
    val category = requiredString("category")
    val priority = (fields["priority"] as? String) ?: "MEDIUM"
    val formatType = requiredString("format_type")
    val structuredContent = requiredString("structured_content")
    val hasReminder = fields["has_reminder"] as? Boolean
        ?: throw IllegalArgumentException("Відсутнє або некоректне поле: has_reminder")
    val reminderDatetime = when (val raw = fields["reminder_datetime"]) {
        null -> null
        is String -> raw
        else -> throw IllegalArgumentException("Некоректне поле: reminder_datetime")
    }
    val reasoning = requiredString("reasoning")

    if (!fields.containsKey("reminder_status")) {
        // Legacy backend compatibility: verify reminder fields with on-device rules
        // to guard against silently accepting a legacy default hour.
        val onDevice = LocalNoteAnalyzer.resolveReminderForText(rawText, referenceNow)
        val verifiedReady = if (
            onDevice.status == ReminderStatus.READY &&
            hasReminder &&
            !reminderDatetime.isNullOrBlank()
        ) {
            val parsed = runCatching { LocalDateTime.parse(reminderDatetime, strictDateTimeFormatter) }.getOrNull()
            parsed != null && parsed.isAfter(referenceNow)
        } else {
            false
        }
        return if (verifiedReady) {
            AnalyzedNote(
                title = title,
                category = category,
                priority = priority,
                formatType = formatType,
                structuredContent = structuredContent,
                hasReminder = true,
                reminderDatetime = reminderDatetime,
                reasoning = reasoning,
                reminderStatus = ReminderStatus.READY,
                reminderDate = null
            )
        } else {
            AnalyzedNote(
                title = title,
                category = category,
                priority = priority,
                formatType = formatType,
                structuredContent = structuredContent,
                hasReminder = onDevice.hasReminder,
                reminderDatetime = onDevice.reminderDatetime,
                reasoning = reasoning,
                reminderStatus = onDevice.status,
                reminderDate = onDevice.reminderDate
            )
        }
    }

    val rawStatus = fields["reminder_status"] as? String
        ?: throw IllegalArgumentException("Невалідне значення reminder_status")
    val status = ReminderStatus.fromApi(rawStatus)
        ?: throw IllegalArgumentException("Невідомий reminder_status")
    val reminderDate = when (val raw = fields["reminder_date"]) {
        null -> null
        is String -> raw
        else -> throw IllegalArgumentException("Некоректне поле: reminder_date")
    }

    when (status) {
        ReminderStatus.NONE -> {
            require(!hasReminder && reminderDatetime == null && reminderDate == null) {
                "Неузгоджений контракт reminder_status=none"
            }
        }
        ReminderStatus.READY -> {
            require(hasReminder && !reminderDatetime.isNullOrBlank() && reminderDate == null) {
                "Неузгоджений контракт reminder_status=ready"
            }
            val parsed = LocalDateTime.parse(reminderDatetime, strictDateTimeFormatter)
            require(parsed.isAfter(referenceNow)) {
                "reminder_datetime має бути в майбутньому"
            }
        }
        ReminderStatus.NEEDS_TIME -> {
            require(!hasReminder && reminderDatetime == null && !reminderDate.isNullOrBlank()) {
                "Неузгоджений контракт reminder_status=needs_time"
            }
            val parsedDate = LocalDate.parse(reminderDate, strictDateFormatter)
            require(!parsedDate.isBefore(referenceNow.toLocalDate())) {
                "reminder_date не може бути в минулому"
            }
        }
    }

    return AnalyzedNote(
        title = title,
        category = category,
        priority = priority,
        formatType = formatType,
        structuredContent = structuredContent,
        hasReminder = hasReminder,
        reminderDatetime = reminderDatetime,
        reasoning = reasoning,
        reminderStatus = status,
        reminderDate = reminderDate
    )
}
