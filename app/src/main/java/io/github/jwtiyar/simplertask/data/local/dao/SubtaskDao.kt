package io.github.jwtiyar.simplertask.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import kotlinx.coroutines.flow.Flow

@Dao
interface SubtaskDao {

    @Query("SELECT * FROM subtask WHERE taskId = :taskId ORDER BY sortOrder ASC, id ASC")
    fun getSubtasks(taskId: Int): Flow<List<Subtask>>

    @Query("SELECT * FROM subtask WHERE taskId = :taskId ORDER BY sortOrder ASC, id ASC")
    suspend fun getSubtasksForTask(taskId: Int): List<Subtask>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSubtask(subtask: Subtask): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSubtasks(subtasks: List<Subtask>)

    @Update
    suspend fun updateSubtask(subtask: Subtask): Int

    @Delete
    suspend fun deleteSubtask(subtask: Subtask)

    @Query("DELETE FROM subtask WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("DELETE FROM subtask WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: Int)

    @Query("SELECT * FROM subtask ORDER BY taskId ASC, sortOrder ASC, id ASC")
    suspend fun getAllSubtasksForBackup(): List<Subtask>

    @Query("DELETE FROM subtask")
    suspend fun clearAllSubtasks()
}
