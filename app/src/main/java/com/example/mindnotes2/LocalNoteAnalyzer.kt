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
    private val dateOnlyFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    private val reminderIntentTokens = listOf(
        "нагадай", "нагадати", "нагадайте", "нагадування", "нагадуванням", "не забути", "не забудь"
    )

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
        "середу" to DayOfWeek.WEDNESDAY,
        "четвер" to DayOfWeek.THURSDAY,
        "п'ятниця" to DayOfWeek.FRIDAY,
        "п'ятницю" to DayOfWeek.FRIDAY,
        "п’ятниця" to DayOfWeek.FRIDAY,
        "п’ятницю" to DayOfWeek.FRIDAY,
        "субота" to DayOfWeek.SATURDAY,
        "суботу" to DayOfWeek.SATURDAY,
        "неділя" to DayOfWeek.SUNDAY,
        "неділю" to DayOfWeek.SUNDAY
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
        """(?:о|об)\s*(\d{1,2})(?:\s*год)?(?![\d.:])""",
        RegexOption.IGNORE_CASE
    )
    private val timePrefixRegex = Regex("""(?:^|\s)(?:о|об|в|на)$""", RegexOption.IGNORE_CASE)

    fun analyze(rawText: String, customCategories: List<String> = emptyList()): AnalyzedNote =
        analyze(rawText, customCategories, LocalDateTime.now())

    internal fun analyze(
        rawText: String,
        customCategories: List<String> = emptyList(),
        referenceNow: LocalDateTime
    ): AnalyzedNote {
        val text = rawText.trim()
        val lower = text.lowercase(Locale.ROOT)

        val category = detectCategory(lower, customCategories)
        val (formatType, structuredContent) = buildStructuredContent(text, lower)
        val reminder = resolveReminder(text, lower, referenceNow)

        return AnalyzedNote(
            title = buildTitle(text),
            category = category,
            priority = detectPriority(text, lower),
            formatType = formatType,
            structuredContent = structuredContent,
            hasReminder = reminder.hasReminder,
            reminderDatetime = reminder.reminderDatetime,
            reasoning = "Офлайн-аналіз виконано локально на пристрої.",
            reminderStatus = reminder.status,
            reminderDate = reminder.reminderDate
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

    internal data class ReminderResolution(
        val status: ReminderStatus,
        val hasReminder: Boolean,
        val reminderDatetime: String?,
        val reminderDate: String?
    )

    private fun hasReminderIntent(lower: String): Boolean =
        reminderIntentTokens.any { containsWord(lower, it) }

    internal fun resolveReminderForText(
        rawText: String,
        referenceNow: LocalDateTime = LocalDateTime.now()
    ): ReminderResolution {
        val text = rawText.trim()
        return resolveReminder(text, text.lowercase(Locale.ROOT), referenceNow)
    }

    private fun resolveReminder(text: String, lower: String, now: LocalDateTime): ReminderResolution {
        val minutesMatch = durationMinutesRegex.find(lower)
        if (minutesMatch != null) {
            val minutes = minutesMatch.groupValues[1].toIntOrNull()
            if (minutes != null && minutes > 0) {
                return ReminderResolution(
                    status = ReminderStatus.READY,
                    hasReminder = true,
                    reminderDatetime = now.plusMinutes(minutes.toLong()).format(reminderFormatter),
                    reminderDate = null
                )
            }
        }

        val hoursMatch = durationHoursRegex.find(lower)
        if (hoursMatch != null) {
            val hours = hoursMatch.groupValues[1].toIntOrNull()
            if (hours != null && hours > 0) {
                return ReminderResolution(
                    status = ReminderStatus.READY,
                    hasReminder = true,
                    reminderDatetime = now.plusHours(hours.toLong()).format(reminderFormatter),
                    reminderDate = null
                )
            }
        }

        val (foundDates, dateSpans) = extractCandidateDates(text, lower, now.toLocalDate())
        val textForTime = maskSpans(text, dateSpans)
        val time = resolveTime(textForTime)

        if (foundDates.size > 1) {
            return ReminderResolution(ReminderStatus.NONE, false, null, null)
        }

        if (foundDates.size == 1 && time != null) {
            val target = LocalDateTime.of(foundDates.first(), time)
            return if (target.isAfter(now)) {
                ReminderResolution(
                    status = ReminderStatus.READY,
                    hasReminder = true,
                    reminderDatetime = target.format(reminderFormatter),
                    reminderDate = null
                )
            } else {
                ReminderResolution(ReminderStatus.NONE, false, null, null)
            }
        }

        if (foundDates.isEmpty() && time != null) {
            val todayCandidate = LocalDateTime.of(now.toLocalDate(), time)
            val target = if (todayCandidate.isAfter(now)) todayCandidate else todayCandidate.plusDays(1)
            return ReminderResolution(
                status = ReminderStatus.READY,
                hasReminder = true,
                reminderDatetime = target.format(reminderFormatter),
                reminderDate = null
            )
        }

        if (foundDates.size == 1 && time == null) {
            val resolvedDate = foundDates.first()
            if (hasReminderIntent(lower) && !resolvedDate.isBefore(now.toLocalDate())) {
                return ReminderResolution(
                    status = ReminderStatus.NEEDS_TIME,
                    hasReminder = false,
                    reminderDatetime = null,
                    reminderDate = resolvedDate.format(dateOnlyFormatter)
                )
            }
            return ReminderResolution(ReminderStatus.NONE, false, null, null)
        }

        return ReminderResolution(ReminderStatus.NONE, false, null, null)
    }

    private fun extractCandidateDates(
        text: String,
        lower: String,
        today: LocalDate
    ): Pair<List<LocalDate>, List<IntRange>> {
        val foundDates = mutableListOf<LocalDate>()
        val dateSpans = mutableListOf<IntRange>()

        var cleanedForRelative = lower
        if (containsWord(cleanedForRelative, "післязавтра")) {
            foundDates.add(today.plusDays(2))
            cleanedForRelative = cleanedForRelative.replace(
                Regex("""(?<![\p{L}\p{N}])післязавтра(?![\p{L}\p{N}])"""),
                " "
            )
        }
        if (containsWord(cleanedForRelative, "завтра")) {
            foundDates.add(today.plusDays(1))
        }
        if (containsWord(cleanedForRelative, "сьогодні")) {
            foundDates.add(today)
        }

        for ((weekday, dayOfWeek) in weekdayKeywords) {
            if (containsWord(lower, weekday)) {
                val candidate = today.with(TemporalAdjusters.next(dayOfWeek))
                if (candidate !in foundDates) {
                    foundDates.add(candidate)
                }
            }
        }

        for (match in explicitDateRegex.findAll(text)) {
            val prefix = text.substring(0, match.range.first).trimEnd()
            if (timePrefixRegex.containsMatchIn(prefix)) continue

            val day = match.groupValues[1].toIntOrNull() ?: continue
            val month = match.groupValues[2].toIntOrNull() ?: continue
            val yearValue = match.groupValues[3]
            val hasYear = yearValue.isNotEmpty()
            val year = if (hasYear) yearValue.toIntOrNull() ?: continue else today.year

            val parsedDate = try {
                LocalDate.of(year, month, day)
            } catch (_: Exception) {
                null
            } ?: continue

            val resolvedDate = if (!hasYear && parsedDate.isBefore(today)) {
                parsedDate.plusYears(1)
            } else {
                parsedDate
            }
            dateSpans.add(match.range)
            if (resolvedDate !in foundDates) {
                foundDates.add(resolvedDate)
            }
        }

        return foundDates to dateSpans
    }

    private fun maskSpans(text: String, spans: List<IntRange>): String {
        if (spans.isEmpty()) return text
        val chars = text.toCharArray()
        for (span in spans) {
            for (i in span) {
                if (i in chars.indices) chars[i] = ' '
            }
        }
        return String(chars)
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
