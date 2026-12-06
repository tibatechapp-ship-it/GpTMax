package com.tibatech.gptmax.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// ---------------------------------------------------------------------------
// Entities
// ---------------------------------------------------------------------------

@Entity(
    tableName = "messages",
    // 2026-12-06 review: observe()/history() filter+sort on (sessionId,
    // createdAt) — without the index every conversation open was a full scan.
    indices = [Index("sessionId", "createdAt")],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val role: String,          // "user" | "assistant"
    val content: String,
    val source: String = "",   // "LOCAL" | "CLOUD" | ""
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "agent_runs",
    indices = [Index("startedAt")],
)
data class AgentRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goal: String,
    val phase: String,
    val summary: String = "",
    val startedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long = 0,
)

// ---------------------------------------------------------------------------
// DAOs
// ---------------------------------------------------------------------------

@Dao
interface MessageDao {
    // 2026-12-07 review: id tiebreaker — user+assistant pairs inserted
    // back-to-back share the same millisecond, and the order must not
    // depend on an implicit rowid coincidence.
    @Query("SELECT * FROM messages WHERE sessionId = :session ORDER BY createdAt ASC, id ASC")
    fun observe(session: String): Flow<List<MessageEntity>>

    /**
     * Phase 6 (external review): authoritative, session-scoped history fetch.
     * A project switch must never feed the previous project's thread into a
     * new request — this reads the DB for the CURRENT session id instead of
     * a UI flow that may still hold the old session's list.
     */
    @Query("SELECT * FROM messages WHERE sessionId = :session ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun history(session: String, limit: Int): List<MessageEntity>

    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Query("DELETE FROM messages WHERE sessionId = :session")
    suspend fun clearSession(session: String)

    // TranscriptRepository one-time encryption migration (2026-12-06):
    // legacy plaintext rows are sealed IN PLACE so existing installs upgrade
    // without data loss.

    @Query("SELECT * FROM messages")
    suspend fun allMessages(): List<MessageEntity>

    @Query("UPDATE messages SET content = :content WHERE id = :id")
    suspend fun updateMessageContent(id: Long, content: String)
}

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_runs ORDER BY startedAt DESC LIMIT 50")
    fun recent(): Flow<List<AgentRunEntity>>

    @Insert
    suspend fun insert(run: AgentRunEntity): Long

    @Query("UPDATE agent_runs SET phase = :phase, summary = :summary, finishedAt = :finishedAt WHERE id = :id")
    suspend fun finish(id: Long, phase: String, summary: String, finishedAt: Long)

    // TranscriptRepository one-time encryption migration (2026-12-06).

    @Query("SELECT * FROM agent_runs")
    suspend fun allRuns(): List<AgentRunEntity>

    @Query("UPDATE agent_runs SET goal = :goal WHERE id = :id")
    suspend fun updateRunGoal(id: Long, goal: String)

    @Query("UPDATE agent_runs SET summary = :summary WHERE id = :id")
    suspend fun updateRunSummary(id: Long, summary: String)
}

// ---------------------------------------------------------------------------
// Database
// ---------------------------------------------------------------------------

@Database(
    entities = [MessageEntity::class, AgentRunEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun agentRunDao(): AgentRunDao

    companion object {
        /**
         * v1 -> v2: add the hot-query indices. Data-preserving on purpose —
         * 2026-12-06 review removed fallbackToDestructiveMigration(): a
         * version bump must never silently WIPE the user's chat transcript
         * and agent-run history.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS " +
                        "index_messages_sessionId_createdAt ON messages(sessionId, createdAt)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_agent_runs_startedAt ON agent_runs(startedAt)",
                )
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "gptmax.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
