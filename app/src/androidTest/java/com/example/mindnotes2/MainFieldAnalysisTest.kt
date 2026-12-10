package com.example.mindnotes2

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.mindnotes2.ui.theme.MindNotes2Theme
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.Test
import java.io.File

class MainFieldAnalysisTest {
    @get:Rule val screen = createAndroidComposeRule<ComponentActivity>()

    private fun saveEvidence(name: String) {
        val image = screen.onNode(isRoot() and hasAnyDescendant(hasSetTextAction())).captureToImage().asAndroidBitmap()
        File(screen.activity.cacheDir, name).outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun cancelEditAndAnalyzeAgain() {
        val original = "  Купити квиток на п’ятницю  "
        val corrected = "Купити квиток на суботу"
        val remote = BatchNoteRepository { text, _ ->
            if (text == original.trim()) awaitCancellation()
            listOf(AnalyzedNote("Квиток на суботу", "Плани", "MEDIUM", "TEXT", text, false, null, ""))
        }
        val model = AnalysisViewModel(AnalyzeNote(remote, NoteRepository { _, _ -> error("Offline") }))
        screen.setContent { MindNotes2Theme { MainScreen(model, requestReminderPermissionsOnEntry = false) } }
        val editor = screen.onNode(hasSetTextAction())
        val analyze = screen.onNodeWithText("Аналізувати...")
        editor.performTextReplacement("аб")
        analyze.performScrollTo().performClick()
        screen.onNodeWithText("Введіть щонайменше 3 символи").performScrollTo().assertIsDisplayed()
        saveEvidence("lab5-error.png")
        editor.performTextReplacement(original)
        analyze.performScrollTo().performClick()
        screen.onNodeWithText("Відмінити").performClick()
        editor.assertIsFocused().assertTextContains(original)
        screen.onNodeWithText("Аналіз скасовано").assertIsDisplayed()
        editor.performTextReplacement(corrected)
        analyze.performScrollTo().performClick()
        screen.onNodeWithText("📌 Заголовок: Квиток на суботу").performScrollTo().assertIsDisplayed()
        saveEvidence("lab5-success.png")
    }

    @Test fun missingTimePreviewShowsClarificationPromptAndSaveWithoutReminder() {
        val pending = AnalyzedNote(
            title = "Здати звіт",
            category = "Робота",
            priority = "MEDIUM",
            formatType = "CHECKLIST",
            structuredContent = "- [ ] Здати звіт",
            hasReminder = false,
            reminderDatetime = null,
            reasoning = "Потрібно уточнити час",
            reminderStatus = ReminderStatus.NEEDS_TIME,
            reminderDate = "2026-12-09"
        )
        val remote = BatchNoteRepository { _, _ -> listOf(pending) }
        val model = AnalysisViewModel(AnalyzeNote(remote, NoteRepository { _, _ -> error("Offline") }))
        screen.setContent { MindNotes2Theme { MainScreen(model, requestReminderPermissionsOnEntry = false) } }
        val editor = screen.onNode(hasSetTextAction())
        editor.performTextReplacement("Нагадай завтра здати звіт")
        screen.onNodeWithText("Аналізувати...").performScrollTo().performClick()
        screen.onNodeWithText("📅 Дата нагадування: 2026-12-09").performScrollTo().assertIsDisplayed()
        screen.onNodeWithText("О котрій нагадати?").performScrollTo().assertIsDisplayed()
        screen.onNodeWithText("Обрати час").performScrollTo().assertIsDisplayed()
        screen.onNodeWithText("Зберегти без нагадування").performScrollTo().assertIsDisplayed()
        saveEvidence("lab6-missing-time.png")
    }

    @Test fun exactTimeControlShowsReadyReminderWithoutClarification() {
        val ready = AnalyzedNote(
            title = "Здати звіт",
            category = "Робота",
            priority = "MEDIUM",
            formatType = "CHECKLIST",
            structuredContent = "- [ ] Здати звіт",
            hasReminder = true,
            reminderDatetime = "2026-12-09 15:30",
            reasoning = "Готове нагадування",
            reminderStatus = ReminderStatus.READY,
            reminderDate = null
        )
        val remote = BatchNoteRepository { _, _ -> listOf(ready) }
        val model = AnalysisViewModel(AnalyzeNote(remote, NoteRepository { _, _ -> error("Offline") }))
        screen.setContent { MindNotes2Theme { MainScreen(model, requestReminderPermissionsOnEntry = false) } }
        val editor = screen.onNode(hasSetTextAction())
        editor.performTextReplacement("Нагадай завтра о 15:30 здати звіт")
        screen.onNodeWithText("Аналізувати...").performScrollTo().performClick()
        screen.onNodeWithText("⏰: 2026-12-09 15:30").performScrollTo().assertIsDisplayed()
        screen.onNodeWithText("О котрій нагадати?").assertDoesNotExist()
        saveEvidence("lab6-exact-time.png")
    }

    @Test fun swipingDraftsInBothDirectionsDismissesHint() {
        val first = AnalyzedNote("Зустріч", "Робота", "MEDIUM", "TEXT", "План зустрічі", false, null, "")
        val second = first.copy(title = "Звіт", structuredContent = "Надіслати звіт")
        val third = first.copy(title = "Покупки", structuredContent = "Купити молоко")
        val remote = BatchNoteRepository { _, _ -> listOf(first, second, third) }
        val model = AnalysisViewModel(AnalyzeNote(remote, NoteRepository { _, _ -> error("Offline") }))
        screen.setContent { MindNotes2Theme { MainScreen(model, requestReminderPermissionsOnEntry = false) } }

        screen.onNode(hasSetTextAction()).performTextReplacement("Зустріч, звіт і покупки")
        screen.onNodeWithText("Аналізувати...").performScrollTo().performClick()
        val pager = screen.onNodeWithTag("draftPager").performScrollTo()
        val hint = screen.onNodeWithContentDescription("Наступна чернетка")
        screen.onNodeWithText("📌 Заголовок: Зустріч").assertIsDisplayed()
        hint.assertIsDisplayed()

        pager.performTouchInput { swipeLeft() }
        screen.onNodeWithText("📌 Заголовок: Звіт").assertIsDisplayed()
        hint.assertDoesNotExist()
        pager.performTouchInput { swipeLeft() }
        screen.onNodeWithText("📌 Заголовок: Покупки").assertIsDisplayed()

        pager.performTouchInput { swipeRight() }
        pager.performTouchInput { swipeRight() }
        screen.onNodeWithText("📌 Заголовок: Зустріч").assertIsDisplayed()
        hint.assertDoesNotExist()
    }
}
