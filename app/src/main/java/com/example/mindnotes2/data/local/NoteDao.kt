//Dao - Data access objectt
//initial functions: insert/delete/see all notes
package com.example.mindnotes2.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query("UPDATE notes SET status = :error WHERE id = :id AND status IN (:pending, :sending)")
    suspend fun markQueueError(id: Long, error: String = NoteStatus.ERROR,
        pending: String = NoteStatus.PENDING, sending: String = NoteStatus.SENDING)

    @Query("SELECT * FROM notes WHERE reviewGroupId = :groupId ORDER BY id")
    suspend fun reviewDrafts(groupId: Long): List<NoteEntity>

    @Transaction
    suspend fun storeQueueResult(source: NoteEntity, drafts: List<NoteEntity>): List<NoteEntity> {
        require(drafts.isNotEmpty())
        if (getNoteById(source.id) != source) return emptyList()
        require(source.status in setOf(NoteStatus.PENDING, NoteStatus.ERROR, NoteStatus.SENDING))
        drafts.forEachIndexed { index, draft ->
            val row = draft.copy(id = if (index == 0) source.id else 0L,
                status = NoteStatus.REVIEW, reviewGroupId = source.id, hasReminder = false)
            if (index == 0) update(row) else insert(row)
        }
        return reviewDrafts(source.id)
    }

    @Transaction
    suspend fun confirmReview(id: Long, completed: NoteEntity): Long {
        val draft = getNoteById(id)
        check(draft?.status == NoteStatus.REVIEW) { "Чернетку вже збережено або видалено" }
        update(completed.copy(id = id, createdAt = checkNotNull(draft).createdAt))
        return id
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: NoteEntity): Long

    @Query("SELECT * FROM notes ORDER BY createdAt DESC")
    fun getAllNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getNoteById(id: Long): NoteEntity?

    @Delete
    suspend fun delete(note: NoteEntity): Int //повертає скільки було видалено рядків (має бути 1 або 0 якщо не існує), тому і інт тип

    @Update
    suspend fun update(note: NoteEntity): Int //оновлює нотатку в БД, повертає кількість оновлених рядків

    @Query("UPDATE notes SET category = :newCategory WHERE category = :oldCategory")
    suspend fun updateCategoryName(oldCategory: String, newCategory: String)
}
