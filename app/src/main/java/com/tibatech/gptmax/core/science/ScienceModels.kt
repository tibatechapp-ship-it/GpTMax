package com.tibatech.gptmax.core.science

/**
 * Scientific Reference layer (2026-12-06 field request: "make the agent a
 * REFERENCE — add ALL the mathematical, physical and chemical rules; rules
 * first, not examples").
 *
 * WHY A DETERMINISTIC LAYER (the design argument, not a feature list):
 * A local GGUF model generates tokens probabilistically. Arithmetic and law
 * recall are exactly the tasks where probabilistic generation fails — a 2B
 * model can answer "0.1 + 0.2" wrong and still sound confident, and no
 * prompt engineering fixes that. Every serious competitor (Cursor, Cline,
 * Aider, Devin) hits the same wall and solves it the same way: they bolt a
 * deterministic tool (calculator, code interpreter, math engine) onto the
 * model and let the MODEL CALL the tool instead of guessing. The published
 * research agrees — tool-augmented small models consistently outperform
 * much larger unaugmented ones on calculation-heavy benchmarks (PAL /
 * Program-of-Thoughts results, GSM8K with calculator tooling, tool-use
 * papers from 2023-2025 across major labs).
 *
 * GpTMax runs FULLY OFFLINE, so the "tool" must live in the app itself:
 * - [FormulaEvaluator] is the calculator (exact, sandboxed, no eval);
 * - [MathReference]/[PhysicsReference]/[ChemistryReference] are the rule
 *   catalog (173 laws with formulas, conditions, variables, pitfalls —
 *   Arabic-first because the UI contract is Arabic);
 * - [RuleMatcher] retrieves the RIGHT rule for a query (rules-first: the
 *   model is not asked to memorize the formula, it is HANDED it);
 * - [ScienceSolvers] turn the most common law families into closed-form
 *   calculators with worked steps;
 * - [ScienceOrchestrator] composes the final answer and exposes a prompt
 *   augmentation hook for the agent loop.
 *
 * Pure Kotlin, no Android imports — the whole layer is JVM-testable, and
 * [com.tibatech.gptmax.ScientificReferenceTests] pins correctness with
 * values cross-verified against an independent Python reference.
 */

/** The three sciences the reference covers, with their Arabic display names. */
enum class ScienceDomain(val arabic: String, val code: String) {
    MATH("الرياضيات", "math"),
    PHYSICS("الفيزياء", "phys"),
    CHEMISTRY("الكيمياء", "chem"),
}

/**
 * One catalog entry: a law / formula / rule with everything the agent needs
 * to APPLY it, not just quote it. Arabic-first fields follow the app's
 * Arabic UI contract; [triggers] carry both Arabic and English keywords so
 * retrieval works in either language.
 */
data class ScienceRule(
    /** Stable unique id, e.g. "math.algebra.quadratic-formula". */
    val id: String,
    val domain: ScienceDomain,
    /** Arabic topic grouping, e.g. "الجبر". */
    val topic: String,
    /** Arabic rule title. */
    val title: String,
    /** The formula in plain math notation (Unicode, no LaTeX). */
    val formula: String,
    /** When and how to use the rule (Arabic). */
    val statement: String,
    /** Variable legend (Arabic). */
    val variables: String,
    /** Applicability conditions / sign conventions / classic pitfalls. */
    val conditions: String = "",
    /** Retrieval keywords — Arabic and English, lowercase, pre-normalized. */
    val triggers: List<String>,
)

/**
 * The composed answer for a science query: deterministic text (Arabic or
 * English following the query), the rules that were used, and whether a
 * closed-form solver produced an exact numeric result.
 */
data class ScienceAnswer(
    val text: String,
    val arabic: Boolean,
    val rules: List<ScienceRule>,
    val solved: Boolean,
    val domain: ScienceDomain,
)
