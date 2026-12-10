package com.example.mindnotes2

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.mindnotes2.data.local.AppDatabase
import com.example.mindnotes2.data.local.NoteDao
import com.example.mindnotes2.data.local.NoteEntity
import com.example.mindnotes2.data.local.NoteStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteDaoTest {
    private lateinit var database: AppDatabase
    private lateinit var noteDao: NoteDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        noteDao = database.noteDao()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test fun queuedBatchSurvivesPartialConfirmationAndRetry() = runBlocking {
        val request = NoteEntity(rawText = "Зустріч і звіт", status = NoteStatus.PENDING)
        val source = request.copy(id = noteDao.insert(request))
        val drafts = listOf(
            source.copy(title = "Зустріч", reminderDatetime = "2027-01-05 12:00"),
            source.copy(title = "Звіт", pendingReminderDate = "2027-01-06")
        )
        val rows = noteDao.storeQueueResult(source, drafts)
        Assert.assertEquals(listOf("Зустріч", "Звіт"), rows.map { it.title })
        Assert.assertEquals(source.id, rows.first().id)
        Assert.assertTrue(rows.all { it.status == NoteStatus.REVIEW && !it.hasReminder })
        Assert.assertTrue(noteDao.storeQueueResult(source, drafts).isEmpty())

        noteDao.confirmReview(rows.first().id, NoteEntity(title = "Зустріч"))
        val remaining = noteDao.reviewDrafts(source.id).single()
        Assert.assertEquals("2027-01-06", remaining.pendingReminderDate)
        noteDao.confirmReview(remaining.id, NoteEntity(title = "Звіт"))
        Assert.assertTrue(noteDao.reviewDrafts(source.id).isEmpty())
        Assert.assertEquals(2, noteDao.getAllNotes().first().size)
    }

    @Test fun singleQueueResultAlsoAwaitsConfirmation() = runBlocking {
        val request = NoteEntity(rawText = "Одна справа", status = NoteStatus.ERROR)
        val source = request.copy(id = noteDao.insert(request))
        val result = noteDao.storeQueueResult(source, listOf(source.copy(title = "Справа"))).single()
        Assert.assertEquals(NoteStatus.REVIEW, result.status)
        Assert.assertEquals(result, noteDao.reviewDrafts(source.id).single())
    }

    @Test
    fun insertAndRetrieveNote() = runBlocking {
        val note = NoteEntity(
            title = "Тестова нотатка",
            category = "Покупки",
            formatType = "CHECKLIST",
            structuredContent = "- [ ] молоко",
            hasReminder = false,
            reminderDatetime = null,
            reasoning = "Тест"
        )

        val id = noteDao.insert(note)
        Assert.assertNotNull(id)

        val notes = noteDao.getAllNotes().first()
        Assert.assertEquals(1, notes.size)
        Assert.assertEquals("Тестова нотатка", notes[0].title)
    }

    @Test
    fun deleteNote_removesNoteFromDatabase() = runBlocking {
        val note = NoteEntity(
            title = "Нотатка для видалення",
            category = "Робота",
            formatType = "TEXT",
            structuredContent = "Текст задачі",
            hasReminder = false,
            reminderDatetime = null,
            reasoning = "Тест видалення"
        )
        val generatedId = noteDao.insert(note)
        val insertedNote = note.copy(id = generatedId)

        noteDao.delete(insertedNote)

        val notes = noteDao.getAllNotes().first()
        Assert.assertEquals(0, notes.size)
    }

    @Test
    fun insertNote_withPriority_persistsCorrectly() = runBlocking {
        val id = noteDao.insert(NoteEntity(title = "Терміново доробити реліз", priority = "HIGH"))
        Assert.assertEquals("HIGH", noteDao.getNoteById(id)?.priority)
    }

    @Test
    fun updateNote_changesContentInDatabase() = runBlocking {
        val note = NoteEntity(
            title = "Нотатка для редагування",
            category = "Особисте",
            formatType = "TEXT",
            structuredContent = "Початковий текст",
            hasReminder = false,
            reminderDatetime = null,
            reasoning = "Тест оновлення"
        )
        val generatedId = noteDao.insert(note)
        val insertedNote = note.copy(id = generatedId)

        val updatedNote = insertedNote.copy(structuredContent = "Оновлений текст після редагування")
        val rowsUpdated = noteDao.update(updatedNote)

        Assert.assertEquals(1, rowsUpdated)

        val notes = noteDao.getAllNotes().first()
        Assert.assertEquals(1, notes.size)
        Assert.assertEquals("Оновлений текст після редагування", notes[0].structuredContent)
        Assert.assertEquals("Нотатка для редагування", notes[0].title)
    }

    @Test
    fun offlineQueue_fsmStateTransitions_persistsCorrectly() = runBlocking {
        // 1. Стан "Очікує" (pending): користувач зберігає сирий запит локально без бекенду
        val rawInput = "Завтра о 10:00 зустріч з клієнтом"
        val draftRequest = NoteEntity(
            rawText = rawInput,
            status = NoteStatus.PENDING,
            title = rawInput,
            category = "Чернетка",
            structuredContent = rawInput
        )
        val id = noteDao.insert(draftRequest)
        val insertedDraft = draftRequest.copy(id = id)

        var loaded = noteDao.getNoteById(id)
        Assert.assertNotNull(loaded)
        Assert.assertEquals(NoteStatus.PENDING, loaded!!.status)
        Assert.assertEquals(rawInput, loaded.rawText)

        // 2. Стан "Надсилається" (sending): розпочалась відправка запиту
        val sendingState = insertedDraft.copy(status = NoteStatus.SENDING)
        noteDao.update(sendingState)

        loaded = noteDao.getNoteById(id)
        Assert.assertEquals(NoteStatus.SENDING, loaded!!.status)

        // 3. Стан "Помилка" (error): імітація збою мережі, дані не втрачено
        val errorState = sendingState.copy(status = NoteStatus.ERROR)
        noteDao.update(errorState)

        loaded = noteDao.getNoteById(id)
        Assert.assertEquals(NoteStatus.ERROR, loaded!!.status)
        Assert.assertEquals(rawInput, loaded.rawText)

        // 4. Стан "Готово" (completed): успішна повторна відправка та прив'язка результату
        val completedState = errorState.copy(
            status = NoteStatus.COMPLETED,
            title = "Зустріч з клієнтом",
            category = "Робота",
            priority = "HIGH",
            structuredContent = "Заплановано зустріч з клієнтом",
            hasReminder = true,
            reminderDatetime = "2026-10-15 10:00"
        )
        noteDao.update(completedState)

        loaded = noteDao.getNoteById(id)
        Assert.assertEquals(NoteStatus.COMPLETED, loaded!!.status)
        Assert.assertEquals("Зустріч з клієнтом", loaded.title)
        Assert.assertEquals("Робота", loaded.category)
        Assert.assertTrue(loaded.hasReminder)
    }
}
