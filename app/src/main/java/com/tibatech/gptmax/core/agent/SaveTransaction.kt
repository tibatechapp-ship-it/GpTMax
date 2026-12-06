package com.tibatech.gptmax.core.agent

import com.tibatech.gptmax.core.guardrails.PathGuard
import com.tibatech.gptmax.core.guardrails.SensitivePaths

/**
 * Phase 1 (external review, high severity): verified save for the editor.
 *
 * The old EditorViewModel ignored the result of workspace.write() and
 * cleared the "unsaved" flag unconditionally — a failed provider write
 * silently looked saved, losing user edits on the next navigation. The
 * transaction returns a confirmed outcome ONLY after the write succeeded
 * AND a read-back matches the bytes handed in; the caller must clear the
 * unsaved flag exactly when confirmed == true, and surface the error
 * otherwise.
 *
 * Pure Kotlin: unit-testable on the JVM without Android.
 */
class SaveTransaction(private val workspace: WorkspaceOps) {

    data class Outcome(
        val confirmed: Boolean,
        val error: String,
    )

    suspend fun save(path: String, content: String): Outcome {
        val clean = path.trim()
        if (clean.isBlank()) return Outcome(false, "no file open")
        if (!PathGuard.isAllowed(clean)) return Outcome(false, PathGuard.describe())
        if (SensitivePaths.isSensitive(clean)) return Outcome(false, SensitivePaths.describe(clean))
        if (SensitivePaths.isProtectedFromWrite(clean)) {
            return Outcome(false, SensitivePaths.describeWrite(clean))
        }
        // 2026-12-07 review: the symlink-containment choke point that all
        // three agent mutators run (ToolRegistry) was missing on the editor
        // save — the fourth mutator. PathGuard is purely lexical, so this is
        // the only canonical-path defense a filesystem-backed workspace gets.
        if (workspace.resolvesOutsideRoot(clean)) {
            return Outcome(false, "blocked: the path resolves outside the granted workspace root")
        }

        val writeAttempt = runCatching { workspace.write(clean, content) }
        if (writeAttempt.isFailure || !writeAttempt.getOrDefault(false)) {
            // 2026-12-07 review: the underlying cause (SAF permission revoked,
            // disk full…) was swallowed — the user saw a generic message and
            // could not act on it. Surface the reason.
            val why = writeAttempt.exceptionOrNull()?.message
            return Outcome(
                false,
                if (why.isNullOrBlank()) {
                    "save failed — your changes are NOT saved yet"
                } else {
                    "save failed: $why — your changes are NOT saved yet"
                },
            )
        }

        // Read-back verify: an externally rewritten file must not count as saved.
        val back = runCatching { workspace.read(clean) }.getOrNull()
        return if (back == content) Outcome(true, "")
        else Outcome(false, "save could not be verified (file diverged) — your changes are NOT saved yet")
    }
}
