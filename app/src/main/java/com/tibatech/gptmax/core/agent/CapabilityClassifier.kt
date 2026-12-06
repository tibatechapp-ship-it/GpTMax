package com.tibatech.gptmax.core.agent

/**
 * Phase 7 (external-review roadmap M5): central capability classes for agent
 * steps.
 *
 * The external review requires approval for "destructive, network,
 * credential, publish, or merge actions". Until now that rule lived in two
 * disconnected lists: [PlanParser] hard-coded four tool names as
 * approval-gated, and [com.tibatech.gptmax.core.guardrails.ApprovalGate]
 * hard-coded run_command as the only thing auto-approve never covers. A
 * future tool (or a typo in either list) would silently run without a human
 * decision.
 *
 * One classifier now answers both questions:
 * - which capability class a tool belongs to, and
 * - whether the user's auto-approve setting may ever cover it.
 *
 * Contract (matches the phase 6 behavior the tests pin):
 * - READ steps (list_dir / read_file / grep / finish) may be auto-approved;
 * - WRITE steps (write_file / patch_file / delete_file) may be auto-approved
 *   — they are journaled with a full rollback copy, verified by read-back,
 *   and confined to the workspace by PathGuard;
 * - PROCESS (run_command), NETWORK, PUBLISH, CREDENTIAL, MERGE and UNKNOWN
 *   are NEVER auto-approved — they always require an explicit human
 *   decision. run_command effects cannot be rolled back by any journal;
 *   network/publish actions leave the device; credential actions touch
 *   secrets; merge actions rewrite shared history.
 *
 * Fail-closed: a tool name that is not in the table classifies as UNKNOWN
 * and therefore always goes through the approval gate. Registering a new
 * tool without classifying it cannot open a gate bypass.
 *
 * Note: the BYOK cloud bridge ([com.tibatech.gptmax.core.router.CloudBridge])
 * is not a tool — it is the user-configured planning/validation engine and is
 * never invoked from a plan step. The NETWORK class is reserved for the day
 * a network-capable tool is registered; the gate is ready before the tool.
 */
enum class CapabilityClass {
    READ, WRITE, PROCESS, NETWORK, PUBLISH, CREDENTIAL, MERGE, UNKNOWN,
}

object CapabilityClassifier {

    /**
     * Tools that only observe the workspace and can never mutate anything.
     * 2026-12-07 tool upgrade: the four DETERMINISTIC computation tools
     * (compute/convert/molar/symbolic) are pure math engines — no workspace
     * access, no processes, no network — so they classify as READ and run
     * without the approval gate. They are still fail-closed registered:
     * an unregistered tool name stays UNKNOWN and gated.
     */
    private val readOnly = setOf(
        "list_dir", "read_file", "grep", "finish",
        "compute", "convert", "molar", "symbolic",
    )

    /** Workspace-mutating tools — journaled, rollback-able, path-confined. */
    private val workspaceWrites = setOf("write_file", "patch_file", "delete_file")

    /**
     * Reserved names for future tools. They are not registered yet, but the
     * moment one appears — or a model invents one — it lands in the right
     * class instead of slipping past the gate as an unknown read.
     */
    private val networkTools = setOf(
        "cloud_call", "cloud_infer", "http_request", "fetch_url", "download_file",
    )
    private val publishTools = setOf("publish", "share", "upload", "post_message")
    private val credentialTools = setOf("use_credential", "store_secret", "read_secret")
    private val mergeTools = setOf("git_push", "git_merge", "merge_branch")

    /** Classes for a tool name; unknown names classify as [CapabilityClass.UNKNOWN]. */
    fun classify(tool: String): Set<CapabilityClass> {
        val t = tool.trim().lowercase()
        return when (t) {
            in readOnly -> setOf(CapabilityClass.READ)
            in workspaceWrites -> setOf(CapabilityClass.WRITE)
            "run_command" -> setOf(CapabilityClass.PROCESS, CapabilityClass.WRITE)
            in networkTools -> setOf(CapabilityClass.NETWORK)
            in publishTools -> setOf(CapabilityClass.PUBLISH, CapabilityClass.NETWORK)
            in credentialTools -> setOf(CapabilityClass.CREDENTIAL)
            in mergeTools -> setOf(CapabilityClass.MERGE)
            else -> setOf(CapabilityClass.UNKNOWN)
        }
    }

    /**
     * Auto-approve may cover pure READ and pure WRITE steps only. Command
     * execution, every network/publish/credential/merge action and every
     * unknown tool always require an explicit human decision — enforced in
     * one place, both for freshly parsed plans ([PlanParser]) and for steps
     * restored from a resume snapshot ([RunResumeStore]).
     */
    fun autoApproveMayCover(tool: String): Boolean {
        val classes = classify(tool)
        return classes == setOf(CapabilityClass.READ) ||
            classes == setOf(CapabilityClass.WRITE)
    }

    /**
     * Steps that must pass the human approval gate: everything that is not a
     * pure observation. WRITE/PROCESS/NETWORK/PUBLISH/CREDENTIAL/MERGE and
     * UNKNOWN all enter the gate (with the user's auto-approve setting still
     * allowed to cover READ and journaled WRITE — see [autoApproveMayCover];
     * PROCESS/NETWORK/PUBLISH/CREDENTIAL/MERGE/UNKNOWN are never covered).
     *
     * Regression note (CI gate, commit 14966e7): [PlanParser] previously
     * derived the gate from `!autoApproveMayCover(tool)`, which silently
     * un-gated write_file/patch_file/delete_file (WRITE is auto-approvable,
     * so the negation is false) while leaving the gate only for
     * PROCESS/NETWORK/UNKNOWN. The phase 5/6 contract — every workspace
     * mutation goes through the gate, with a diff preview and a journal
     * entry — must stay intact regardless of the auto-approve setting, so
     * the gate predicate is derived from the capability CLASS, not from what
     * auto-approve may cover. [RunResumeStore] re-applies this on restore so
     * an old snapshot cannot carry an un-gated mutation past the gate.
     */
    fun requiresGate(tool: String): Boolean =
        classify(tool.trim().lowercase()) != setOf(CapabilityClass.READ)
}
