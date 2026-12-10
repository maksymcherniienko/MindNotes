package com.example.mindnotes2.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Константи статусів життєвого циклу запиту згідно зі специфікацією FSM.
 */
object NoteStatus {
    const val PENDING = "Очікує"
    const val SENDING = "Надсилається"
    const val REVIEW = "На перегляді"
    const val COMPLETED = "Готово"
    const val ERROR = "Помилка"
}

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val rawText: String = "",
    val status: String = NoteStatus.COMPLETED,
    val title: String = "",
    val category: String = "",
    val priority: String = "MEDIUM",
    val formatType: String = "TEXT",
    val structuredContent: String = "",
    val hasReminder: Boolean = false,
    val reminderDatetime: String? = null,
    val reasoning: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long? = null,
    val reviewGroupId: Long? = null,
    val pendingReminderDate: String? = null
)
