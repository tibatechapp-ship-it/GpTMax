package com.tibatech.gptmax.data.repo

import com.tibatech.gptmax.data.db.AgentRunEntity
import com.tibatech.gptmax.data.db.AppDatabase
import com.tibatech.gptmax.data.db.MessageEntity
import com.tibatech.gptmax.data.security.SealedEnvelope
import com.tibatech.gptmax.data.security.SecretVault
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Repository boundary for the Room transcripts (2026-12-06 pre-delivery
 * review — encryption priority). Before this class existed, `SecretVault`
 * sealed ONLY the cloud API key while chat messages and agent-run goals /
 * summaries were stored in Room as PLAINTEXT — even though the SecretVault
 * documentation claimed "Room transcripts are encrypted at the repository
 * boundary". The claim was false; this class makes it true.
 *
 * Every sensitive TEXT column is sealed with the Keystore-backed
 * AES-256-GCM [SecretVault] before it touches disk:
 *
 * - `messages.content`  (chat transcript — the most sensitive data in the app);
 * - `agent_runs.goal`    (what the user asks the agent to do);
 * - `agent_runs.summary` (the run outcome text).
 *
 * Reads decrypt transparently. A row that fails the AEAD tag check renders
 * as the [SealedEnvelope.UNREADABLE] marker — tampered bytes are never
 * shown. Legacy plaintext rows written before this change pass through on
 * read and are re-sealed IN PLACE by a one-time migration, so existing
 * installs upgrade without data loss.
 *
 * The `sessionId`, timestamps and role columns stay plaintext: they carry
 * no user content and keeping them queryable preserves the Room indices.
 */
class TranscriptRepository(private val db: AppDatabase) {

    private val migrated = AtomicBoolean(false)

    // ------------------------------------------------------------ messages

    /** Observation flow with every content column decrypted transparently. */
    fun observe(session: String): Flow<List<MessageEntity>> =
        db.messageDao().observe(session).map { list -> list.map { it.decrypted() } }

    suspend fun insert(message: MessageEntity): Long {
        ensureMigrated()
        return db.messageDao()
            .insert(message.copy(content = SealedEnvelope.sealText(message.content, SecretVault::seal)))
    }

    /** Session-scoped history fetch (DESC as the DAO orders it), decrypted. */
    suspend fun history(session: String, limit: Int): List<MessageEntity> {
        ensureMigrated()
        return db.messageDao().history(session, limit).map { it.decrypted() }
    }

    suspend fun clearSession(session: String) = db.messageDao().clearSession(session)

    // ----------------------------------------------------------- agent runs

    suspend fun insertRun(goal: String, phase: String): Long {
        ensureMigrated()
        return db.agentRunDao()
            .insert(AgentRunEntity(goal = SealedEnvelope.sealText(goal, SecretVault::seal), phase = phase))
    }

    /** Marks a run finished; the summary text is sealed before it lands. */
    suspend fun finishRun(id: Long, phase: String, summary: String, finishedAt: Long) =
        db.agentRunDao().finish(id, phase, SealedEnvelope.sealText(summary, SecretVault::seal), finishedAt)

    fun recentRuns(): Flow<List<AgentRunEntity>> =
        db.agentRunDao().recent().map { list ->
            list.map { run ->
                run.copy(
                    goal = SealedEnvelope.openText(run.goal, SecretVault::open),
                    summary = SealedEnvelope.openText(run.summary, SecretVault::open),
                )
            }
        }

    // ------------------------------------------------------------ migration

    /**
     * One-time upgrade of pre-encryption installs: every legacy plaintext
     * row is sealed IN PLACE. Idempotent per process (the flag is set only
     * on success — a failed pass retries within the session), never
     * throws — a failure leaves the rows legacy and the migration retries.
     */
    suspend fun warmUp(): Unit = ensureMigrated()

    private suspend fun ensureMigrated() {
        // 2026-12-07 review round 4 (mirrors SettingsStore.migrateLegacyKey):
        // the flag is set ONLY on success — a transient failure (Room busy,
        // Keystore cold start) retries on the next insert/history call of
        // this session instead of waiting for the next app launch. Every
        // attempt is runCatching-guarded, so a persistent failure still
        // never breaks a write or a read.
        if (migrated.get()) return
        val done = runCatching {
            db.messageDao().allMessages()
                .filter { SealedEnvelope.isLegacy(it.content) }
                .forEach { m ->
                    db.messageDao().updateMessageContent(
                        m.id,
                        SealedEnvelope.sealText(m.content, SecretVault::seal),
                    )
                }
            db.agentRunDao().allRuns().forEach { r ->
                if (SealedEnvelope.isLegacy(r.goal)) {
                    db.agentRunDao().updateRunGoal(
                        r.id,
                        SealedEnvelope.sealText(r.goal, SecretVault::seal),
                    )
                }
                if (SealedEnvelope.isLegacy(r.summary)) {
                    db.agentRunDao().updateRunSummary(
                        r.id,
                        SealedEnvelope.sealText(r.summary, SecretVault::seal),
                    )
                }
            }
        }.isSuccess
        if (done) migrated.set(true)
    }

    private fun MessageEntity.decrypted(): MessageEntity =
        copy(content = SealedEnvelope.openText(content, SecretVault::open))
}
