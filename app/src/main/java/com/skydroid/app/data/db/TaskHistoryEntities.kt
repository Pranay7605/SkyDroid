package com.skydroid.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val command: String,
    val source: String,           // "TEXT" or "VOICE"
    val language: String,         // "en-IN", "te-IN", etc.
    val mode: String,             // "LOCAL" or "LLM"
    val status: String,           // "RUNNING", "COMPLETED", "STOPPED", "FAILED", "BLOCKED", "MAX_STEPS"
    val summary: String,
    val stepsCount: Int,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null
)

@Entity(
    tableName = "task_steps",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class TaskStepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val stepNumber: Int,
    val toolName: String,
    val description: String,
    val status: String,           // "OK", "FAILED", "BLOCKED", "CONFIRMED", "DENIED", "NO_CHANGE"
    val screenChanged: Boolean?,
    val timestampMs: Long
)

data class TaskWithSteps(
    val task: TaskEntity,
    val steps: List<TaskStepEntity>
)

@Dao
interface TaskHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TaskEntity): Long

    @Update
    suspend fun updateTask(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStep(step: TaskStepEntity): Long

    @Query("SELECT * FROM tasks ORDER BY startedAtMs DESC")
    fun observeAllTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM task_steps WHERE taskId = :taskId ORDER BY stepNumber ASC, timestampMs ASC")
    fun observeStepsForTask(taskId: Long): Flow<List<TaskStepEntity>>

    @Query("SELECT * FROM task_steps WHERE taskId = :taskId ORDER BY stepNumber ASC, timestampMs ASC")
    suspend fun getStepsForTask(taskId: Long): List<TaskStepEntity>

    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: Long): TaskEntity?

    @Query("DELETE FROM tasks WHERE id = :taskId")
    suspend fun deleteTask(taskId: Long)

    @Query("DELETE FROM tasks")
    suspend fun clearAllTasks()

    @Transaction
    suspend fun completeTask(
        taskId: Long,
        status: String,
        summary: String,
        stepsCount: Int,
        finishedAtMs: Long = System.currentTimeMillis()
    ) {
        val current = getTaskById(taskId) ?: return
        updateTask(
            current.copy(
                status = status,
                summary = summary,
                stepsCount = stepsCount,
                finishedAtMs = finishedAtMs
            )
        )
    }
}

@Database(
    entities = [TaskEntity::class, TaskStepEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SkyDroidDatabase : RoomDatabase() {
    abstract fun taskHistoryDao(): TaskHistoryDao

    companion object {
        @Volatile
        private var instance: SkyDroidDatabase? = null

        fun getInstance(context: Context): SkyDroidDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SkyDroidDatabase::class.java,
                    "skydroid_history.db"
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
        }
    }
}
