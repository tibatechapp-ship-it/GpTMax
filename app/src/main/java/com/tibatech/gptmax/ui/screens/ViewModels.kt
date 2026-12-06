package com.tibatech.gptmax.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tibatech.gptmax.core.agent.AgentEvent
import com.tibatech.gptmax.core.agent.AgentPhase
import com.tibatech.gptmax.core.agent.AgentStep
import com.tibatech.gptmax.core.agent.AgentTask
import com.tibatech.gptmax.core.agent.CompletionStatus
import com.tibatech.gptmax.core.agent.ResumableRun
import com.tibatech.gptmax.core.agent.SaveTransaction
import com.tibatech.gptmax.core.agent.SessionPinner
import com.tibatech.gptmax.core.agent.toAgentSteps
import com.tibatech.gptmax.core.agent.toPhase
import com.tibatech.gptmax.core.benchmark.LocalModelBenchmark
import com.tibatech.gptmax.core.benchmark.LocalBenchmarkReport
import com.tibatech.gptmax.core.guardrails.InferenceSafety
import com.tibatech.gptmax.core.prompts.IdentityCard
import com.tibatech.gptmax.core.prompts.PromptTemplates
import com.tibatech.gptmax.core.science.ScienceOrchestrator
import com.tibatech.gptmax.core.router.ChatMessage
import com.tibatech.gptmax.core.router.LlmRequest
import com.tibatech.gptmax.core.router.Source
import com.tibatech.gptmax.data.ServiceLocator
import com.tibatech.gptmax.data.db.MessageEntity
import com.tibatech.gptmax.data.repo.DownloadState
import com.tibatech.gptmax.data.repo.ModelCatalogEntry
import com.tibatech.gptmax.data.repo.WorkspaceRepository
import com.tibatech.gptmax.data.settings.GpTMaxSettings
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------
// Chat — local-first answers with a cloud fallback badge.
// ---------------------------------------------------------------------------

class ChatViewModel : ViewModel() {

    // 2026-12-06 pre-delivery review: chat transcripts are SEALED with the
    // Keystore-backed SecretVault at this repository boundary — the old direct
    // MessageDao writes stored every bubble as PLAINTEXT in Room.
    private val transcripts = ServiceLocator.transcripts
    private val router = ServiceLocator.router

    // Phase 1 (external review): the chat session is pinned to the granted
    // workspace — switching projects mints a fresh session instead of
    // appending new-project messages to the old project's thread.
    private val workspace = ServiceLocator.workspace
    private val pinner = SessionPinner()
    private val _sessionId = MutableStateFlow(
        pinner.bind(workspace.root.value?.uri?.toString()),
    )

    private val _streamText = MutableStateFlow("")
    val streamText: StateFlow<String> = _streamText.asStateFlow()

    private val _streaming = MutableStateFlow(false)
    val streaming: StateFlow<Boolean> = _streaming.asStateFlow()

    private val _badge = MutableStateFlow<Source?>(null)
    val badge: StateFlow<Source?> = _badge.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val messages: StateFlow<List<MessageEntity>> =
        _sessionId.flatMapLatest { sid -> transcripts.observe(sid) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Per-request cancellation (review #5): the job is cancelled, not just the engine. */
    private var streamJob: Job? = null

    init {
        // One-time in-place migration: legacy plaintext transcript rows are
        // sealed with SecretVault on first launch after the upgrade.
        viewModelScope.launch { runCatching { transcripts.warmUp() } }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _streaming.value) return
        // Re-bind BEFORE writing: a workspace switch isolates this message
        // in a brand-new session (phase 1 session pinning).
        val sid = pinner.bind(workspace.root.value?.uri?.toString())
        if (sid != _sessionId.value) _sessionId.value = sid
        streamJob = viewModelScope.launch {
            // Device report 2026-12-04: identity questions ("من انت") used to
            // reach the model pipeline — the tiny coder engine answered EMPTY
            // and the empty bubble was persisted. The LOCAL identity card
            // answers first: no engine call, no cloud fallback, no bubble
            // that is ever blank.
            val identity = IdentityCard.answer(trimmed)
            if (identity != null) {
                transcripts.insert(MessageEntity(sessionId = sid, role = "user", content = trimmed))
                transcripts.insert(
                    MessageEntity(sessionId = sid, role = "assistant", content = identity, source = "identity"),
                )
                return@launch
            }
            // Scientific reference (2026-12-06): math/physics/chemistry
            // queries get the DETERMINISTIC layer — solvers compute exact
            // numbers, the rule catalog hands the right law. A 2B local
            // model cannot guarantee arithmetic; this layer can. Nothing
            // leaves the device, and a non-science query falls through
            // to the normal model pipeline untouched.
            val science = ScienceOrchestrator.answer(trimmed)
            if (science != null) {
                transcripts.insert(MessageEntity(sessionId = sid, role = "user", content = trimmed))
                transcripts.insert(
                    MessageEntity(sessionId = sid, role = "assistant", content = science.text, source = "science"),
                )
                return@launch
            }
            _streaming.value = true
            _streamText.value = ""
            // Phase 6 (external review): the history is read from the DB for
            // the CURRENT session BEFORE the new user message is inserted —
            // the UI flow may still hold the previous project's messages
            // right after a switch, and a stale flow value could leak that
            // thread into the new project's request.
            val history = transcripts.history(sid, 20)
                .reversed()
                .map { ChatMessage(role = it.role, content = it.content) }
            transcripts.insert(MessageEntity(sessionId = sid, role = "user", content = trimmed))
            val client = router.forTask(com.tibatech.gptmax.core.router.TaskKind.CHAT)
            _badge.value = client.source

            runCatching {
                client.stream(
                    LlmRequest(
                        messages = listOf(ChatMessage("system", PromptTemplates.chatSystem())) +
                            history +
                            ChatMessage("user", trimmed),
                        maxTokens = 1200,
                    ),
                ) { delta ->
                    // Phase 2: the accumulated chat text is hard-capped so a
                    // runaway provider cannot grow the buffer without bound.
                    if (_streamText.value.length < STREAM_CAP_CHARS) {
                        _streamText.value += delta
                    }
                }
            }.onSuccess { result ->
                // 2026-12-07 review: a TYPED failure arrives as a RESULT (not
                // an exception) with zero deltas — the user then saw the
                // generic empty-engine fallback instead of the actionable
                // reason ("local engine not loaded — download a GGUF model").
                if (InferenceSafety.isFailureText(result.text) && _streamText.value.isBlank()) {
                    _streamText.value = result.text
                }
            }.onFailure { e ->
                // 2026-12-06 review: cancellation (Stop / screen close) is
                // control flow — swallowing it logged "stream error", left
                // stale text in _streamText and masked the cancellation.
                if (e is CancellationException) throw e
                _streamText.value += "\n${InferenceSafety.failure("تعذّر بث الإجابة: ${e.message}")}"
            }

            // Phase 2: control characters and overlong answers never enter
            // the persisted history. Device report 2026-12-04: an engine that
            // answers EMPTY must never persist an empty bubble — the
            // actionable fallback below is substituted instead.
            val answer = InferenceSafety.sanitize(_streamText.value)
                .ifBlank { IdentityCard.emptyEngineFallback(trimmed) }
            transcripts.insert(
                MessageEntity(
                    sessionId = sid,
                    role = "assistant",
                    content = answer,
                    source = _badge.value?.name ?: "",
                ),
            )
            _streamText.value = ""
            _streaming.value = false
        }
    }

    fun cancel() {
        streamJob?.cancel()
        streamJob = null
        ServiceLocator.localEngine.cancel()
        _streaming.value = false
    }

    private companion object {
        /** Phase 2: hard cap on the accumulated streaming text (chars). */
        const val STREAM_CAP_CHARS = 64_000
    }
}

// ---------------------------------------------------------------------------
// Agent — Plan -> Gather -> Act -> Validate (+ approval gate).
// ---------------------------------------------------------------------------

class AgentViewModel : ViewModel() {

    private val core = ServiceLocator.agentCore
    private val approval = ServiceLocator.approvalGate
    // 2026-12-06 pre-delivery review: run goals/summaries are SEALED with the
    // Keystore-backed SecretVault at the repository boundary — no plaintext
    // goal text in Room anymore.
    private val transcripts = ServiceLocator.transcripts

    // Phase 1 (external review): runs are pinned to the workspace they
    // started on; a mid-run switch cancels the run (and any pending
    // approval) instead of letting tools operate on a different project.
    private val workspace = ServiceLocator.workspace
    private var pinnedWorkspaceUri: String? = null
    private var runRowId: Long = 0

    // Phase 3 (external review, resumability): an interrupted run leaves a
    // persisted snapshot; the screen offers Resume / Discard until cleared.
    private val resumeStore = ServiceLocator.resumeStore
    // 2026-12-06 review: the snapshot is read from DISK — the old property
    // initializer did that on the main thread. It loads asynchronously now.
    val resumable = MutableStateFlow<ResumableRun?>(null)

    val phase = MutableStateFlow<AgentPhase>(AgentPhase.IDLE)
    val steps = MutableStateFlow<List<AgentStep>>(emptyList())
    val logs = MutableStateFlow<List<String>>(emptyList())

    /** Live view of the agent's running flag — screens disable destructive actions when true. */
    val running: StateFlow<Boolean> = core.running

    /** Perf measurements (review #6): "label 123ms" lines, newest last. */
    val perf = MutableStateFlow<List<String>>(emptyList())

    val approvalRequest = approval.pending

    init {
        viewModelScope.launch {
            resumable.value = withContext(Dispatchers.IO) { resumeStore.load() }
        }
        viewModelScope.launch {
            core.events.collect { e ->
                when (e) {
                    is AgentEvent.PhaseChanged -> phase.value = e.phase
                    is AgentEvent.StepStarted -> upsert(e.step)
                    is AgentEvent.StepFinished -> upsert(e.step)
                    is AgentEvent.ApprovalRequired -> appendLog(
                        "مطلوب موافقتك: ${e.step.tool} — ${e.step.description}",
                    )
                    is AgentEvent.Log -> appendLog(e.message)
                    is AgentEvent.Metrics -> {
                        perf.value = (perf.value + "${e.label} ${e.millis}ms").takeLast(20)
                        appendLog("الأداء: ${e.label} ${e.millis}ms")
                    }
                    is AgentEvent.Resumed -> appendLog(
                        "استئناف: ${e.fromStep}/${e.totalSteps} خطوة أُنجزت مسبقًا",
                    )
                    is AgentEvent.Completed -> {
                        // Phase 5: the outcome is honest — log the status so
                        // "partial"/"blocked"/"unverified" never read as success.
                        appendLog(
                            "اكتمل (${e.status.name.lowercase().replace('_', ' ')}): ${e.summary}",
                        )
                        // Phase 5 resumability policy: only DONE drops the
                        // snapshot; PARTIAL/BLOCKED/VERIFY_FAILED runs stay
                        // resumable for an exact-boundary retry.
                        // 2026-12-07 review: load() reads up to 1M chars from
                        // disk — off the MAIN thread (matches the init path).
                        resumable.value = if (e.status == CompletionStatus.DONE) {
                            null
                        } else {
                            withContext(Dispatchers.IO) { resumeStore.load() }
                        }
                        if (runRowId != 0L) {
                            transcripts.finishRun(
                                runRowId, e.status.toPhase().name, e.summary,
                                System.currentTimeMillis(),
                            )
                        }
                    }
                    is AgentEvent.Failed -> {
                        appendLog("فشل: ${e.error}")
                        // Phase 3: a cancelled/failed run stays resumable.
                        // 2026-12-07 review: disk read off the MAIN thread.
                        resumable.value = withContext(Dispatchers.IO) { resumeStore.load() }
                        if (runRowId != 0L) {
                            transcripts.finishRun(
                                runRowId, AgentPhase.FAILED.name, e.error,
                                System.currentTimeMillis(),
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
        viewModelScope.launch {
            var seen: String? = workspace.root.value?.uri?.toString()
            workspace.root.collect { root ->
                val now = root?.uri?.toString()
                if (now != seen) {
                    seen = now
                    if (core.running.value) {
                        core.cancel()
                        approval.cancelPending()
                        appendLog("تغيّرت مساحة العمل أثناء التشغيل — أُوقِف الوكيل")
                    }
                }
            }
        }
    }

    fun start(goal: String) {
        val trimmed = goal.trim()
        if (trimmed.isEmpty() || core.running.value) return
        // Device report 2026-12-04: "من انت" typed into the agent screen went
        // into PLANNING, and because planning is cloud-first the question was
        // forwarded to the configured BYOK provider (GitHub Models →
        // openai/gpt-4o-mini) — the user saw it as "the message goes to ask
        // gpt". The LOCAL identity card intercepts identity/small-talk
        // utterances BEFORE AgentCore.run: no planning phase, therefore the
        // utterance can never reach a cloud brain, and the answer is shown in
        // the log immediately.
        val identity = IdentityCard.answer(trimmed)
        if (identity != null) {
            steps.value = emptyList()
            logs.value = emptyList()
            perf.value = emptyList()
            appendLog("[بطاقة هوية محلية — أُجيب دون اتصال، بلا استدعاء للنموذج]")
            appendLog(identity)
            phase.value = AgentPhase.IDLE
            return
        }
        // Scientific reference: a math/physics/chemistry question typed into
        // the AGENT tab is a REFERENCE request, not a coding task — answer it
        // from the deterministic layer instead of starting a plan run.
        val science = ScienceOrchestrator.answer(trimmed)
        if (science != null) {
            steps.value = emptyList()
            perf.value = emptyList()
            logs.value = emptyList()
            appendLog("[مرجع علمي — أُجيب دون اتصال، بلا استدعاء للنموذج]")
            appendLog(science.text)
            phase.value = AgentPhase.IDLE
            return
        }
        pinnedWorkspaceUri = workspace.root.value?.uri?.toString()
        steps.value = emptyList()
        logs.value = emptyList()
        perf.value = emptyList()
        viewModelScope.launch {
            runRowId = transcripts.insertRun(trimmed, "PLANNING")
            core.run(
                AgentTask(
                    id = UUID.randomUUID().toString(),
                    goal = trimmed,
                    // Phase 3: the run is pinned to its workspace so a later
                    // resume refuses a different project.
                    workspaceUri = pinnedWorkspaceUri,
                ),
            )
        }
    }

    /**
     * Phase 3 (resumability): resumes the persisted interrupted run. The
     * workspace is checked FIRST — a snapshot from project A is never
     * replayed against project B. Completed steps are skipped by the core;
     * every pending write re-passes the approval gate.
     */
    fun resume() {
        val snapshot = resumable.value ?: return
        if (core.running.value) return
        val current = workspace.root.value?.uri?.toString()
        if (snapshot.workspaceUri != null && snapshot.workspaceUri != current) {
            appendLog("لا يمكن الاستئناف: التشغيل مرتبط بمساحة عمل مختلفة")
            return
        }
        steps.value = snapshot.toAgentSteps().sortedBy { it.index }
        logs.value = emptyList()
        perf.value = emptyList()
        pinnedWorkspaceUri = current
        viewModelScope.launch {
            runRowId = transcripts.insertRun(snapshot.goal, "ACTING")
            core.run(
                AgentTask(
                    id = snapshot.taskId,
                    goal = snapshot.goal,
                    workspaceUri = snapshot.workspaceUri,
                ),
                resume = snapshot,
            )
        }
    }

    /** Phase 3: the user declines to resume — the snapshot is discarded. */
    fun dismissResume() {
        resumeStore.clear()
        resumable.value = null
    }

    /**
     * Phase 1 (external review): cancel must also END an in-flight approval
     * wait — the run may be suspended inside the ApprovalGate, where the
     * cancelled flag alone would never take effect.
     *
     * Phase 2: the cancel also reaches the NATIVE engine — a plan/validate
     * generation stuck in a 10-minute local call stops instead of burning
     * CPU for minutes after the user pressed Stop.
     */
    fun stop() {
        core.cancel()
        approval.cancelPending()
        ServiceLocator.localEngine.cancel()
    }

    fun respond(approved: Boolean) = approval.respond(approved)

    private fun upsert(step: AgentStep) {
        val list = steps.value.toMutableList()
        val idx = list.indexOfFirst { it.index == step.index }
        if (idx >= 0) list[idx] = step else list += step
        steps.value = list.sortedBy { it.index }
    }

    private fun appendLog(message: String) {
        // Phase 8: the terminal console renders up to CONSOLE_LINES (40)
        // lines, and the identity card / plan text span several — keep a
        // deeper buffer than the old 30-line list.
        logs.value = (logs.value + message).takeLast(60)
    }
}

// ---------------------------------------------------------------------------
// Models — GGUF catalog, download progress, engine load.
// ---------------------------------------------------------------------------

class ModelsViewModel : ViewModel() {

    private val models = ServiceLocator.models
    private val local = ServiceLocator.localEngine
    private val settings = ServiceLocator.settings
    private val agent = ServiceLocator.agentCore

    val catalog = com.tibatech.gptmax.data.repo.ModelCatalog.entries

    val installed = MutableStateFlow<List<File>>(emptyList())
    val downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val engineLoaded = MutableStateFlow(false)
    val engineError = MutableStateFlow("")
    val loadedModel = MutableStateFlow("")
    val benchmarkStatus = MutableStateFlow<ModelBenchmarkStatus>(ModelBenchmarkStatus.Idle)

    // 2026-12-06 review: a native load() swap under a second load() "would
    // crash" (this file's own comment) — the double-tap guard is now an
    // atomic CAS flag set SYNCHRONOUSLY, not a StateFlow set later.
    private val loadInFlight = AtomicBoolean(false)

    // 2026-12-06 review: in-flight download jobs are kept per model id so
    // a second tap cannot spawn a competing flow over the same .part file,
    // and the UI can CANCEL a multi-GB transfer.
    // 2026-12-07 review: ConcurrentHashMap — invokeOnCompletion fires on
    // whatever thread completes the coroutine, not only Main.
    private val downloadJobs = ConcurrentHashMap<String, Job>()

    init {
        refresh()
        engineLoaded.value = local.isLoaded
        viewModelScope.launch {
            loadedModel.value = settings.snapshot().localModelPath
        }
    }

    fun refresh() {
        viewModelScope.launch {
            installed.value = withContext(Dispatchers.IO) { models.installed() }
        }
    }

    /** Cancels an in-flight download; the .part file is kept for resume. */
    fun cancelDownload(id: String) {
        downloadJobs.remove(id)?.cancel()
        // 2026-12-07 review: cancelling the flow ends it WITHOUT a terminal
        // emission — the stale Retrying/Progress entry made the card a dead
        // "resuming…" forever and download() refused to restart. Clearing
        // the entry lets the UI offer Download again (the .part file stays
        // on disk, so the next tap RESUMES, not restarts).
        downloads.value = downloads.value - id
    }

    fun download(entry: ModelCatalogEntry) {
        // Resumable download (2026-12-05): Progress AND Retrying are both
        // "transfer in flight" — a second tap must not spawn a competing
        // flow that would fight over the same .part file. The live Job is
        // the authoritative in-flight marker (2026-12-06 review): the old
        // state-flow probe had a race window before the first emission.
        if (downloadJobs[entry.id]?.isActive == true) return
        val current = downloads.value[entry.id]
        if (current is DownloadState.Progress || current is DownloadState.Retrying) return
        val job = viewModelScope.launch {
            models.download(entry).collect { state ->
                downloads.value = downloads.value + (entry.id to state)
                if (state is DownloadState.Done) refresh()
            }
        }
        downloadJobs[entry.id] = job
        // invokeOnCompletion returns a DisposableHandle — assign the JOB
        // itself to the map (2026-12-06 CI compile fix).
        job.invokeOnCompletion { downloadJobs.remove(entry.id) }
    }

    fun load(file: File) {
        // Atomic double-tap guard: set BEFORE any suspension point.
        if (!loadInFlight.compareAndSet(false, true)) return
        if (benchmarkStatus.value is ModelBenchmarkStatus.Running) {
            engineError.value = "لا يمكن تبديل النموذج أثناء فحص الجودة"
            loadInFlight.set(false)
            return
        }
        // Review #3: refuse while the agent runs OR the engine is mid-generation
        // (chat streaming) — swapping underneath a native read would crash.
        if (agent.running.value || local.busy) {
            engineError.value = "لا يمكن تبديل النموذج: هناك توليد قيد التشغيل"
            loadInFlight.set(false)
            return
        }
        viewModelScope.launch {
            try {
                benchmarkStatus.value = ModelBenchmarkStatus.Idle
                val s: GpTMaxSettings = settings.snapshot()
                val ok = local.load(file.absolutePath, s.nCtx, s.nThreads)
                engineLoaded.value = ok && local.isLoaded
                if (ok) {
                    engineError.value = ""
                    loadedModel.value = file.absolutePath
                    settings.setLocalModel(file.absolutePath)
                    runModelBenchmark()
                } else {
                    engineError.value = local.lastError.ifBlank { "فشل تحميل النموذج" }
                }
            } finally {
                loadInFlight.set(false)
            }
        }
    }

    private suspend fun runModelBenchmark() {
        benchmarkStatus.value = ModelBenchmarkStatus.Running(0, 0)
        try {
            val assets = ServiceLocator.applicationContext.assets
            val challenges = assets.open("benchmarks/reasoning-smoke-v1.json")
                .bufferedReader()
                .use { it.readText() }
            val answerKey = assets.open("benchmarks/answer-key-v1.json")
                .bufferedReader()
                .use { it.readText() }
            val suite = LocalModelBenchmark.parse(challenges, answerKey)
            benchmarkStatus.value = ModelBenchmarkStatus.Running(0, suite.cases.size)
            benchmarkStatus.value = ModelBenchmarkStatus.Completed(
                LocalModelBenchmark.evaluate(local, suite) { completed, total ->
                    benchmarkStatus.value = ModelBenchmarkStatus.Running(completed, total)
                },
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            benchmarkStatus.value = ModelBenchmarkStatus.Failed(
                error.message ?: error.javaClass.simpleName,
            )
        }
    }

    /** Review #3: refuse to unload while the agent or a chat stream holds the engine. */
    fun unload() {
        if (benchmarkStatus.value is ModelBenchmarkStatus.Running) {
            engineError.value = "لا يمكن إلغاء تحميل المحرك أثناء فحص الجودة"
            return
        }
        if (agent.running.value || local.busy) {
            engineError.value = "لا يمكن الإلغاء: هناك توليد قيد التشغيل"
            return
        }
        // 2026-12-07 review: nativeFree takes the native engine mutex — it
        // must not run on the MAIN dispatcher (ANR behind a generation).
        // local.unload() is now suspend + Default.
        viewModelScope.launch { local.unload() }
        engineLoaded.value = false
        loadedModel.value = ""
    }

    /** Review #3: refuse to delete the model file a run or stream is reading. */
    fun delete(file: File) {
        if (benchmarkStatus.value is ModelBenchmarkStatus.Running) {
            engineError.value = "لا يمكن حذف النماذج أثناء فحص الجودة"
            return
        }
        if (agent.running.value || local.busy) {
            engineError.value = "لا يمكن الحذف: هناك توليد قيد التشغيل على هذا النموذج"
            return
        }
        models.delete(file)
        refresh()
    }
}

sealed interface ModelBenchmarkStatus {
    object Idle : ModelBenchmarkStatus
    data class Running(val completed: Int, val total: Int) : ModelBenchmarkStatus
    data class Completed(val report: LocalBenchmarkReport) : ModelBenchmarkStatus
    data class Failed(val message: String) : ModelBenchmarkStatus
}

// ---------------------------------------------------------------------------
// Editor — workspace files over SAF.
// ---------------------------------------------------------------------------

class EditorViewModel : ViewModel() {

    private val workspace = ServiceLocator.workspace

    // Phase 1 (external review, high severity): save is a verified
    // transaction — the "unsaved" flag clears ONLY after the write is
    // confirmed by read-back; failures keep the edits unsaved and surface
    // an error instead of silently reporting success.
    private val saveTransaction = SaveTransaction(workspace)

    // 2026-12-06 review: the UI used to write these flows DIRECTLY
    // (EditorScreen set openFile.value = ""). Expose read-only StateFlows;
    // mutations go through the view-model (closeFile() added below).
    private val _files = MutableStateFlow<List<WorkspaceRepository.FileNode>>(emptyList())
    val files: StateFlow<List<WorkspaceRepository.FileNode>> = _files.asStateFlow()
    private val _openFile = MutableStateFlow("")
    val openFile: StateFlow<String> = _openFile.asStateFlow()
    private val _content = MutableStateFlow("")
    val content: StateFlow<String> = _content.asStateFlow()
    private val _dirty = MutableStateFlow(false)
    val dirty: StateFlow<Boolean> = _dirty.asStateFlow()
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()
    private val _saveError = MutableStateFlow("")
    val saveError: StateFlow<String> = _saveError.asStateFlow()

    /** Phase 6: bumped on every keystroke — binds a save to its text version. */
    private var editGeneration = 0L

    val hasRoot: StateFlow<Boolean> =
        workspace.root.map { it != null }
            .stateIn(viewModelScope, SharingStarted.Eagerly, workspace.root.value != null)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _files.value = withContext(Dispatchers.IO) { collectFiles(maxDepth = 4) }
        }
    }

    fun open(path: String) {
        viewModelScope.launch {
            // 2026-12-07 review: a FAILED read used to open the editor as an
            // empty, clean file — the next save then wrote "" over the real
            // file and the read-back verify CONFIRMED the destruction. A
            // failed read now refuses to open and surfaces the error.
            val result = withContext(Dispatchers.IO) { runCatching { workspace.read(path) } }
            val text = result.getOrNull()
            if (text == null) {
                _saveError.value = "تعذّر قراءة الملف — رُفض فتحه فارغًا حمايةً من فقد المحتوى"
                return@launch
            }
            _content.value = text
            _openFile.value = path
            _dirty.value = false
        }
    }

    /** 2026-12-06 review: the ONLY sanctioned way for the UI to close a file. */
    fun closeFile() {
        // An unsaved file is refused: the caller (EditorScreen) shows the
        // save bar instead of silently discarding the user's edits.
        if (_dirty.value) return
        _openFile.value = ""
        _content.value = ""
        _saveError.value = ""
    }

    fun onContentChange(value: String) {
        _content.value = value
        _dirty.value = true
        editGeneration += 1
    }

    /**
     * Phase 6 (external review, stale-save race): the save is bound to the
     * EXACT text generation and workspace it started on.
     * - a save finishing over NEWER edits keeps the unsaved flag (the older
     *   bytes landed; the newer edits are still not on disk);
     * - a workspace switch mid-save is surfaced as an error instead of
     *   silently clearing the flag for the wrong project;
     * - a failed save keeps the flag and the error is shown (EditorScreen).
     */
    fun save() {
        val path = openFile.value
        if (path.isBlank() || saving.value) return
        val textAtCall = content.value
        val generationAtCall = editGeneration
        val rootAtCall = workspace.root.value?.uri?.toString()
        viewModelScope.launch {
            _saving.value = true
            _saveError.value = ""
            val outcome = withContext(Dispatchers.IO) { saveTransaction.save(path, textAtCall) }
            _saving.value = false
            val rootNow = workspace.root.value?.uri?.toString()
            when {
                rootNow != rootAtCall -> {
                    _dirty.value = true
                    _saveError.value = "تغيّرت مساحة العمل أثناء الحفظ — أعد فتح الملف في المشروع الجديد ثم احفظ"
                }
                outcome.confirmed && editGeneration == generationAtCall -> _dirty.value = false
                outcome.confirmed -> {
                    // Older text landed, but newer edits exist — they remain unsaved.
                    _dirty.value = true
                }
                else -> {
                    // The unsaved flag stays TRUE: the user's edits are not on
                    // disk yet, and the reason is surfaced instead of swallowed.
                    _dirty.value = true
                    _saveError.value = outcome.error
                }
            }
        }
    }

    /** Phase 6: the user acknowledged the save failure banner. */
    fun dismissSaveError() {
        _saveError.value = ""
    }

    private suspend fun collectFiles(maxDepth: Int): List<WorkspaceRepository.FileNode> {
        val out = mutableListOf<WorkspaceRepository.FileNode>()
        suspend fun walk(path: String, depth: Int) {
            if (depth > maxDepth || out.size > 400) return
            workspace.list(path).forEach { node ->
                if (node.isDir) walk(node.path, depth + 1) else out += node
            }
        }
        walk("", 0)
        return out.sortedBy { it.path }
    }
}

// ---------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------

class SettingsViewModel : ViewModel() {

    private val settings = ServiceLocator.settings

    val state: StateFlow<GpTMaxSettings?> =
        settings.settingsFlow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val presets = com.tibatech.gptmax.core.router.CloudBridge.PRESETS

    fun saveProvider(config: com.tibatech.gptmax.core.router.ProviderConfig) {
        viewModelScope.launch { settings.updateProvider(config) }
    }

    fun setCloudFirst(value: Boolean) {
        viewModelScope.launch { settings.setCloudFirst(value) }
    }

    fun setAutoApprove(value: Boolean) {
        viewModelScope.launch { settings.setAutoApprove(value) }
    }

    fun setEngineTuning(nCtx: Int, nThreads: Int) {
        viewModelScope.launch { settings.setEngineTuning(nCtx, nThreads) }
    }

    fun applyWorkspace(uri: android.net.Uri): Boolean =
        ServiceLocator.workspace.setRoot(uri)
}
