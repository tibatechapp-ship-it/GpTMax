package com.tibatech.gptmax.core.science

import java.util.Locale

/**
 * Safe script executor — the agent's `compute` tool (2026-12-07 tool
 * upgrade: "منفّذ كود آمن" — the model must CALL a deterministic engine
 * instead of doing mental arithmetic, because a small local model
 * hallucinates digits far more often than it hallucinates words).
 *
 * Language (deliberately minimal — bounded by construction):
 * ```
 * # comment
 * r = 2^10          // assignment (expression on the right)
 * x = 3 * pi
 * print(r / 4)      // emit one value
 * ```
 * - expressions use the [FormulaEvaluator] grammar (+ variables);
 * - constants pi/e/c/g/h/kb/na/r_gas/f_faraday/e0 are ALWAYS the built-ins
 *   (a script can never shadow them — see FormulaEvaluator.evalOrNull);
 * - NO loops, NO conditionals, NO string ops, NO I/O, NO reflection, NO
 *   dynamic execution: a hostile "script" can only fail with an error,
 *   never run anything. Non-termination is impossible by design.
 *
 * Caps: [MAX_LINES] lines, [MAX_LINE_CHARS] per line, [MAX_VARS] variables.
 * Output: one line per print() call, values formatted by
 * [FormulaEvaluator.format] (integers stay integers). Errors carry the
 * 1-based line number. Never throws.
 */
object ScriptEvaluator {

    class ScriptException(message: String) : IllegalArgumentException(message)

    data class Result(val ok: Boolean, val output: String)

    fun run(script: String): Result {
        val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Result(false, "empty script")
        if (lines.size > MAX_LINES) {
            return Result(false, "too many lines (${lines.size} > $MAX_LINES)")
        }
        val vars = LinkedHashMap<String, Double>()
        val out = mutableListOf<String>()
        lines.forEachIndexed { i, raw ->
            val n = i + 1
            if (raw.length > MAX_LINE_CHARS) {
                return Result(false, "line $n: too long (max $MAX_LINE_CHARS chars)")
            }
            if (raw.startsWith("#")) return@forEachIndexed
            val printed = runCatching {
                when {
                    raw.startsWith("print(") && raw.endsWith(")") && raw.length > 7 -> {
                        val expr = raw.removePrefix("print(").removeSuffix(")")
                        val v = evalLine(expr, vars, n)
                        FormulaEvaluator.format(v)
                    }
                    raw.startsWith("print(") || raw.startsWith("print") -> {
                        throw ScriptException("print needs parentheses: print(<expression>)")
                    }
                    else -> {
                        val eq = raw.indexOf('=')
                        // Only a pure assignment: reject ==, <=, >= (no
                        // comparison operators exist in the grammar, but a
                        // model could emit them — fail loudly, never guess).
                        if (eq <= 0) {
                            throw ScriptException(
                                "expected 'name = expression' or 'print(expression)'",
                            )
                        }
                        val name = raw.substring(0, eq).trim()
                        if (name.isEmpty() || !name.matches(VAR_NAME_RE)) {
                            throw ScriptException("invalid variable name: '$name'")
                        }
                        val expr = raw.substring(eq + 1).trim()
                        if (expr.contains("==") || expr.contains("<=") || expr.contains(">=")) {
                            throw ScriptException("comparison operators are not part of the script grammar")
                        }
                        val v = evalLine(expr, vars, n)
                        // Store under the LOWERCASE name: FormulaEvaluator
                        // lowercases identifiers when tokenizing, so 'T' and
                        // 't' must address the same variable.
                        val key = name.lowercase(Locale.US)
                        if (vars.size >= MAX_VARS && key !in vars) {
                            throw ScriptException("too many variables (max $MAX_VARS)")
                        }
                        vars[key] = v
                        null // assignments produce no output
                    }
                }
            }.getOrElse { e ->
                return Result(false, "line $n: ${e.message ?: "script error"}")
            }
            if (printed != null) out += printed
        }
        if (out.isEmpty()) {
            return Result(false, "no output — add at least one print(expression)")
        }
        return Result(true, out.joinToString("\n"))
    }

    private fun evalLine(expr: String, vars: Map<String, Double>, line: Int): Double =
        FormulaEvaluator.evalOrNull(expr, vars)
            ?: throw ScriptException("cannot evaluate: $expr")

    private val VAR_NAME_RE = Regex("[a-zA-Z_][a-zA-Z0-9_]*")

    private const val MAX_LINES = 64
    private const val MAX_LINE_CHARS = 1000
    private const val MAX_VARS = 64
}
