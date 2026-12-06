# Competitor Patterns — how GpTMax maps the known agent-design art

Cursor / Z.ai / Harness / DeepSeek agent loops share a set of DESIGN patterns
(not "knowledge to load" — code to implement). This document maps each pattern
to the concrete GpTMax mechanism and names the honest gaps. Review date:
2026-12-07 (tool upgrade round).

| Pattern (competitor art) | GpTMax mechanism | Where in code |
|---|---|---|
| Plan-then-execute | `PLANNING -> GATHERING -> ACTING -> VALIDATING` loop; GBNF grammar constrains the plan JSON at the sampler level (an 8B-class model cannot emit invalid steps) | `core/agent/AgentCore.kt`, `core/prompts/PromptTemplates.PLAN_GRAMMAR` |
| Small, reviewable edits | `patch_file` (unified diff, fail-closed apply, context-match only) + approval card showing the EXACT diff before any mutation | `core/agent/UnifiedDiff.kt`, `core/guardrails/ApprovalGate.kt` |
| Test loop (write → run → read result) | Read-only sandboxed terminal (`run_command`, 50+ allowlisted binaries) + honest outcomes: a run without evidence CANNOT report DONE; the reviewer is required to flag unverified claims | `core/guardrails/CommandIsolation.kt`, `PromptTemplates.validateSystem` |
| Context management | Repo map + goal-aware memory recall + budgets (`ContextBudget` trims oldest observations, diff evidence capped, prompt-size hard gate before the engine) | `core/context/ContextBudget.kt`, `ContextBuilder.kt`, `core/guardrails/InferenceSafety` |
| Durable memory of lessons | Every failed step records a LESSON (what failed / why / next action) and every run-crash records a run-level lesson; recall is goal-aware so similar tasks see them first | `core/memory/ProjectMemory.KIND_LESSON`, `AgentCore` failure paths |
| Deterministic tools over mental math | The four computation tools (`compute`/`convert`/`molar`/`symbolic`) — the sympy/pint/rdkit/subset roles, offline, zero-dependency, fail-closed | `core/science/ScriptEvaluator.kt`, `UnitEngine.kt`, `ChemistryTool.kt`, `SymbolicTool.kt` |
| Scientific method as a loop discipline | Mandatory method block in the planning prompt: hypothesis → smallest verifiable step → observe actual output → classify failures → one-variable retries → evidence-only success → memory → 3-strike strategy change | `PromptTemplates.SCIENTIFIC_METHOD` |
| Resumability | Durable run snapshots + write journal fingerprint verification (a resumed run never re-executes a landed write and never silently overwrites a drifted file) | `core/agent/RunResumeStore.kt`, `WriteJournal.kt` |

## Honest gaps (measured, not hidden)

1. **Test loop is read-only on-device.** The sandbox cannot run a project's
   build/tests inside the agent (no write+execute on Android without rooting
   the trust model). The mitigation is evidence-based reviewing instead of
   test-running; a full test loop would need a VM/WorkManager harness and is
   tracked as future work, not claimed as shipped.
2. **Full sympy/numpy/rdkit are not embedded.** Android has no Python runtime
   by default; embedding one (Chaquopy) would add ~100 MB and a licensing/
   supply-chain surface to a fully-offline app. The shipped tools cover the
   task classes the benchmark actually measures (algebra, units, molar
   stoichiometry, arithmetic) — and the benchmark's tools-on vs tools-off
   comparison is the honest way to decide whether the coverage is enough.
3. **pass@1 rows for real models are Phase C** (on-device LocalEngine runs);
   the JVM suite proves the harness and the tool layer, not the model.

## Measurement protocol (agent vs raw model)

1. Run the 40 v2 tasks with tools available (`tools=on`).
2. Run them with the four computation tools removed from the registry and
   grammar (`tools=off`) — the same model, same prompts minus the tool hint.
3. Compare per-category pass@1, steps, and undetected errors.
4. Adopt per category: the agent (tools) wins a category → that category's
   tool path is the default. It loses → diagnose the CAUSE (tool missing?
   plan weak? result never verified?) and fix the cause, then re-measure.
   Never repeat a failed configuration unchanged (scientific method, step 5).
