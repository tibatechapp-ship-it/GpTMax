package com.tibatech.gptmax.data

import android.content.Context
import com.tibatech.gptmax.core.agent.AgentCore
import com.tibatech.gptmax.core.agent.PerformanceMonitor
import com.tibatech.gptmax.core.agent.RunResumeStore
import com.tibatech.gptmax.core.agent.WriteJournal
import com.tibatech.gptmax.core.agent.ToolRegistry
import com.tibatech.gptmax.core.context.ContextBuilder
import com.tibatech.gptmax.core.guardrails.ApprovalGate
import com.tibatech.gptmax.core.memory.ProjectMemory
import com.tibatech.gptmax.core.router.CloudBridge
import com.tibatech.gptmax.core.router.InferenceRouter
import com.tibatech.gptmax.core.router.LocalEngine
import com.tibatech.gptmax.data.db.AppDatabase
import com.tibatech.gptmax.data.repo.ModelRepository
import com.tibatech.gptmax.data.repo.TranscriptRepository
import com.tibatech.gptmax.data.repo.WorkspaceRepository
import com.tibatech.gptmax.data.settings.SettingsStore
import java.io.File

/**
 * Minimal service locator — no DI framework by design, so the whole project
 * builds with zero extra configuration.
 */
object ServiceLocator {

    lateinit var applicationContext: Context
        private set

    lateinit var settings: SettingsStore
        private set
    lateinit var database: AppDatabase
        private set

    /** 2026-12-06 review: the ONLY sanctioned write/read path for Room text columns —
     *  chat transcripts and run goal/summary are sealed with SecretVault here. */
    lateinit var transcripts: TranscriptRepository
        private set
    lateinit var workspace: WorkspaceRepository
        private set
    lateinit var models: ModelRepository
        private set
    lateinit var localEngine: LocalEngine
        private set
    lateinit var cloudBridge: CloudBridge
        private set
    lateinit var router: InferenceRouter
        private set
    lateinit var approvalGate: ApprovalGate
        private set
    lateinit var performance: PerformanceMonitor
        private set
    lateinit var agentCore: AgentCore
        private set

    /** Phase 3: file-backed resume snapshot store for interrupted agent runs. */
    lateinit var resumeStore: RunResumeStore
        private set

    /** Phase 8: durable per-project memory the agent recalls before planning. */
    lateinit var projectMemory: ProjectMemory
        private set

    fun init(context: Context) {
        applicationContext = context.applicationContext
        settings = SettingsStore(context.applicationContext)
        database = AppDatabase.build(context.applicationContext)
        transcripts = TranscriptRepository(database)
        workspace = WorkspaceRepository(context.applicationContext)
        models = ModelRepository(context.applicationContext)
        localEngine = LocalEngine()
        cloudBridge = CloudBridge(configProvider = { settings.snapshot().provider })
        // Phase 2: the router takes a snapshot PROVIDER (not the Android
        // DataStore object) so the whole routing layer is JVM-testable.
        router = InferenceRouter(
            settingsSnapshot = { settings.snapshot() },
            local = localEngine,
            cloud = cloudBridge,
        )
        approvalGate = ApprovalGate(autoApprove = {
            runCatching { settings.snapshot().autoApproveWrites }.getOrDefault(false)
        })
        // Review #6: one shared performance monitor feeds tool timing stats,
        // and the app sandbox dir backs the isolated run_command scratch space.
        performance = PerformanceMonitor()
        // Phase 3: the resume snapshot lives in the app-private files dir.
        resumeStore = RunResumeStore(File(context.applicationContext.filesDir, "agent-resume"))
        // Phase 8 (developer memory): per-workspace facts survive process
        // death and are recalled before every plan.
        projectMemory = ProjectMemory(File(context.applicationContext.filesDir, "agent-memory"))
        agentCore = AgentCore(
            router = router,
            tools = ToolRegistry(
                workspace,
                // Phase 6 (external review, data durability): the rollback
                // journal is DURABLE and process-death-safe — full byte
                // copies on disk let a resumed run verify what already
                // landed and roll back byte-exact at any later time.
                // 2026-12-06 review: capacity must cover a full MAX_STEPS=24
                // plan (all-write steps) plus carry-over — at 20 entries a
                // long plan silently evicted the journal entries a resumed
                // run needs to verify, defeating the no-duplicate-write rule.
                journal = WriteJournal(
                    File(context.applicationContext.filesDir, "agent-journal"),
                    maxEntries = 48,
                ),
                monitor = performance,
                commandContext = context.applicationContext,
            ),
            context = ContextBuilder(workspace),
            approval = approvalGate,
            resumeStore = resumeStore,
            memory = projectMemory,
        )
    }
}
