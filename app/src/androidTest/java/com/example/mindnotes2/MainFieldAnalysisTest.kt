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
        val remote = NoteRepository { text, _ ->
            if (text == original.trim()) awaitCancellation()
            AnalyzedNote("Квиток на суботу", "Плани", "MEDIUM", "TEXT", text, false, null, "")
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
}
