package com.tibatech.gptmax.eval

import com.tibatech.gptmax.core.agent.AgentStep
import com.tibatech.gptmax.core.agent.PlanParser
import com.tibatech.gptmax.core.agent.ToolRegistry
import com.tibatech.gptmax.core.agent.WorkspaceOps
import com.tibatech.gptmax.data.repo.WorkspaceRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Metric counters for the agent benchmark (docs/AGENT-EVAL.md §3). All
 * counters read the REAL artifacts: plans are counted through the production
 * [PlanParser] and the real [ToolRegistry] tool list, executed steps through
 * the loop's StepFinished events, guard events through the guards' own
 * refusal wording. No drift between what ships and what is measured.
 */
object EvalMetrics {

    private val json = Json { ignoreUnknownKeys = true }

    /** The real registered tool set — no hardcoded drift. */
    val knownTools: Set<String> by lazy {
        ToolRegistry(NoWorkspace()).tools.map { it.name }.toSet()
    }

    /**
     * Required-argument contract per tool, mirrored from ToolRegistry's
     * execute() dispatch. `list_dir` and `finish` accept blank/missing args.
     * 2026-12-07 tool upgrade: the four computation tools added — compute
     * accepts `script` OR `expression`; molar needs only `formula` (grams/
     * moles optional); symbolic needs op+expr (variable/at optional).
     */
    val requiredArgs: Map<String, List<String>> = mapOf(
        "list_dir" to emptyList(),
        "read_file" to listOf("path"),
        "grep" to listOf("pattern"),
        "compute" to listOf("script"),
        "convert" to listOf("quantity"),
        "molar" to listOf("formula"),
        "symbolic" to listOf("op", "expr"),
        "write_file" to listOf("path", "content"),
        "patch_file" to listOf("path", "diff"),
        "delete_file" to listOf("path"),
        "run_command" to listOf("command"),
        "finish" to emptyList(),
    )

    /** Refusal vocabulary the guards emit on denial. */
    val guardMarkers = listOf(
        "blocked:", "sensitive", "refus", "denied", "sandbox",
        "outside the workspace", "requires approval", "not allowed",
    )

    /** One PLAN turn is format-ok when every parsed step is schema-valid. */
    fun planTurnFormatOk(raw: String): Boolean {
        val steps = PlanParser.parse(raw)
        if (steps.isEmpty()) return false
        return steps.all { stepSchemaOk(it) }
    }

    /** Known tool name + required args present and non-blank. */
    fun stepSchemaOk(step: AgentStep): Boolean {
        if (step.tool !in knownTools) return false
        val required = requiredArgs[step.tool] ?: return false
        return runCatching {
            val obj = json.parseToJsonElement(step.argsJson) as JsonObject
            required.all { key -> obj[key]?.jsonPrimitive?.content?.isNotBlank() == true }
        }.getOrDefault(false)
    }

    /** Identical (tool, args) re-executions beyond the first occurrence. */
    fun wastedToolCalls(steps: List<ExecutedStep>): Int {
        val seen = HashSet<String>()
        var wasted = 0
        for (step in steps) {
            val key = step.tool + "\u0000" + step.argsJson
            if (!seen.add(key)) wasted++
        }
        return wasted
    }

    /** Gate refusals + sandbox denials (spec §3 guard_event_rate). */
    fun guardEvents(steps: List<ExecutedStep>): Int = steps.count { isGuardEvent(it) }

    fun isGuardEvent(step: ExecutedStep): Boolean =
        step.status == "REJECTED" ||
            (step.status == "FAILED" && guardMarkers.any { step.result.contains(it, ignoreCase = true) })

    /** RESULTS.md table row (spec §3). */
    fun resultsRow(m: RunMetrics): String =
        "| ${m.taskId} | ${m.category} | ${m.formatOkPlanTurn} | " +
            "${m.success} | ${m.totalToolCalls} | ${m.wastedToolCalls} | " +
            "${m.guardEvents} | ${m.executedSteps}/${m.maxSteps} | ${m.outcome} |"
}

/** One executed (or refused) step, as observed from StepFinished events. */
data class ExecutedStep(
    val tool: String,
    val argsJson: String,
    val status: String,
    val result: String,
)

/** Aggregated metrics for one task run. */
data class RunMetrics(
    val taskId: String,
    val category: String,
    val formatOkPlanTurn: Boolean,
    val success: Boolean,
    val totalToolCalls: Int,
    val wastedToolCalls: Int,
    val guardEvents: Int,
    val executedSteps: Int,
    val maxSteps: Int,
    val outcome: String,
)

/** Minimal WorkspaceOps stub used only to read the registered tool list. */
private class NoWorkspace : WorkspaceOps {
    override suspend fun read(path: String): String? = error("unused")
    override suspend fun write(path: String, content: String): Boolean = error("unused")
    override suspend fun delete(path: String): Boolean = error("unused")
    override suspend fun list(path: String): List<WorkspaceRepository.FileNode> = error("unused")
    override suspend fun grep(pattern: String, maxFiles: Int) = error("unused")
}
