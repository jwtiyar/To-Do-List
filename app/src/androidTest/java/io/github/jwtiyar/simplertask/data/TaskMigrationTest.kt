package io.github.jwtiyar.simplertask.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.jwtiyar.simplertask.data.local.MIGRATION_5_6
import io.github.jwtiyar.simplertask.data.local.MIGRATION_6_7
import io.github.jwtiyar.simplertask.data.local.MIGRATION_1_2
import io.github.jwtiyar.simplertask.data.local.MIGRATION_2_3
import io.github.jwtiyar.simplertask.data.local.MIGRATION_3_4
import io.github.jwtiyar.simplertask.data.local.MIGRATION_4_5
import io.github.jwtiyar.simplertask.data.local.TaskDatabase
import io.github.jwtiyar.simplertask.data.local.entity.Subtask
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskMigrationTest {
    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        TaskDatabase::class.java
    )
    @Test
    fun versionOneTaskSurvivesAllUpgrades() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-one-to-six-check"
        context.deleteDatabase(name)
        val old = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            old.execSQL("""CREATE TABLE task (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL, description TEXT NOT NULL,
                isCompleted INTEGER NOT NULL, dueDateMillis INTEGER
            )""".trimIndent())
            old.execSQL("INSERT INTO task (id, title, description, isCompleted) VALUES (9, 'Original task', 'Keep notes', 0)")
            old.version = 1
        } finally {
            old.close()
        }
        val upgraded = Room.databaseBuilder(context, TaskDatabase::class.java, name)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .build()
        try {
            assertEquals("Original task", upgraded.taskDao().getTaskById(9)?.title)
            assertEquals("Keep notes", upgraded.taskDao().getTaskById(9)?.description)
            assertEquals(6, upgraded.categoryDao().getCategoryCount())
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun versionFiveTaskSurvivesUpgradeToSix() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-five-to-six-check"
        context.deleteDatabase(name)
        val old = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null)
        try {
            old.execSQL("""CREATE TABLE task (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                title TEXT NOT NULL, description TEXT NOT NULL,
                isCompleted INTEGER NOT NULL, dueDateMillis INTEGER,
                priority TEXT NOT NULL DEFAULT 'MEDIUM', notificationId INTEGER,
                isSaved INTEGER NOT NULL DEFAULT 0, isArchived INTEGER NOT NULL DEFAULT 0,
                recurrenceType TEXT, recurrenceInterval INTEGER NOT NULL DEFAULT 1,
                recurrenceEndDate INTEGER, parentTaskId INTEGER
            )""".trimIndent())
            old.execSQL("INSERT INTO task (id, title, description, isCompleted) VALUES (7, 'Keep this task', '', 0)")
            old.version = 5
        } finally {
            old.close()
        }
        val upgraded = Room.databaseBuilder(context, TaskDatabase::class.java, name)
            .addMigrations(MIGRATION_5_6, MIGRATION_6_7).build()
        try {
            assertEquals("Keep this task", upgraded.taskDao().getTaskById(7)?.title)
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun versionSixTaskKeepsDataAndGainsChecklistTableOnUpgradeToSeven() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-six-to-seven-check"
        context.deleteDatabase(name)
        try {
            helper.createDatabase(name, 6).apply {
                execSQL(
                    "INSERT INTO category (id, name, color, createdAt) VALUES (1, 'Work', -14776091, 0)"
                )
                execSQL(
                    """INSERT INTO task (
                        id, title, description, isCompleted, isSaved, isArchived,
                        priority, recurrenceInterval, categoryId
                    ) VALUES (11, 'Keep me', 'notes', 0, 0, 0, 'MEDIUM', 1, 1)"""
                )
                close()
            }
            helper.runMigrationsAndValidate(name, 7, true, MIGRATION_6_7).close()

            val upgraded = Room.databaseBuilder(context, TaskDatabase::class.java, name)
                .addMigrations(MIGRATION_6_7)
                .allowMainThreadQueries()
                .build()
            try {
                val task = upgraded.taskDao().getTaskById(11)
                assertEquals("Keep me", task?.title)
                assertEquals("notes", task?.description)
                assertEquals(1, task?.categoryId)
                upgraded.subtaskDao().insertSubtask(
                    Subtask(taskId = 11, title = "Step", sortOrder = 0)
                )
                assertEquals(1, upgraded.subtaskDao().getSubtasksForTask(11).size)
            } finally {
                upgraded.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
