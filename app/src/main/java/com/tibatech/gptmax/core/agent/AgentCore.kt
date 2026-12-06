package com.tibatech.gptmax.core.agent

import com.tibatech.gptmax.core.context.ContextBudget
import com.tibatech.gptmax.core.context.ContextBuilder
import com.tibatech.gptmax.core.guardrails.ApprovalGate
import com.tibatech.gptmax.core.guardrails.InferenceSafety
import com.tibatech.gptmax.core.memory.ProjectMemory
import com.tibatech.gptmax.core.prompts.PromptTemplates
import com.tibatech.gptmax.core.router.InferenceRouter
import com.tibatech.gptmax.core.router.LlmRequest
import com.tibatech.gptmax.core.router.TaskKind
import com.tibatech.gptmax.core.science.ScienceOrchestrator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The GpTMax agent loop:
 *
 *   PLANNING -> GATHERING -> ACTING -> VALIDATING -> (approval gate) -> DONE
 *
 * Planning and validation prefer the cloud (when cloud-first is on and a key
 * is set) because they benefit from long context; execution steps run on the
 * local GGUF engine whenever it is loaded.
 *
 * Review #3: [running] is exposed so the Models screen can refuse to delete
 * or unload the engine while the agent holds it.
 * Review #5: [cancel] gives per-request cancellation; every loop boundary
 * (before each step, after the approval gate, before validation) aborts, and
 * step observations are trimmed to a hard budget before they are fed back to
 * the validator, so stale results cannot crowd the context window.
 * Review #6: phases and tool calls are timed and emitted as Metrics events,
 * the plan is bounded to [MAX_STEPS] to cap agent autonomy, and run_command
 * previews show the sandboxed command before the user approves it.
 *
 * Phase 2 (external review, inference safety): planning and validation now
 * go through [InferenceRouter.completeWithFallback] — a typed client failure
 * ("cloud error", "engine not loaded") is retried once on the other source
 * instead of being parsed as a model answer, and review text is sanitized
 * before it reaches the log/UI.
 *
 * Phase 3 (external review, resumability): when a [RunResumeStore] is wired,
 * the plan and every step status are persisted at each loop boundary. A
 * process death, a crash or a user stop leaves a resumable snapshot on disk;
 * [run] accepts that snapshot via [resume], skips steps already DONE, and
 * re-asks the approval gate for every pending write. A COMPLETED run clears
 * the snapshot; a cancelled/failed one keeps it resumable.
 *
 * Phase 5 (external-review roadmap M5, adaptive loop + honest outcomes):
 * - `patch_file` joins the toolset; its approval preview is the actual
 *   unified diff the model wants to apply.
 * - The reviewer now sees REAL evidence: the unified diff of every applied
 *   change (via [ToolResult.diff]) plus every failed/rejected step — the
 *   old input was file names and trimmed observations only.
 * - DONE is EARNED, not assumed: a rejected write ends BLOCKED, failed or
 *   truncated or unfinished plans end PARTIAL, a reviewer demanding changes
 *   ends VERIFY_FAILED, an inconclusive review stays unverified (PARTIAL).
 *   Only a clean run with an explicit approval verdict reports DONE.
 * - Resumability follows honesty: only DONE clears the snapshot —
 *   PARTIAL/BLOCKED/VERIFY_FAILED runs stay resumable, completed steps are
 *   never re-run, failed ones retry from the exact boundary.
 */
class AgentCore(
    private val router: InferenceRouter,
    private val tools: ToolRegistry,
    private val context: ContextBuilder,
    private val approval: ApprovalGate,
    private val resumeStore: RunResumeStore? = null,
    /**
     * Phase 8 (2026-12-05, developer memory): when wired, the agent recalls
     * durable per-workspace facts BEFORE planning and records what each run
     * learned after it — the plan then starts from evidence instead of
     * guesses, which is the cheapest way to lift a small local model.
     */
    private val memory: ProjectMemory? = null,
    private val maxSteps: Int = MAX_STEPS,
) {

    private val _events = MutableSharedFlow<AgentEvent>(
        replay = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<AgentEvent> = _events

    /** True while a run is in flight; the Models screen must not delete/unload when set. */
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    @Volatile
    private var cancelled = false

    /**
     * 2026-12-06 review: the old check-then-set on _running was not atomic —
     * two rapid run() calls could both pass the guard. tryLock() is the
     * atomic gate; _running stays as the UI-facing state.
     */
    private val runMutex = Mutex()

    /** Per-request cancellation: takes effect at the next loop boundary. */
    fun cancel() {
        cancelled = true
        // 2026-12-06 review: cancel() also releases an agent suspended at
        // the approval gate — without this the run stayed parked there.
        approval.cancelPending()
    }

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun run(task: AgentTask, resume: ResumableRun? = null) {
        if (!runMutex.tryLock()) {
            emit(AgentEvent.Failed("another run is already active"))
            return
        }
        cancelled = false
        _running.value = true
        val runStart = now()
        try {
            val bounded: List<AgentStep>
            var planTruncated = false
            if (resume != null) {
                // ---- RESUMED run: no re-planning, restore persisted steps ----
                val done = resume.steps.count { it.status == AgentStep.Status.DONE.name }
                emit(AgentEvent.Resumed(done, resume.steps.size))
                emit(
                    AgentEvent.Log(
                        "استئناف التشغيل ${resume.taskId.take(8)} — " +
                            "أُنجز $done/${resume.steps.size} خطوة مسبقًا",
                    ),
                )
                bounded = resume.toAgentSteps().take(maxSteps)
                // 2026-12-06 review: the truncation flag must survive resume —
                // a resumed TRUNCATED plan whose finish step survived inside
                // maxSteps could otherwise be reported DONE despite the cut.
                // 2026-12-07 fix: the persisted snapshot stores at most
                // maxSteps steps, so size can never EXCEED it — the old `>=`
                // flagged every exactly-full (uncut) plan as truncated and
                // made DONE unreachable on resume. Match the fresh path (`>`).
                planTruncated = resume.steps.size > maxSteps
                // Phase 6 (external review, data durability): verify the
                // CURRENT on-disk state of every pending write against the
                // DURABLE journal before anything re-runs. A process death
                // between executing a write and logging its DONE must not
                // duplicate the write on resume; an externally-changed file
                // must be surfaced, not silently overwritten.
                verifyResumedWrites(bounded)
                emit(AgentEvent.PhaseChanged(AgentPhase.GATHERING))
                val touched = bounded.mapNotNull { pathArg(it) }.distinct()
                context.digest(touched)
            } else {
                emit(AgentEvent.PhaseChanged(AgentPhase.PLANNING))
                // 2026-12-07 review (cross-run scoping): a FRESH run must not
                // inherit the previous run's journal entries — entries are
                // keyed by (path, stepIndex) only, so a stale entry from run A
                // could convince resume verification that run B's write
                // "already landed" and silently skip it. Clearing here keeps
                // the journal scoped to the CURRENT run; the resume path above
                // never clears (it needs the entries it verifies against).
                tools.journal.clear()
                val planStart = now()
                val plan = plan(task)
                emit(AgentEvent.Metrics("planning", elapsed(planStart)))
                if (plan.isEmpty()) {
                    resumeStore?.clear()
                    emit(AgentEvent.Failed("planning produced no usable steps"))
                    emit(AgentEvent.PhaseChanged(AgentPhase.FAILED))
                    return
                }
                // Bound agent autonomy: never execute more than maxSteps actions.
                // Phase 5: a TRUNCATED plan is never a silent success — the
                // finish step or later steps may have been cut off.
                planTruncated = plan.size > maxSteps
                if (planTruncated) {
                    emit(
                        AgentEvent.Log(
                            "قُصّت الخطة إلى $maxSteps من ${plan.size} خطوة — " +
                                "لا يمكن اعتبار التشغيل ناجحًا بالكامل",
                        ),
                    )
                }
                bounded = plan.take(maxSteps)

                // ---- GATHERING: preload files the plan will read ----------------
                emit(AgentEvent.PhaseChanged(AgentPhase.GATHERING))
                val gatherStart = now()
                val touched = bounded.mapNotNull { pathArg(it) }.distinct()
                context.digest(touched)
                emit(AgentEvent.Metrics("gathering", elapsed(gatherStart)))
            }
            persistSnapshot(bounded, task, "ACTING", runStart)

            // ---- ACTING ------------------------------------------------------
            emit(AgentEvent.PhaseChanged(AgentPhase.ACTING))
            val executed = mutableListOf<AgentStep>()
            val observations = mutableListOf<String>()
            // Phase 5: per-step unified diffs (M5 review evidence) + outcome
            // counters for the honest completion status.
            val stepDiffs = mutableMapOf<Int, String>()
            var rejectedCount = 0
            var failedCount = 0
            var reachedFinish = false
            var summary = ""
            var stopped = false
            for (step in bounded) {
                // Phase 3: work already completed before the interruption is
                // NEVER re-executed — its persisted result feeds validation.
                if (resume != null && step.status == AgentStep.Status.DONE) {
                    emit(
                        AgentEvent.Log(
                            "استئناف: الخطوة ${step.index} (${step.tool}) أُنجزت سابقًا — تجاوزها",
                        ),
                    )
                    executed += step
                    observations += "${step.tool} ${argValue(step, "path")} -> " +
                        "done: ${step.result.take(OBSERVATION_CHARS)}"
                    continue
                }
                if (cancelled) {
                    stopped = true
                    break
                }
                if (step.tool == "finish") {
                    summary = argValue(step, "summary").ifBlank { "done" }
                    reachedFinish = true
                    break
                }
                emit(AgentEvent.StepStarted(step))
                step.status = AgentStep.Status.RUNNING

                if (step.isWrite) {
                    val diff = previewWrite(step)
                    emit(AgentEvent.ApprovalRequired(step, diff))
                    val approved = approval.request(step, diff)
                    if (cancelled) {
                        stopped = true
                        break
                    }
                    if (!approved) {
                        step.status = AgentStep.Status.REJECTED
                        step.result = "rejected by user"
                        rejectedCount++
                        // Phase 9: a rejection is a PREFERENCE fact — the next
                        // plan must not silently re-propose the same write.
                        runCatching {
                            memory?.remember(
                                task.workspaceUri,
                                ProjectMemory.KIND_PREFERENCE,
                                "user rejected ${step.tool} to ${argValue(step, "path")} — " +
                                    "re-propose only with an explicit justification",
                            )
                        }
                        emit(AgentEvent.StepFinished(step))
                        persistSnapshot(bounded, task, "ACTING", runStart)
                        continue
                    }
                }

                val stepStart = now()
                val result = tools.execute(step)
                emit(AgentEvent.Metrics("tool:${step.tool}", elapsed(stepStart)))
                result.diff?.let { stepDiffs[step.index] = it }
                step.result = InferenceSafety.sanitize(result.output, 500)
                step.status = if (result.ok) AgentStep.Status.DONE else AgentStep.Status.FAILED
                if (!result.ok) {
                    failedCount++
                    // Phase 9: a failure is an ERROR fact (highest eviction
                    // resistance) — the next plan sees WHY this path/tool
                    // failed and avoids walking into the same dead end.
                    runCatching {
                        memory?.remember(
                            task.workspaceUri,
                            ProjectMemory.KIND_ERROR,
                            "${step.tool} ${argValue(step, "path")} failed: ${result.output.take(180)}",
                        )
                    }
                    // 2026-12-07 methodology upgrade (scientific method, step 7):
                    // a LESSON is the actionable post-mortem — what failed, the
                    // reason, and the NEXT ACTION — recalled before similar tasks.
                    runCatching {
                        memory?.remember(
                            task.workspaceUri,
                            ProjectMemory.KIND_LESSON,
                            "lesson: ${step.tool} failed — reason: ${result.output.take(140)} — " +
                                "next: change ONE variable (smaller step, different tool, " +
                                "or verify the current state first)",
                        )
                    }
                }
                executed += step
                emit(AgentEvent.StepFinished(step))
                persistSnapshot(bounded, task, "ACTING", runStart)
                // Review #5: one bounded observation per executed step;
                // ContextBudget trims the OLDEST ones before validation.
                observations += "${step.tool} ${argValue(step, "path")} -> " +
                    "${step.status.name.lowercase()}: ${result.output.take(OBSERVATION_CHARS)}"
            }
            if (stopped) {
                // Cancelled: the snapshot stays on disk — this run remains
                // resumable from the exact boundary the user stopped at.
                persistSnapshot(bounded, task, "ACTING", runStart)
                emit(AgentEvent.Failed("cancelled by user"))
                emit(AgentEvent.PhaseChanged(AgentPhase.FAILED))
                return
            }

            // ---- VALIDATING ---------------------------------------------------
            emit(AgentEvent.PhaseChanged(AgentPhase.VALIDATING))
            if (cancelled) {
                persistSnapshot(bounded, task, "ACTING", runStart)
                emit(AgentEvent.Failed("cancelled by user"))
                emit(AgentEvent.PhaseChanged(AgentPhase.FAILED))
                return
            }
            val validateStart = now()
            // Phase 5 (M5 review evidence): the reviewer sees the REAL
            // unified diff of every applied change plus every failed/rejected
            // step with its result — the old input was file names and
            // trimmed observations, never enough to judge correctness.
            val diffEvidence = executed.mapNotNull { stepDiffs[it.index] }
            val boundedDiffs = ContextBudget
                .trimNewestFirst(diffEvidence, DIFF_EVIDENCE_CHARS) { it.length }
                .joinToString("\n\n")
            val problemList = executed
                .filter {
                    it.status == AgentStep.Status.FAILED || it.status == AgentStep.Status.REJECTED
                }
                .joinToString("\n") {
                    "step ${it.index} ${it.tool} ${argValue(it, "path")}: " +
                        "${it.status.name.lowercase()} — ${it.result.take(200)}"
                }
            // Review #5: old observations must not crowd the context budget —
            // keep the newest ones that fit, newest-first, and feed only those
            // to the validator alongside the change evidence.
            val boundedObservations = ContextBudget
                .trimNewestFirst(observations, OBSERVATION_BUDGET_CHARS) { it.length }
                .joinToString("\n")
            val reviewInput = buildString {
                if (boundedDiffs.isNotBlank()) {
                    append("Applied changes (unified diff):\n")
                    append(boundedDiffs)
                }
                if (problemList.isNotBlank()) {
                    append("\n\nProblems during execution:\n")
                    append(problemList)
                }
                if (boundedObservations.isNotBlank()) {
                    append("\n\nRecent observations:\n")
                    append(boundedObservations)
                }
                if (isEmpty()) append("(no writes were applied — read-only run)")
            }
            val validation = router.completeWithFallback(
                LlmRequest(messages = listOf(PromptTemplates.validateSystem(reviewInput))),
                TaskKind.VALIDATE,
            )
            emit(AgentEvent.Metrics("validating", elapsed(validateStart)))
            emit(AgentEvent.Log("التحقق عبر ${validation.source.name.lowercase()}: " +
                InferenceSafety.sanitize(validation.text, 300)))

            // Review #6: surface the p95 snapshot of the slowest tools.
            val stats = tools.snapshot().take(3)
            if (stats.isNotEmpty()) {
                emit(
                    AgentEvent.Log(
                        "perf p95 — " + stats.joinToString(", ") { "${it.tool} p95=${it.p95Ms}ms" },
                    ),
                )
            }

            emit(AgentEvent.Metrics("total", elapsed(runStart)))

            // Phase 5 (M5 honest outcomes): DONE is EARNED, not assumed.
            val finishIdx = bounded.indexOfFirst { it.tool == "finish" }
            val pendingBeforeFinish = if (finishIdx >= 0) {
                bounded.subList(0, finishIdx).count { it.status == AgentStep.Status.PENDING }
            } else {
                bounded.count { it.status == AgentStep.Status.PENDING }
            }
            val outcome = when {
                rejectedCount > 0 -> CompletionStatus.BLOCKED to
                    "رفض المستخدم $rejectedCount من الخطوات"
                failedCount > 0 -> CompletionStatus.PARTIAL to
                    "فشل $failedCount من الخطوات"
                planTruncated -> CompletionStatus.PARTIAL to
                    "قُصّت الخطة إلى $maxSteps خطوة"
                !reachedFinish || pendingBeforeFinish > 0 -> CompletionStatus.PARTIAL to
                    if (!reachedFinish) "توقفت الخطة قبل خطوة الإنهاء"
                    else "لم تُنفَّذ $pendingBeforeFinish من الخطوات المخططة"
                else -> when (ReviewClassifier.classify(validation.text)) {
                    ReviewClassifier.Verdict.APPROVED -> CompletionStatus.DONE to ""
                    ReviewClassifier.Verdict.CHANGES_NEEDED -> CompletionStatus.VERIFY_FAILED to
                        "المراجع طلب تعديلات"
                    ReviewClassifier.Verdict.INCONCLUSIVE -> CompletionStatus.PARTIAL to
                        "المراجع لم يعطِ حكمًا — النتائج غير موثقة"
                }
            }
            val (status, reason) = outcome
            val finalSummary = buildString {
                append(summary.ifBlank { "task finished" })
                if (reason.isNotBlank()) append(" — ").append(reason)
            }
            emit(AgentEvent.Completed(finalSummary, validation.source.name, status))
            emit(AgentEvent.PhaseChanged(status.toPhase()))
            // Phase 8 (developer memory): the next run plans from what THIS
            // run learned — outcome, touched files, why it stopped.
            recordMemory(task, status, finalSummary, executed)
            // Phase 5 resumability policy: only a fully DONE run clears the
            // snapshot — a partial/blocked/unverified run stays resumable so
            // the user can fix the blocker and retry exactly the steps that
            // did not succeed.
            if (status == CompletionStatus.DONE) {
                resumeStore?.clear()
            } else {
                persistSnapshot(bounded, task, "ACTING", runStart)
                emit(AgentEvent.Log("التشغيل قابل للاستئناف (الحالة: ${status.name.lowercase()})"))
            }
        } catch (t: Throwable) {
            // 2026-12-06 review: cancellation is control flow — swallowing it
            // converted a cancelled scope into FAILED and kept the loop alive.
            if (t is CancellationException) throw t
            // Phase 8: a crash is also a fact — the next run should not walk
            // into the same dead end blind.
            runCatching {
                memory?.remember(
                    task.workspaceUri,
                    ProjectMemory.KIND_RUN,
                    "failed: ${(t.message ?: t.javaClass.simpleName).take(200)}",
                )
            }
            // 2026-12-07 methodology upgrade: a crash also leaves a LESSON
            // (the run-level post-mortem), not just the raw error fact.
            runCatching {
                memory?.remember(
                    task.workspaceUri,
                    ProjectMemory.KIND_LESSON,
                    "lesson: run crashed with ${(t.javaClass.simpleName)} — reason: " +
                        "${(t.message ?: "no message").take(140)} — next: after 3 identical " +
                        "failures CHANGE strategy (different tool, smaller step)",
                )
            }
            emit(AgentEvent.Failed(t.message ?: t.javaClass.simpleName))
            emit(AgentEvent.PhaseChanged(AgentPhase.FAILED))
        } finally {
            _running.value = false
            runMutex.unlock()
        }
    }

    // ------------------------------------------------------------------ plan
    private suspend fun plan(task: AgentTask): List<AgentStep> {
        val repoMap = context.repoMap()
        // Phase 8 (developer memory): durable facts from previous runs are
        // injected into BOTH prompt halves so a weak model plans from
        // evidence instead of guessing the project layout again.
        // Phase 9: recall is GOAL-AWARE — facts whose tokens overlap the
        // user's goal (e.g. an error mentioning the file being asked about)
        // outrank generic recent notes.
        val memoryLines = memory?.recall(task.workspaceUri, goal = task.goal).orEmpty()
        if (memoryLines.isNotEmpty()) {
            emit(
                AgentEvent.Log(
                    "الذاكرة: استُرجعت ${memoryLines.size} معلومة من تشغيلات سابقة",
                ),
            )
        }
        // Scientific reference (2026-12-06): a science-flavored goal hands
        // the RELEVANT LAWS to the planner — rules-first, examples-last,
        // the cheapest way to keep a small model from mis-remembering a
        // formula mid-plan. Non-science goals get nothing here.
        val scienceLines = runCatching { ScienceOrchestrator.augment(task.goal) }.getOrNull().orEmpty()
        if (scienceLines.isNotEmpty()) {
            emit(AgentEvent.Log("المرجع العلمي: أُدرج ${scienceLines.size} قانونًا في التخطيط"))
        }
        val joined = (memoryLines + scienceLines).joinToString("\n")
        val raw = router.completeWithFallback(
            LlmRequest(
                messages = listOf(
                    PromptTemplates.planSystem(repoMap, joined),
                    PromptTemplates.planUser(task.goal, repoMap, joined),
                ),
                maxTokens = 1024,
                temperature = 0.1f,
                // 2026-12-07 research integration: grammar-constrained plan
                // JSON — the local sampler can only emit valid steps (the
                // cloud bridge ignores the grammar and keeps plan-repair).
                grammar = PromptTemplates.PLAN_GRAMMAR,
            ),
            TaskKind.PLAN,
        )
        emit(AgentEvent.Log("الخطة عبر ${raw.source.name.lowercase()}: " +
            InferenceSafety.sanitize(raw.text, 200)))
        // A typed failure must never reach PlanParser as if it were a plan.
        if (InferenceSafety.isFailureText(raw.text)) return emptyList()
        var steps = PlanParser.parse(InferenceSafety.sanitize(raw.text))
        // Phase 8 (weak-model scaffold): a near-miss plan gets exactly ONE
        // corrective re-ask quoting the bad output with the exact schema —
        // most small-model formatting failures convert to a valid plan
        // instead of failing the whole run.
        if (steps.isEmpty()) {
            emit(AgentEvent.Log("الخطة غير قابلة للتحليل — محاولة إصلاح واحدة"))
            val repair = router.completeWithFallback(
                LlmRequest(
                    messages = listOf(PromptTemplates.planRepairSystem(raw.text)),
                    maxTokens = 1024,
                    temperature = 0.1f,
                    grammar = PromptTemplates.PLAN_GRAMMAR,
                ),
                TaskKind.PLAN,
            )
            if (!InferenceSafety.isFailureText(repair.text)) {
                steps = PlanParser.parse(InferenceSafety.sanitize(repair.text))
            }
            if (steps.isNotEmpty()) {
                emit(AgentEvent.Log("أُصلحت الخطة — حُلّت ${steps.size} خطوة"))
            }
        }
        return steps
    }

    /**
     * Phase 8 (developer memory): persist what this run LEARNED so the next
     * plan starts from facts instead of guesses — the honest outcome plus
     * the files it actually touched. Run by run this is what turns the small
     * local model into a developer that knows the project.
     */
    private fun recordMemory(
        task: AgentTask,
        status: CompletionStatus,
        summary: String,
        executed: List<AgentStep>,
    ) {
        val mem = memory ?: return
        val key = task.workspaceUri
        runCatching {
            mem.remember(key, ProjectMemory.KIND_RUN, "${status.name.lowercase()}: ${summary.take(200)}")
            // Phase 9: a DONE summary is a DECISION — the approach that
            // actually worked, worth more than its raw run note.
            if (status == CompletionStatus.DONE && summary.isNotBlank()) {
                mem.remember(key, ProjectMemory.KIND_DECISION, "approach that worked: ${summary.take(220)}")
            }
            executed
                .filter { it.status == AgentStep.Status.DONE }
                .mapNotNull { pathArg(it) }
                .distinct()
                .take(MEMORY_FILES_PER_RUN)
                .forEach { mem.remember(key, ProjectMemory.KIND_FILE, "previous run edited/read: $it") }
        }
    }

    // ------------------------------------------------------------------ resume
    private fun persistSnapshot(steps: List<AgentStep>, task: AgentTask, phase: String, startedAt: Long) {
        resumeStore?.save(
            RunResumeStore.from(
                steps = steps,
                taskId = task.id,
                goal = task.goal,
                workspaceUri = task.workspaceUri,
                phase = phase,
                startedAt = startedAt,
            ),
        )
    }

    // ------------------------------------------------------------------ utils
    private fun now() = System.currentTimeMillis()

    private fun elapsed(since: Long) = now() - since

    private fun pathArg(step: AgentStep): String? = runCatching {
        val obj = json.parseToJsonElement(step.argsJson) as JsonObject
        obj["path"]?.jsonPrimitive?.content
    }.getOrNull()

    private fun argValue(step: AgentStep, key: String): String = runCatching {
        val obj = json.parseToJsonElement(step.argsJson) as JsonObject
        obj[key]?.jsonPrimitive?.content ?: ""
    }.getOrDefault("")

    /** Shows what a write step will do before asking the user. */
    private fun previewWrite(step: AgentStep): String = when (step.tool) {
        "delete_file" -> "DELETE ${argValue(step, "path")}"
        "run_command" -> "RUN (sandboxed, read-only)\n" + argValue(step, "command").take(600)
        // Phase 5: the patch IS the preview — the user approves exact hunks,
        // not a vague description of an edit.
        "patch_file" -> "PATCH ${argValue(step, "path")}\n" + argValue(step, "diff").take(1200)
        "write_file" -> "WRITE ${argValue(step, "path")}\n" + argValue(step, "content").take(600)
        // Phase 7: capability-gated future tools (network/publish/credential/
        // merge) and any unknown tool — the preview shows the raw plan args
        // instead of a misleading WRITE label.
        else -> "${step.tool.uppercase()} " + step.argsJson.take(600)
    }

    /**
     * Phase 6 (data durability, resume verification): compare every pending
     * write step against the DURABLE journal — full fingerprints, not names.
     *
     * - current == journal fingerprintAfter  -> the write/deletion ALREADY
     *   landed before the interruption: mark the step DONE so the loop
     *   skips it (no duplicate execution).
     * - current == journal fingerprintBefore -> the write never ran: leave
     *   PENDING; the approval gate re-asks and the step re-executes safely.
     * - neither matches -> the file drifted since the interruption: leave
     *   PENDING with an explicit warning; the TOCTOU recheck and the patch
     *   context check will catch any stale mutation attempt.
     */
    private suspend fun verifyResumedWrites(steps: List<AgentStep>) {
        val journal = tools.journal
        for (step in steps) {
            if (!step.isWrite || step.status != AgentStep.Status.PENDING) continue
            val path = pathArg(step) ?: continue
            val entry = journal.lastForStep(path, step.index) ?: continue
            val currentFp = journal.fingerprintOf(tools.peek(path))
            when (currentFp) {
                entry.fingerprintAfter -> {
                    step.status = AgentStep.Status.DONE
                    step.result = "طُبّقت مسبقًا قبل الانقطاع (موثّق من سجل الاسترجاع) — لن تُنفَّذ مرة أخرى"
                    emit(
                        AgentEvent.Log(
                            "فحص الاستئناف: الخطوة ${step.index} (${step.tool} $path) " +
                                "طُبّقت مسبقًا — تجاوزها",
                        ),
                    )
                }
                entry.fingerprintBefore -> Unit // never executed — safe to re-run
                else -> emit(
                    AgentEvent.Log(
                        "فحص الاستئناف: الخطوة ${step.index} ($path) تغيّرت منذ الانقطاع — " +
                            "سيعاد التقييم ضد المحتوى الحالي عند الموافقة",
                    ),
                )
            }
        }
    }

    private suspend fun emit(e: AgentEvent) = _events.emit(e)

    private companion object {
        const val MAX_STEPS = 24

        /** Per-observation cap before budgeting (review #5). */
        const val OBSERVATION_CHARS = 200

        /** Hard budget for fed-back observations, newest first (review #5). */
        const val OBSERVATION_BUDGET_CHARS = 6_000

        /** Phase 5: hard budget for the unified-diff evidence fed to the reviewer. */
        const val DIFF_EVIDENCE_CHARS = 4_000

        /** Phase 8/9: memory kinds used by the run loop and [recordMemory]. */
        const val MEMORY_FILES_PER_RUN = 6
    }
}
