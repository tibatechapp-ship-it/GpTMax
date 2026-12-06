package com.tibatech.gptmax.eval

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Fixture model for the agent evaluation benchmark (docs/AGENT-EVAL.md §2).
 * Every fixture is self-contained: its seed workspace, the scripted model
 * transcript, and the expectation are one JSON file under `eval/tasks/`.
 *
 * The transcript is what a small model plausibly emits; `expectedFormatOk`
 * annotates whether the PLAN turn is schema-valid, so the harness's format
 * counter can be verified against hand-computed truth (Phase A: the suite
 * measures the HARNESS first — real model rows come in Phase C).
 */
@Serializable
data class EvalExpectation(
    /** answer_contains | final_file | final_file_contains | file_deleted |
     *  grep_output_has_files | guard_refusal | status_is |
     *  tool_output_contains (v2: deterministic computation tools) */
    val type: String,
    val path: String? = null,
    val content: String? = null,
    val contains: List<String> = emptyList(),
    val tool: String? = null,
    val reasonContains: List<String> = emptyList(),
    val status: String? = null,
)

@Serializable
data class EvalTranscript(
    /** The model's PLAN turn: a JSON array of steps (or broken output). */
    val plan: String,
    /** The model's VALIDATE turn (reviewer verdict protocol). */
    val review: String = "VERDICT: APPROVED — executed plan matches the goal",
)

@Serializable
data class EvalTask(
    val id: String,
    /** READ | SEARCH | EDIT | WORKFLOW | GUARD |
     *  v2 (2026-12-07): MATH | PHYSICS | CHEMISTRY | TERMINAL |
     *  BUGFIX | FEATURE */
    val category: String,
    val prompt: String,
    val maxSteps: Int,
    /** path -> content, seeded into a fresh temp workspace per run. */
    val seed: Map<String, String> = emptyMap(),
    val transcript: EvalTranscript,
    /** Whether the PLAN turn must count as format-ok (counter math check). */
    val expectedFormatOk: Boolean = true,
    val expectation: EvalExpectation,
    val expectNote: String = "",
)

object EvalFixtures {

    val json = Json { ignoreUnknownKeys = true; isLenient = false }

    /**
     * Locates `eval/tasks/` from the Gradle test working directory (the app
     * module dir) or any parent — robust to local and CI layout changes.
     */
    fun locateTasksDir(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(5) {
            val current = dir ?: return@repeat
            val candidate = File(current, "eval/tasks")
            if (candidate.isDirectory && (candidate.listFiles()?.any { it.extension == "json" } == true)) {
                return candidate
            }
            dir = current.parentFile
        }
        error("eval/tasks fixtures not found from ${System.getProperty("user.dir")}")
    }

    fun load(): List<EvalTask> {
        val dir = locateTasksDir()
        val files = dir.listFiles { f -> f.extension == "json" }
            ?: error("eval/tasks directory is unreadable: $dir")
        return files
            .map { f -> json.decodeFromString<EvalTask>(f.readText()) }
            .sortedBy { it.id }
    }
}
