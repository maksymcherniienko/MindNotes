//Dao - Data access objectt
//initial functions: insert/delete/see all notes
package com.example.mindnotes2.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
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
