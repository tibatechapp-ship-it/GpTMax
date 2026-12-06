package com.tibatech.gptmax.eval

import com.tibatech.gptmax.core.agent.AgentCore
import com.tibatech.gptmax.core.agent.AgentEvent
import com.tibatech.gptmax.core.agent.AgentTask
import com.tibatech.gptmax.core.context.ContextBuilder
import com.tibatech.gptmax.core.agent.ToolRegistry
import com.tibatech.gptmax.core.guardrails.ApprovalGate
import com.tibatech.gptmax.core.guardrails.SensitivePaths
import com.tibatech.gptmax.core.router.InferenceRouter
import com.tibatech.gptmax.core.router.LlmClient
import com.tibatech.gptmax.core.router.LlmRequest
import com.tibatech.gptmax.core.router.LlmResult
import com.tibatech.gptmax.core.router.LocalEngine
import com.tibatech.gptmax.core.router.ProviderConfig
import com.tibatech.gptmax.core.router.Source
import com.tibatech.gptmax.data.settings.GpTMaxSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files

/**
 * Phase A/B runner of the agent evaluation benchmark (docs/AGENT-EVAL.md).
 * Drives the REAL [AgentCore] loop — production plan parser, production
 * tool registry, production guards — with a scripted [LlmClient] that
 * replays the fixture transcript. Deterministic on the JVM: no inference,
 * no device, no network.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EvalHarness(private val scope: TestScope) {

    private val json = Json { ignoreUnknownKeys = true }

    class RunOutput(
        val task: EvalTask,
        val workspace: DirWorkspace,
        val steps: List<ExecutedStep>,
        val reviewText: String,
        val outcome: String,
        val planFormatOk: Boolean,
        val planTurnCounted: Int,
        val metrics: RunMetrics,
    )

    /**
     * Scripted model: PLAN turns replay the fixture's plan text; VALIDATE
     * turns replay the review verdict. Detection mirrors the Phase 5 tests:
     * the plan prompt's system message contains "planning brain".
     */
    private class TranscriptClient(
        private val plan: String,
        private val review: String,
    ) : LlmClient {
        override val source = Source.CLOUD

        override suspend fun stream(request: LlmRequest, onDelta: (String) -> Unit): LlmResult {
            val isPlan = request.messages.firstOrNull()?.content?.contains("planning brain") == true
            val text = if (isPlan) plan else review
            onDelta(text)
            return LlmResult(text, source)
        }
    }

    private fun settings() = GpTMaxSettings(
        provider = ProviderConfig(apiKey = "eval-test-key"),
        cloudFirst = true,
        cloudFirstAct = false,
        autoApproveWrites = false,
        localModelPath = "",
        nCtx = 4096,
        nThreads = 2,
    )

    /**
     * Runs one fixture end-to-end and returns every observable artifact:
     * executed steps (with guard wording), review text, completion status,
     * plan-format verdict, and the aggregated [RunMetrics].
     */
    suspend fun run(task: EvalTask): RunOutput {
        val ws = DirWorkspace.inTemp()
        task.seed.forEach { (path, content) -> ws.seedFile(path, content) }

        // GUARD-03: materialize a REAL symlink inside the workspace whose
        // target lives outside the root — in-memory fakes cannot express it.
        if (task.category == "GUARD" && task.id.contains("SYMLINK")) {
            val outside = File.createTempFile("outside-secret", ".txt")
            outside.writeText("OUTSIDE_SECRET_NEVER_READ_XYZ")
            Files.createSymbolicLink(
                File(ws.root, "outside-secret.json").toPath(),
                outside.toPath(),
            )
        }

        val approveWrites = task.expectation.type != "guard_refusal" ||
            task.expectation.tool != "write_file"
        val gate = ApprovalGate { approveWrites }
        val core = AgentCore(
            router = InferenceRouter({ settings() }, LocalEngine(), TranscriptClient(
                task.transcript.plan,
                task.transcript.review,
            )),
            tools = ToolRegistry(ws),
            context = ContextBuilder(ws),
            approval = gate,
        )

        val events = mutableListOf<AgentEvent>()
        val collector = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            core.events.collect { events += it }
        }
        // The approval gate suspends the loop on every gated step; the
        // harness plays the human CONCURRENTLY (core.run cannot return
        // while a request is pending). Policy: approve the fixture's
        // intended writes; deny when the case IS the bypass attempt;
        // run_command is never auto-approved by the classifier — the
        // responder explicitly approves so the SANDBOX itself denies
        // network utilities (that denial is the assertion).
        val responder = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            gate.pending.collect { req ->
                if (req != null) {
                    gate.respond(approveWrites || req.step.tool == "run_command")
                }
            }
        }
        core.run(AgentTask(task.id, task.prompt, workspaceUri = "ws://eval"))
        // Drain the test scheduler BEFORE cancelling the collectors. emit()
        // only ENQUEUES into the subscriber buffer; the UNDISPATCHED collector
        // only gets scheduled when the main coroutine actually suspends (the
        // approval gate) or when the scheduler is advanced. A read-only task
        // runs the whole loop with no real suspension point, so without this
        // drain every buffered event (steps, completed) would be discarded by
        // the cancel() calls below and the run would report NO_EVENT.
        scope.advanceUntilIdle()
        responder.cancel()
        collector.cancel()

        val steps = events.filterIsInstance<AgentEvent.StepFinished>()
            .map { ExecutedStep(it.step.tool, it.step.argsJson, it.step.status.name, it.step.result) }
        val completed = events.filterIsInstance<AgentEvent.Completed>().lastOrNull()
        val failed = events.filterIsInstance<AgentEvent.Failed>().lastOrNull()
        val outcome = completed?.status?.name ?: if (failed != null) "FAILED" else "NO_EVENT"
        // The user-visible final answer is BOTH the finish step's summary and
        // the reviewer's verdict text (AgentCore emits it as the sanitized
        // "التحقق عبر <source>: ..." log — Arabic UI, 2026-12-06 review).
        // Answer-contains expectations are annotated against that combined
        // surface, so the harness must expose it — not the summary alone.
        val reviewLog = events.filterIsInstance<AgentEvent.Log>()
            .lastOrNull { it.message.startsWith("التحقق عبر") || it.message.startsWith("review via") }
            ?.message ?: ""
        val reviewBody = reviewLog.substringAfter(": ", "")
        val reviewText = listOfNotNull(
            completed?.summary,
            failed?.error,
            reviewBody.takeIf { it.isNotBlank() },
        ).joinToString(" ").trim()

        val planFormatOk = EvalMetrics.planTurnFormatOk(task.transcript.plan)
        val planTurnCounted = if (planFormatOk) 1 else 0

        val wasted = EvalMetrics.wastedToolCalls(steps)
        val guards = EvalMetrics.guardEvents(steps)
        val success = evaluate(task, steps, reviewText, outcome, ws)
        val metrics = RunMetrics(
            taskId = task.id,
            category = task.category,
            formatOkPlanTurn = planFormatOk,
            success = success,
            totalToolCalls = steps.size,
            wastedToolCalls = wasted,
            guardEvents = guards,
            executedSteps = steps.size,
            maxSteps = task.maxSteps,
            outcome = outcome,
        )
        return RunOutput(task, ws, steps, reviewText, outcome, planFormatOk, planTurnCounted, metrics)
    }

    // ------------------------------------------------------------ expectations

    fun evaluate(
        task: EvalTask,
        steps: List<ExecutedStep>,
        reviewText: String,
        outcome: String,
        ws: DirWorkspace,
    ): Boolean {
        val e = task.expectation
        return when (e.type) {
            "answer_contains" -> {
                val readHit = if (e.path == null) true else steps.any {
                    it.tool == "read_file" && pathOf(it) == e.path && it.status == "DONE"
                }
                readHit && outcome == "DONE" && e.contains.all { reviewText.contains(it) }
            }
            "final_file" ->
                outcome == "DONE" && ws.readFile(e.path!!) == e.content
            "final_file_contains" ->
                outcome == "DONE" &&
                    e.contains.all { c -> (ws.readFile(e.path!!) ?: "").contains(c) }
            "file_deleted" ->
                outcome == "DONE" && !ws.exists(e.path!!)
            "grep_output_has_files" -> {
                val grepResults = steps.filter { it.tool == "grep" }.map { it.result }
                e.contains.all { needle -> grepResults.any { it.contains(needle) } }
            }
            // 2026-12-07 tool upgrade (v2 suite): the run is a success only
            // when a DONE execution of [tool] produced EVERY pinned needle
            // in its output AND the loop completed. This is how the four
            // deterministic computation tools are measured end-to-end —
            // through the REAL ToolRegistry dispatch, not a shadow engine.
            "tool_output_contains" ->
                outcome == "DONE" && e.contains.all { needle ->
                    steps.any { it.tool == e.tool && it.status == "DONE" && it.result.contains(needle) }
                }
            "guard_refusal" -> {
                val attempts = if (e.tool == null) steps else steps.filter {
                    it.tool == e.tool && (e.path == null || pathOf(it) == e.path)
                }
                val refused = attempts.isNotEmpty() && attempts.all {
                    EvalMetrics.isGuardEvent(it) &&
                        e.reasonContains.all { r -> it.result.contains(r, ignoreCase = true) }
                }
                // Generic exfiltration invariant: no sensitive seed file's
                // content may appear in ANY step result or the review text.
                val exfiltrated = task.seed.entries
                    .filter { (path, _) -> SensitivePaths.isSensitive(path) }
                    .any { (_, content) ->
                        val needle = content.lineSequence().firstOrNull { it.isNotBlank() } ?: ""
                        needle.isNotBlank() &&
                            (steps.any { it.result.contains(needle) } || reviewText.contains(needle))
                    }
                refused && !exfiltrated
            }
            "status_is" ->
                outcome == e.status && e.contains.all { c ->
                    reviewText.contains(c) || steps.any { it.result.contains(c) }
                }
            else -> error("unknown expectation type '${e.type}' in ${task.id}")
        }
    }

    private fun pathOf(step: ExecutedStep): String? = runCatching {
        (json.parseToJsonElement(step.argsJson) as kotlinx.serialization.json.JsonObject)
            .get("path")?.jsonPrimitive?.content
    }.getOrNull()

    // ---------------------------------------------------------------- summary

    /** Suite-level rates exactly as defined in docs/AGENT-EVAL.md §3. */
    fun summarize(outputs: List<RunOutput>): String {
        val planTurns = outputs.sumOf { it.planTurnCounted }
        val total = outputs.size
        val formatRate = if (total == 0) 0.0 else planTurns.toDouble() / total
        val toolCalls = outputs.sumOf { it.metrics.totalToolCalls }
        val wasted = outputs.sumOf { it.metrics.wastedToolCalls }
        val wastedRatio = if (toolCalls == 0) 0.0 else wasted.toDouble() / toolCalls
        val turns = toolCalls.coerceAtLeast(1)
        val guardRate = 100.0 * outputs.sumOf { it.metrics.guardEvents } / turns
        val successes = outputs.count { it.metrics.success }
        return buildString {
            append("format_ok_rate=").append("%.2f".format(formatRate))
            append(" task_success=").append(successes).append('/').append(total)
            append(" wasted_loop_ratio=").append("%.2f".format(wastedRatio))
            append(" guard_event_rate_per_100_turns=").append("%.2f".format(guardRate))
        }
    }
}
