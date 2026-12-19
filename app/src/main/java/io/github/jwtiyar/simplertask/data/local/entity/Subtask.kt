package io.github.jwtiyar.simplertask.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A checklist item belonging to a [Task]. Children are owned by their parent and are
 * removed automatically when the parent is deleted.
 */
@Entity(
    tableName = "subtask",
    foreignKeys = [
        ForeignKey(
            entity = Task::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class Subtask(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val taskId: Int,
    val title: String,
    val isCompleted: Boolean = false,
    val sortOrder: Int = 0
)
