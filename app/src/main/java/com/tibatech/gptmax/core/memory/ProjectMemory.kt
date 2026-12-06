package com.tibatech.gptmax.core.memory

import java.io.File
import java.security.MessageDigest
import kotlin.math.ln
import kotlin.math.pow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Phase 9 (2026-12-05 field report: "expand the memory and the terminal
 * commands — professional, better than the big cloud agents").
 *
 * v1 stored flat `[kind] text` lines and recalled "the newest N" — better
 * than nothing, but a real developer memory must decide WHICH facts matter
 * for THIS goal, not which ones happen to be recent. v2 upgrades the store
 * in place (old JSON files decode unchanged — every new field has a
 * default):
 *
 * - [MemoryFact] carries `priority` (kind-derived, overridable), `pinned`
 *   (never evicted), `hits` (usage reinforcement) and `lastUsed`;
 * - [remember] CONSOLIDATES duplicates instead of ignoring them: re-hitting
 *   the same fact raises its `hits`, which is how a repeated failure gets
 *   louder, not older;
 * - eviction is SCORED, not oldest-first: kind weight + recency (7-day
 *   half-life) + frequency − group redundancy. The largest kind group
 *   decays, so a flood of low-value `file` facts can never wash out scarce
 *   `error`/`decision`/`preference` facts; pinned facts always survive
 *   (bounded by [MAX_PINNED]);
 * - [recall] is GOAL-AWARE: fact tokens overlapping the user's goal get a
 *   relevance boost, so planning "fix the patch failure in App.kt" recalls
 *   the App.kt error fact first, not the newest random run note. Output
 *   ordering keeps the v1 contract: selected facts, oldest first;
 * - [pin]/[forget]/[stats]/[inspect] give the UI and tests real control.
 *
 * Durability contract unchanged: keyed per workspace (SHA-256 file name),
 * atomic tmp+rename writes, tolerant reads (corrupt file -> empty, never a
 * crash), `remember` never throws. Pure Kotlin: JVM-testable.
 */
@Serializable
data class MemoryFact(
    val kind: String,
    val text: String,
    val at: Long,
    /** v2: eviction resistance 0..1; defaults to the kind's weight. */
    val priority: Double = ProjectMemory.DEFAULT_PRIORITY(kind),
    /** v2: pinned facts are never evicted (bounded by [MAX_PINNED]). */
    val pinned: Boolean = false,
    /** v2: reinforcement counter — every re-observation bumps this. */
    val hits: Int = 1,
    /** v2: last time this fact was written/hit (drives recency). */
    val lastUsed: Long = at,
    /**
     * v3 (2026-12-07, memory-poisoning research): WHERE the fact came from —
     * "agent" (model/tool output) vs "user" (explicit pin/notes). Research
     * (MemPoison 2026) shows agent-written memory is an attacker-controllable
     * channel; the provenance tag lets future recall policies weight
     * user-authored facts above agent-authored ones.
     */
    val provenance: String = "agent",
)

class ProjectMemory(private val dir: File) {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 2026-12-06 review: chat and agent coroutines call remember/forget/pin
     * on the SAME instance concurrently — the old read-modify-write race
     * plus the shared `.tmp` name could corrupt the store (readFacts then
     * returns empty and the next write WIPES every fact). All mutating
     * entry points are serialized on this lock; the tmp file is per-writer
     * and a corrupt file is QUARANTINED, never silently overwritten.
     */
    private val lock = Any()

    /**
     * Records a fact for [workspaceKey].
     *
     * - duplicate (kind, text): CONSOLIDATED — `hits` bumps (capped at
     *   [HIT_MAX]) and `lastUsed` refreshes, so the fact survives eviction
     *   longer instead of growing the store;
     * - new fact: appended with [priority] (or the kind default), then the
     *   store is trimmed to [MAX_FACTS] by SCORED eviction (lowest score,
     *   never pinned);
     * - oversized text is capped; blank text is ignored. Never throws — a
     *   memory failure must not fail a run.
     */
    fun remember(workspaceKey: String?, kind: String, text: String, priority: Double? = null) {
        // 2026-12-07 memory-poisoning hardening: memory text is written from
        // model/tool output — control characters and overflow are stripped
        // at WRITE time (InferenceSafety.sanitize also caps at TEXT_MAX), so
        // a poisoned fact can never smuggle control sequences into every
        // future plan prompt.
        val clean = com.tibatech.gptmax.core.guardrails.InferenceSafety
            .sanitize(text, TEXT_MAX).trim()
        if (clean.isEmpty()) return
        runCatching {
            synchronized(lock) {
                val file = fileFor(workspaceKey)
                val facts = readFacts(file).toMutableList()
                val now = System.currentTimeMillis()
                // 2026-12-07 review: dedup must compare the STORED (capped)
                // kind — comparing the full kind against a truncated stored
                // value made consolidation silently miss for kinds over
                // KIND_MAX and append a duplicate on every call.
                val cappedKind = kind.trim().take(KIND_MAX)
                val existing = facts.indexOfFirst { it.kind == cappedKind && it.text == clean }
                if (existing >= 0) {
                    // Consolidation: a repeated fact is a RELEVANT fact.
                    val old = facts[existing]
                    facts[existing] = old.copy(
                        hits = (old.hits + 1).coerceAtMost(HIT_MAX),
                        lastUsed = now,
                    )
                    writeFacts(file, facts)
                    return@runCatching
                }
                facts += MemoryFact(
                    kind = cappedKind,
                    text = clean.take(TEXT_MAX),
                    at = now,
                    priority = (priority ?: DEFAULT_PRIORITY(cappedKind)).coerceIn(0.0, 1.0),
                    hits = 1,
                    lastUsed = now,
                )
                evictToCap(facts)
                writeFacts(file, facts)
            }
        }
    }

    /**
     * Goal-aware, score-ranked recall. Selection picks the top [limit]
     * facts by score (relevance to [goal] boosts matches), then returns
     * them CHRONOLOGICALLY (oldest of the selected first — the v1 contract
     * the plan prompt relies on), truncated to [budgetChars] when a
     * positive budget is given.
     */
    fun recall(
        workspaceKey: String?,
        limit: Int = RECALL_LIMIT,
        goal: String? = null,
        budgetChars: Int = Int.MAX_VALUE,
    ): List<String> =
        runCatching {
            val facts = readFacts(fileFor(workspaceKey))
            if (facts.isEmpty()) return emptyList()
            val goalTokens = tokenize(goal)
            val now = System.currentTimeMillis()
            val groupSizes = facts.groupingBy { it.kind }.eachCount()
            // Explicit insertion-index tie-breaks: clock granularity can
            // collapse thousands of remembers into one millisecond, so on
            // equal scores "newest" must mean HIGHEST INSERTION INDEX —
            // never a timestamp race that flips between devices/runs.
            val ranked = facts.withIndex()
                .map { (idx, fact) ->
                    Triple(
                        idx,
                        fact,
                        scoreOf(fact, now, goalTokens, groupSizes[fact.kind] ?: 1, facts.size),
                    )
                }
            val selected = ranked
                .sortedWith(
                    compareByDescending<Triple<Int, MemoryFact, Double>> { it.third }
                        .thenByDescending { it.first }, // tie: newest inserted first
                )
                .take(limit.coerceAtLeast(0))
                // Chronological reading order (v1 contract), index tie-break.
                .sortedWith(
                    compareBy<Triple<Int, MemoryFact, Double>> { it.second.at }.thenBy { it.first },
                )
            val lines = mutableListOf<String>()
            var used = 0
            for ((_, fact, _) in selected) {
                val line = "[${fact.kind}] ${fact.text}"
                if (used + line.length > budgetChars) break
                lines += line
                used += line.length
            }
            lines
        }.getOrDefault(emptyList())

    /**
     * Pins every fact whose text contains [contains] (case-insensitive).
     * Refused (returns false) when [MAX_PINNED] is already reached — pins
     * must never become an unbounded eviction bypass. Idempotent.
     */
    fun pin(workspaceKey: String?, contains: String, pinned: Boolean = true): Boolean =
        runCatching {
            if (contains.isBlank()) return false
            synchronized(lock) {
                val file = fileFor(workspaceKey)
                val facts = readFacts(file).toMutableList()
                val matches = facts.filter { it.pinned != pinned && it.text.contains(contains, ignoreCase = true) }
                if (matches.isEmpty()) return false
                if (pinned && facts.count { it.pinned } + matches.size > MAX_PINNED) return false
                for (i in facts.indices) {
                    if (facts[i].text.contains(contains, ignoreCase = true)) {
                        facts[i] = facts[i].copy(pinned = pinned)
                    }
                }
                writeFacts(file, facts)
                true
            }
        }.getOrDefault(false)

    /** Removes every fact containing [contains]; returns how many were dropped. */
    fun forget(workspaceKey: String?, contains: String): Int =
        runCatching {
            if (contains.isBlank()) return 0
            synchronized(lock) {
                val file = fileFor(workspaceKey)
                val facts = readFacts(file)
                val kept = facts.filterNot { it.text.contains(contains, ignoreCase = true) }
                val removed = facts.size - kept.size
                if (removed > 0) writeFacts(file, kept)
                removed
            }
        }.getOrDefault(0)

    /** Number of stored facts (diagnostics). */
    fun count(workspaceKey: String?): Int =
        runCatching { readFacts(fileFor(workspaceKey)).size }.getOrDefault(0)

    /** Raw read-only view for diagnostics, UI and tests. */
    fun inspect(workspaceKey: String?): List<MemoryFact> =
        runCatching { readFacts(fileFor(workspaceKey)) }.getOrDefault(emptyList())

    data class MemoryStats(
        val total: Int,
        val byKind: Map<String, Int>,
        val pinned: Int,
        val totalHits: Int,
        val oldestAt: Long?,
        val newestAt: Long?,
    )

    fun stats(workspaceKey: String?): MemoryStats {
        val facts = inspect(workspaceKey)
        return MemoryStats(
            total = facts.size,
            byKind = facts.groupingBy { it.kind }.eachCount(),
            pinned = facts.count { it.pinned },
            totalHits = facts.sumOf { it.hits },
            oldestAt = facts.minOfOrNull { it.at },
            newestAt = facts.maxOfOrNull { it.at },
        )
    }

    /** Clears one workspace's memory (idempotent). */
    fun clear(workspaceKey: String?) {
        // 2026-12-07 review: [clear] is a MUTATOR like remember/pin/forget —
        // it must hold [lock], otherwise a concurrent remember() can delete-
        // then-recreate the file behind it and the user's "clear memory"
        // is silently undone (lost-update race the lock exists to prevent).
        runCatching {
            synchronized(lock) { fileFor(workspaceKey).delete() }
        }
    }

    // ---------------------------------------------------------------- scoring

    /**
     * Scored eviction: drop the LOWEST-scored unpinned fact until the store
     * fits. Score = kind weight + recency (7-day half-life) + frequency
     * (log scale) − group redundancy, so the largest kind group decays and
     * scarce high-value kinds (error/decision/preference) survive a flood
     * of `file` facts. Facts with equal scores fall back to insertion
     * order — uniform stores keep the v1 oldest-first eviction that the
     * regression tests pin.
     */
    private fun evictToCap(facts: MutableList<MemoryFact>) {
        if (facts.size <= MAX_FACTS) return
        val now = System.currentTimeMillis()
        while (facts.size > MAX_FACTS) {
            val groupSizes = facts.groupingBy { it.kind }.eachCount()
            // Two-key comparison (score, then insertion index): score*1e9+idx
            // arithmetic loses the index to double precision (~17 units at
            // score 0.285), so the tie-break must be an exact second key.
            // Lowest index = oldest insertion on equal scores, which keeps
            // the v1 oldest-first eviction contract deterministic.
            val victim = facts.withIndex()
                .filter { !it.value.pinned }
                .minWithOrNull(
                    compareBy(
                        { (idx, fact) ->
                            scoreOf(fact, now, emptySet(), groupSizes[fact.kind] ?: 1, facts.size)
                        },
                        { (idx, _) -> idx },
                    ),
                )
                ?: return // every fact pinned — store may exceed the cap, bounded by MAX_PINNED
            facts.removeAt(victim.index)
        }
    }

    internal fun scoreOf(
        fact: MemoryFact,
        nowMs: Long,
        goalTokens: Set<String>,
        groupSize: Int,
        totalFacts: Int,
    ): Double {
        val kindW = fact.priority.coerceIn(0.0, 1.0)
        val ageDays = ((nowMs - fact.lastUsed).coerceAtLeast(0)) / 86_400_000.0
        val recency = 0.5.pow(ageDays / 7.0) // 7-day half-life
        val freq = (ln((1 + fact.hits).toDouble()) / ln(HIT_SATURATION)).coerceIn(0.0, 1.0)
        val relevance = if (goalTokens.isEmpty()) 0.0 else relevanceOf(fact, goalTokens)
        val redundancy = if (totalFacts > 0) groupSize.toDouble() / totalFacts else 0.0
        return 0.42 * kindW + 0.18 * recency + 0.15 * freq + 0.25 * relevance - 0.10 * redundancy
    }

    /** Token overlap between the fact text and the goal, normalized 0..1. */
    private fun relevanceOf(fact: MemoryFact, goalTokens: Set<String>): Double {
        if (goalTokens.isEmpty()) return 0.0
        val factTokens = tokenize(fact.text)
        if (factTokens.isEmpty()) return 0.0
        val hits = factTokens.count { it in goalTokens }
        val denominator = minOf(goalTokens.size, RELEVANCE_WINDOW)
        return (hits.toDouble() / denominator).coerceIn(0.0, 1.0)
    }

    internal fun tokenize(text: String?): Set<String> {
        if (text.isNullOrBlank()) return emptySet()
        return text.lowercase()
            .split(TOKEN_SPLIT)
            .filter { it.length > 1 }
            .toSet()
    }

    // ---------------------------------------------------------------- storage

    private fun readFacts(file: File): List<MemoryFact> =
        if (!file.exists()) emptyList()
        else runCatching {
            json.decodeFromString(
                ListSerializer(MemoryFact.serializer()),
                file.readText(Charsets.UTF_8),
            )
        }.getOrElse {
            // Corrupt store: QUARANTINE the file so diagnostics are possible
            // and the next write starts from empty instead of racing a file
            // a concurrent reader might still be parsing.
            runCatching {
                file.renameTo(File(dir, file.name + ".corrupt-" + System.currentTimeMillis()))
            }
            emptyList()
        }

    private fun writeFacts(file: File, facts: List<MemoryFact>) {
        dir.mkdirs()
        // Per-writer tmp name: a shared ".tmp" let two concurrent writers
        // interleave into one file and produce a corrupt rename target.
        val tmp = File(dir, file.name + ".tmp-" + Thread.currentThread().id)
        tmp.writeText(
            json.encodeToString(ListSerializer(MemoryFact.serializer()), facts),
            Charsets.UTF_8,
        )
        if (!tmp.renameTo(file)) tmp.delete()
    }

    /**
     * Workspace URIs contain slashes/colons and can be very long — the
     * on-disk file name is a stable SHA-256 prefix of the key instead.
     */
    private fun fileFor(workspaceKey: String?): File {
        val key = workspaceKey?.trim().orEmpty().ifEmpty { DEFAULT_KEY }
        val hex = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "memory-${hex.take(24)}.json")
    }

    companion object {
        /** Fact cap per workspace — SCORED eviction beyond this. */
        const val MAX_FACTS = 120

        /** Per-fact text cap (chars). */
        const val TEXT_MAX = 280

        /** Per-fact kind cap (chars). */
        const val KIND_MAX = 24

        /** Facts a plan prompt receives by default. */
        const val RECALL_LIMIT = 12

        /** Pinned facts can never be evicted; this bounds them. */
        const val MAX_PINNED = 24

        /** Reinforcement cap per fact. */
        const val HIT_MAX = 99

        /** Hits at which the frequency component saturates (ln-based). */
        internal const val HIT_SATURATION = 6.0

        /** Goal tokens beyond this do not further dilute relevance. */
        internal const val RELEVANCE_WINDOW = 8

        /** v1 kinds kept + v2 kinds (weights drive scoring/eviction). */
        const val KIND_RUN = "run"
        const val KIND_FILE = "file"
        const val KIND_ERROR = "error"
        const val KIND_DECISION = "decision"
        const val KIND_PREFERENCE = "preference"
        const val KIND_PROJECT = "project"

        /**
         * 2026-12-07 methodology upgrade: a LESSON is the post-mortem of a
         * failure — what failed, WHY, and what to try next — recorded by
         * the agent loop and recalled goal-aware before similar tasks
         * (the scientific method, step 7). Just under KIND_ERROR in
         * eviction resistance: a lesson carries the NEXT ACTION, not just
         * the failure fact.
         */
        const val KIND_LESSON = "lesson"

        /**
         * Default eviction resistance per kind. Errors and decisions are
         * the most expensive facts to lose (they prevent repeated failures
         * and repeat work); run notes are the cheapest (history).
         */
        fun DEFAULT_PRIORITY(kind: String): Double = when (kind) {
            KIND_ERROR -> 0.90
            KIND_LESSON -> 0.88
            KIND_DECISION -> 0.85
            KIND_PREFERENCE -> 0.80
            KIND_PROJECT -> 0.70
            KIND_FILE -> 0.45
            KIND_RUN -> 0.35
            else -> 0.55
        }

        private const val DEFAULT_KEY = "default"
        private val TOKEN_SPLIT = Regex("[^\\p{L}\\p{Nd}]+")
    }
}
