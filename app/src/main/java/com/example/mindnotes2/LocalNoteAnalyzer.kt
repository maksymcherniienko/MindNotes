package com.example.mindnotes2

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * On-device heuristic fallback used when the remote backend is unreachable.
 * Mirrors the backend local_analyze rules using only Kotlin/Java standard APIs.
 */
object LocalNoteAnalyzer {

    private val reminderFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    private val purchaseKeywords = listOf(
        "купити", "продукти", "магазин", "замовити", "список покупок",
        "молоко", "хліб", "аптека", "ліки"
    )

    private val studyKeywords = listOf(
        "пара", "пари", "лекція", "лаба", "лабораторна", "курсова", "диплом",
        "екзамен", "іспит", "універ", "політех", "вчити", "домашка", "дз", "конспект"
    )

    private val workKeywords = listOf(
        "робота", "мітинг", "дзвінок", "дедлайн", "звіт", "проєкт", "клієнт",
        "таска", "задача", "презентація", "офіс"
    )

    private val healthKeywords = listOf(
        "лікар", "стоматолог", "тренування", "зал", "біг", "таблетки",
        "вітаміни", "аналізи", "сон", "вода"
    )

    private val plansKeywords = listOf(
        "зустріч", "поїздка", "потяг", "квитки", "подорож", "плани",
        "запланувати", "вихідні"
    )

    private val actionKeywords = listOf(
        "задачі", "завдання", "плани", "треба", "потрібно",
        "зробити", "купити", "написати", "здати", "підготувати", "перевірити"
    )

    private val highPriorityKeywords = listOf(
        "терміново", "важливо", "негайно", "критично", "обов'язково", "обов’язково", "asap"
    )

    private val lowPriorityKeywords = listOf(
        "потім", "не терміново", "коли-небудь", "можливо", "ідея"
    )

    private val weekdayKeywords = listOf(
        "понеділок" to DayOfWeek.MONDAY,
        "вівторок" to DayOfWeek.TUESDAY,
        "середа" to DayOfWeek.WEDNESDAY,
        "четвер" to DayOfWeek.THURSDAY,
        "п'ятниця" to DayOfWeek.FRIDAY,
        "п’ятниця" to DayOfWeek.FRIDAY,
        "субота" to DayOfWeek.SATURDAY,
        "неділя" to DayOfWeek.SUNDAY
    )

    private val wordRegex = Regex("""[\p{L}\p{N}][\p{L}\p{N}'’]*""")
    private val durationMinutesRegex = Regex("""через\s+(\d+)\s+(?:хв|хвилин[аиу]?|хвилину)""")
    private val durationHoursRegex = Regex("""через\s+(\d+)\s+(?:год|годин[аиу]?|годину)""")
    private val explicitDateRegex = Regex("""(?<![\d.])(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?(?![\d.])""")
    private val timeWithMinutesRegex = Regex(
        """(?:о|об|в|на)?\s*(\d{1,2})[:.](\d{2})""",
        RegexOption.IGNORE_CASE
    )
    private val timeHourOnlyRegex = Regex(
        """(?:о|об)\s*(\d{1,2})(?:\s*год)?\s*""",
        RegexOption.IGNORE_CASE
    )
    private val timePrefixRegex = Regex("""(?:^|\s)(?:о|об|в|на)$""", RegexOption.IGNORE_CASE)

    fun analyze(rawText: String, customCategories: List<String> = emptyList()): NoteResponse {
        val text = rawText.trim()
        val lower = text.lowercase(Locale.ROOT)

        val category = detectCategory(lower, customCategories)
        val (formatType, structuredContent) = buildStructuredContent(text, lower)
        val reminder = parseReminder(text, lower, LocalDateTime.now())

        return NoteResponse(
            title = buildTitle(text),
            category = category,
            priority = detectPriority(text, lower),
            formatType = formatType,
            structuredContent = structuredContent,
            hasReminder = reminder != null,
            reminderDatetime = reminder?.format(reminderFormatter),
            reasoning = "Офлайн-аналіз виконано локально на пристрої."
        )
    }

    private fun detectCategory(lower: String, customCategories: List<String>): String {
        // User-created categories take precedence when the text explicitly mentions them.
        customCategories.firstOrNull { category ->
            category.isNotBlank() && containsKeyword(lower, category)
        }?.let { return it.trim() }

        return when {
            purchaseKeywords.any { containsKeyword(lower, it) } -> "Покупки"
            studyKeywords.any { containsKeyword(lower, it) } -> "Навчання"
            workKeywords.any { containsKeyword(lower, it) } -> "Робота"
            healthKeywords.any { containsKeyword(lower, it) } -> "Здоров'я"
            plansKeywords.any { containsKeyword(lower, it) } -> "Плани"
            else -> "Особисте"
        }
    }

    private fun detectPriority(text: String, lower: String): String {
        // "не терміново" contains the high-priority keyword "терміново";
        // check the explicit negative phrase first.
        if (lower.contains("не терміново")) return "LOW"

        val isHigh = highPriorityKeywords.any { containsKeyword(lower, it) } || text.contains('!')
        if (isHigh) return "HIGH"

        return if (lowPriorityKeywords.any { containsKeyword(lower, it) }) "LOW" else "MEDIUM"
    }

    private fun buildStructuredContent(text: String, lower: String): Pair<String, String> {
        val items = text.split(Regex("[\\n;,]+"))
            .map(::cleanItem)
            .filter { it.isNotBlank() }

        val hasActionIntent = actionKeywords.any { containsKeyword(lower, it) }
        val shouldUseChecklist = items.size >= 2 || hasActionIntent

        if (!shouldUseChecklist) {
            return "TEXT" to text
        }

        val checklistItems = if (items.isEmpty()) listOf(text) else items
        val content = checklistItems.joinToString("\n") { "- [ ] ${capitalize(it)}" }
        return "CHECKLIST" to content
    }

    private fun buildTitle(text: String): String {
        val firstLine = text.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()

        val firstClause = cleanItem(firstLine)
            .split(Regex("[.!?;,]"))
            .firstOrNull { it.isNotBlank() }
            .orEmpty()

        val clauseWords = wordRegex.findAll(firstClause).map { it.value }.toList()
        val titleWords = if (clauseWords.size >= 3) {
            clauseWords.take(5)
        } else {
            wordRegex.findAll(text).map { it.value }.take(5).toList()
        }

        if (titleWords.isEmpty()) return "Без заголовка"
        return capitalize(titleWords.joinToString(" "))
    }

    private fun cleanItem(raw: String): String {
        var item = raw.trim()
        item = item.replace(Regex("""^[-*•]\s*"""), "")
        item = item.replace(Regex("""^\[[ xX]?\]\s*"""), "")
        item = item.replace(Regex("""^\d+[.)]\s+"""), "")
        return item.trim().trimEnd('.', ';', ',', '!', '?')
    }

    private fun capitalize(value: String): String =
        value.replaceFirstChar { char ->
            if (char.isLowerCase()) char.titlecase(Locale.getDefault()) else char.toString()
        }

    private fun containsKeyword(text: String, keyword: String): Boolean {
        val normalizedKeyword = keyword.lowercase(Locale.ROOT)
        return if (normalizedKeyword.length <= 3) {
            containsWord(text, normalizedKeyword)
        } else {
            text.contains(normalizedKeyword)
        }
    }

    private fun containsWord(text: String, word: String): Boolean =
        Regex("""(?<![\p{L}\p{N}])${Regex.escape(word)}(?![\p{L}\p{N}])""").containsMatchIn(text)

    private data class DateResolution(val date: LocalDate, val matchedRange: IntRange? = null)

    private fun parseReminder(text: String, lower: String, now: LocalDateTime): LocalDateTime? {
        val minutesMatch = durationMinutesRegex.find(lower)
        if (minutesMatch != null) {
            val minutes = minutesMatch.groupValues[1].toIntOrNull()
            if (minutes != null) return now.plusMinutes(minutes.toLong())
        }

        val hoursMatch = durationHoursRegex.find(lower)
        if (hoursMatch != null) {
            val hours = hoursMatch.groupValues[1].toIntOrNull()
            if (hours != null) return now.plusHours(hours.toLong())
        }

        val dateResolution = resolveDate(text, lower, now)
        val matchedRange = dateResolution?.matchedRange
        val textForTime = if (matchedRange != null) {
            text.removeRange(matchedRange.first, matchedRange.last + 1)
        } else {
            text
        }
        val time = resolveTime(textForTime)

        if (dateResolution != null && time != null) {
            return LocalDateTime.of(dateResolution.date, time)
        }
        if (dateResolution != null) {
            return LocalDateTime.of(dateResolution.date, LocalTime.of(10, 0))
        }
        if (time != null) {
            val todayCandidate = LocalDateTime.of(now.toLocalDate(), time)
            return if (todayCandidate.isAfter(now)) todayCandidate else todayCandidate.plusDays(1)
        }
        return null
    }

    private fun resolveDate(text: String, lower: String, now: LocalDateTime): DateResolution? {
        val today = now.toLocalDate()

        if (lower.contains("післязавтра")) return DateResolution(today.plusDays(2))
        if (lower.contains("завтра")) return DateResolution(today.plusDays(1))
        if (lower.contains("сьогодні")) return DateResolution(today)

        for ((weekday, dayOfWeek) in weekdayKeywords) {
            if (containsWord(lower, weekday)) {
                return DateResolution(today.with(TemporalAdjusters.next(dayOfWeek)))
            }
        }

        val match = explicitDateRegex.find(text) ?: return null
        val prefix = text.substring(0, match.range.first).trimEnd()
        if (timePrefixRegex.containsMatchIn(prefix)) return null

        val day = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val yearValue = match.groupValues[3]
        val hasYear = yearValue.isNotEmpty()
        val year = if (hasYear) yearValue.toIntOrNull() ?: return null else today.year

        val parsedDate = try {
            LocalDate.of(year, month, day)
        } catch (_: Exception) {
            null
        } ?: return null

        val resolvedDate = if (!hasYear && parsedDate.isBefore(today)) {
            parsedDate.plusYears(1)
        } else {
            parsedDate
        }
        return DateResolution(resolvedDate, match.range)
    }

    private fun resolveTime(text: String): LocalTime? {
        for (match in timeWithMinutesRegex.findAll(text)) {
            val hour = match.groupValues[1].toIntOrNull()
            val minute = match.groupValues[2].toIntOrNull()
            if (hour != null && minute != null && hour in 0..23 && minute in 0..59) {
                return LocalTime.of(hour, minute)
            }
        }

        for (match in timeHourOnlyRegex.findAll(text)) {
            val hour = match.groupValues[1].toIntOrNull()
            if (hour != null && hour in 0..23) {
                return LocalTime.of(hour, 0)
            }
        }
        return null
    }
}
