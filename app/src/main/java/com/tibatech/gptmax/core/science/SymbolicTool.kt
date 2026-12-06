package com.tibatech.gptmax.core.science

/**
 * Symbolic polynomial CAS — the agent's `symbolic` tool (2026-12-07 tool
 * upgrade: the `sympy` role for the algebra that a small local model
 * reliably gets wrong when it must "remember" how to differentiate or
 * expand). Deterministic, offline, zero dependencies.
 *
 * Supported: polynomials in ONE variable over the standard arithmetic
 * grammar (+ - * / ^ parentheses, implicit multiplication like `3x` or
 * `2(x+1)`). Operations:
 *   - solve     : equation (`x^2-3x+2=0`) -> all real roots (exact for
 *                 linear/quadratic, rational-root + Newton for higher)
 *   - derivative: d/dx (exact, polynomial)
 *   - integrate : integral dx (polynomial, +C)
 *   - expand    : multiply everything out and normalize
 *   - simplify  : normalize (combine like terms)
 *   - evaluate  : numeric value at x=[at]
 *
 * Non-polynomial input (sin, sqrt, variables in exponents, two variables)
 * fails with a clear error — fail-closed, never a guessed answer.
 * Output format (pinned by tests and eval tasks):
 *   derivative: 9x^2 - 2
 *   integral: x^2 + C
 *   expand: x^2 - 1
 *   solutions: [1, 2]
 * Never throws.
 */
object SymbolicTool {

    class PolyException(message: String) : IllegalArgumentException(message)

    private fun trim(m: Map<Int, Double>): Map<Int, Double> =
        m.filterValues { kotlin.math.abs(it) > 1e-12 }

    internal fun add(a: Map<Int, Double>, b: Map<Int, Double>): Map<Int, Double> {
        val out = a.toMutableMap()
        for ((d, c) in b) out[d] = (out[d] ?: 0.0) + c
        return trim(out)
    }

    internal fun sub(a: Map<Int, Double>, b: Map<Int, Double>): Map<Int, Double> =
        add(a, b.mapValues { -it.value })

    internal fun mul(a: Map<Int, Double>, b: Map<Int, Double>): Map<Int, Double> {
        val out = mutableMapOf<Int, Double>()
        for ((d1, c1) in a) for ((d2, c2) in b) {
            out[d1 + d2] = (out[d1 + d2] ?: 0.0) + c1 * c2
        }
        return trim(out)
    }

    internal fun pow(a: Map<Int, Double>, n: Int): Map<Int, Double> {
        require(n >= 0) { "negative exponent" }
        var acc: Map<Int, Double> = mapOf(0 to 1.0)
        repeat(n) { acc = mul(acc, a) }
        return acc
    }

    // ---------------------------------------------------------------- API

    fun run(op: String, expr: String, variable: String, at: String?): String =
        runCatching { runStrict(op, expr, variable, at) }
            .getOrElse { e -> "symbolic failed: ${e.message ?: "invalid input"}" }

    private fun runStrict(opRaw: String, exprRaw: String, variable: String, at: String?): String {
        val op = opRaw.trim().lowercase()
        val expr = exprRaw.trim()
        if (expr.isEmpty()) throw PolyException("empty expression")
        val v = variable.trim().ifEmpty { "x" }
        if (!v.matches(Regex("[a-zA-Z]"))) {
            throw PolyException("variable must be one letter, got '$v'")
        }
        // equations: solve supports LHS = RHS
        val eq = expr.indexOf('=')
        return when (op) {
            "solve" -> {
                if (eq < 0) {
                    rootsOf(parse(expr, v)).sorted().let { "solutions: ${formatRoots(it)}" }
                } else {
                    val lhs = parse(expr.substring(0, eq), v)
                    val rhs = parse(expr.substring(eq + 1), v)
                    rootsOf(sub(lhs, rhs)).sorted().let { "solutions: ${formatRoots(it)}" }
                }
            }
            "derivative", "differentiate", "diff" -> {
                if (eq >= 0) throw PolyException("derivative takes an expression, not an equation")
                "derivative: " + format(derivative(parse(expr, v)), v)
            }
            "integrate", "integral", "antiderivative" -> {
                if (eq >= 0) throw PolyException("integrate takes an expression, not an equation")
                "integral: " + format(integrate(parse(expr, v)), v) + " + C"
            }
            "expand" -> {
                if (eq >= 0) throw PolyException("expand takes an expression, not an equation")
                "expand: " + format(expand(parse(expr, v)), v)
            }
            "simplify", "normalize" -> {
                if (eq >= 0) throw PolyException("simplify takes an expression, not an equation")
                "simplify: " + format(expand(parse(expr, v)), v)
            }
            "evaluate", "eval" -> {
                if (eq >= 0) throw PolyException("evaluate takes an expression, not an equation")
                val x = at?.trim()?.takeIf { it.isNotBlank() }
                    ?: throw PolyException("evaluate needs at=<value>")
                val xv = FormulaEvaluator.evalOrNull(x)
                    ?: throw PolyException("cannot read at value '$x'")
                val p = expand(parse(expr, v))
                val value = p.entries.sumOf { (d, c) -> c * Math.pow(xv, d.toDouble()) }
                "value: ${FormulaEvaluator.format(value)}"
            }
            else -> throw PolyException(
                "unknown op '$op' — use solve | derivative | integrate | expand | simplify | evaluate",
            )
        }
    }

    // ---------------------------------------------------------------- parse

    /**
     * Recursive-descent polynomial parser. Tokens: numbers, the variable,
     * + - * / ^ ( ). Implicit multiplication: `3x`, `2(x+1)`, `(x)(x+1)`.
     * Division is allowed ONLY by a constant polynomial (a variable in a
     * denominator is not a polynomial — fail-closed).
     */
    internal fun parse(input: String, v: String): Map<Int, Double> {
        val src = FormulaEvaluator.normalizeInput(input.trim())
        val parser = PolyParser(tokenize(src, v))
        val result = parser.parseAll()
        if (result.isEmpty()) throw PolyException("expression evaluates to zero")
        if (result.keys.any { it < 0 }) {
            throw PolyException("variable in a denominator — not a polynomial")
        }
        return result
    }

    /**
     * Recursive-descent polynomial parser as a CLASS (local functions are
     * only visible after their declaration in Kotlin — the mutual recursion
     * expr->term->unary->power->atom needs real methods).
     */
    private class PolyParser(private val toks: List<Tok>) {
        private var pos = 0

        fun parseAll(): Map<Int, Double> {
            val result = parseExpr()
            if (pos != toks.size) throw PolyException("unexpected trailing input")
            return result
        }

        private fun peek(): Tok? = toks.getOrNull(pos)

        private fun next(): Tok = toks.elementAtOrElse(pos) { throw PolyException("unexpected end of expression") }
            .also { pos++ }

        private fun parseExpr(): Map<Int, Double> {
            var acc = parseTerm()
            while (true) {
                val t = peek()
                if (t is Tok.Op && (t.ch == '+' || t.ch == '-')) {
                    next()
                    val rhs = parseTerm()
                    acc = if (t.ch == '+') add(acc, rhs) else sub(acc, rhs)
                } else return acc
            }
        }

        private fun parseTerm(): Map<Int, Double> {
            var acc = parseUnary()
            while (true) {
                val t = peek()
                when {
                    t is Tok.Op && (t.ch == '*' || t.ch == '/') -> {
                        next()
                        val rhs = parseUnary()
                        acc = if (t.ch == '*') mul(acc, rhs) else divide(acc, rhs)
                    }
                    // implicit multiplication: 3x, 2(x+1), (x+1)(x-1)
                    t is Tok.Num || t is Tok.Var || t is Tok.LP -> {
                        val rhs = parseUnary()
                        acc = mul(acc, rhs)
                    }
                    else -> return acc
                }
            }
        }

        private fun parseUnary(): Map<Int, Double> {
            val t = peek()
            if (t is Tok.Op && (t.ch == '-' || t.ch == '+')) {
                next()
                val v2 = parseUnary()
                return if (t.ch == '-') v2.mapValues { -it.value } else v2
            }
            return parsePower()
        }

        private fun parsePower(): Map<Int, Double> {
            val base = parseAtom()
            val t = peek()
            if (t is Tok.Op && t.ch == '^') {
                next()
                val e = peek()
                if (e is Tok.Num && e.v == Math.floor(e.v) && e.v >= 0 && e.v <= 64) {
                    next()
                    return pow(base, e.v.toInt())
                }
                throw PolyException("exponent must be a non-negative integer <= 64")
            }
            return base
        }

        private fun parseAtom(): Map<Int, Double> {
            return when (val t = next()) {
                is Tok.Num -> mapOf(0 to t.v)
                is Tok.Var -> mapOf(1 to 1.0)
                is Tok.LP -> {
                    val inner = parseExpr()
                    if (peek() !is Tok.RP) throw PolyException("missing closing parenthesis")
                    next()
                    inner
                }
                is Tok.Op -> throw PolyException("unexpected operator '${t.ch}'")
                is Tok.RP -> throw PolyException("unexpected ')'")
            }
        }
    }

    internal fun divide(a: Map<Int, Double>, b: Map<Int, Double>): Map<Int, Double> {
        if (b.keys.size != 1 || b.keys.first() != 0) {
            throw PolyException("division by an expression containing the variable — not a polynomial")
        }
        val d = b[0] ?: throw PolyException("division by zero")
        if (kotlin.math.abs(d) < 1e-15) throw PolyException("division by zero")
        return a.mapValues { it.value / d }
    }

    private sealed class Tok {
        data class Num(val v: Double) : Tok()
        object Var : Tok()
        data class Op(val ch: Char) : Tok()
        object LP : Tok()
        object RP : Tok()
    }

    private fun tokenize(src: String, v: String): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || (c == '.' && i + 1 < src.length && src[i + 1].isDigit()) -> {
                    var j = i
                    while (j < src.length && (src[j].isDigit() || src[j] == '.')) j++
                    if (j < src.length && (src[j] == 'e' || src[j] == 'E')) {
                        var k = j + 1
                        if (k < src.length && (src[k] == '+' || src[k] == '-')) k++
                        if (k < src.length && src[k].isDigit()) {
                            while (k < src.length && src[k].isDigit()) k++
                            j = k
                        }
                    }
                    val text = src.substring(i, j)
                    out += Tok.Num(text.toDoubleOrNull() ?: throw PolyException("bad number: $text"))
                    i = j
                }
                c == v.first() || c.equals(v.first(), ignoreCase = true) -> {
                    // the variable (case-insensitive); any OTHER letter fails
                    // with the unsupported-symbol error below
                    out += Tok.Var
                    i++
                }
                c.isLetter() -> throw PolyException(
                    "unsupported symbol '$c' — one variable ('$v') and numbers only (no functions)",
                )
                c == '(' -> { out += Tok.LP; i++ }
                c == ')' -> { out += Tok.RP; i++ }
                c in "+-*/^" -> { out += Tok.Op(c); i++ }
                else -> throw PolyException("unexpected character: $c")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- math

    private fun derivative(p: Map<Int, Double>): Map<Int, Double> =
        trim(p.entries.associate { (d, c) -> (d - 1) to c * d })

    private fun integrate(p: Map<Int, Double>): Map<Int, Double> =
        trim(p.entries.associate { (d, c) -> (d + 1) to c / (d + 1) })

    private fun expand(p: Map<Int, Double>): Map<Int, Double> = trim(p)

    private fun rootsOf(p: Map<Int, Double>): List<Double> {
        if (p.isEmpty()) return emptyList() // identity handled by caller wording
        val deg = p.keys.maxOrNull() ?: 0
        return when (deg) {
            0 -> emptyList() // constant != 0: no solution
            1 -> listOf(-(p[0] ?: 0.0) / p[1]!!)
            2 -> quadratic(p[0] ?: 0.0, p[1] ?: 0.0, p[2]!!)
            else -> higherDegree(p)
        }
    }

    private fun quadratic(c: Double, b: Double, a: Double): List<Double> {
        val disc = b * b - 4 * a * c
        return when {
            disc > 1e-12 -> {
                val sq = Math.sqrt(disc)
                listOf((-b + sq) / (2 * a), (-b - sq) / (2 * a))
            }
            disc < -1e-12 -> emptyList() // no real roots
            else -> listOf(-b / (2 * a))
        }
    }

    /**
     * Degree >= 3: rational-root theorem first (integer-scaled coefficients),
     * deflating after each hit; then bounded Newton probes for the
     * remaining real roots. Deterministic; roots sorted ascending.
     */
    private fun higherDegree(p: Map<Int, Double>): List<Double> {
        var poly = p
        val found = mutableListOf<Double>()
        // rational roots on integer coefficients
        var scale = 1.0
        while (poly.values.any { kotlin.math.abs(it * scale - Math.round(it * scale)) > 1e-9 } && scale < 1e6) {
            scale *= 10
        }
        val ints = poly.mapValues { Math.round(it.value * scale) }
        val a0 = Math.abs(ints[0]?.toLong() ?: 0L)
        val an = Math.abs(ints[poly.keys.maxOrNull() ?: 0]?.toLong() ?: 1L).coerceAtLeast(1L)
        val candidates = divisors(a0).flatMap { q -> divisors(an).flatMap { pp -> listOf(pp.toDouble() / q.toDouble(), -pp.toDouble() / q.toDouble()) } }
        for (cand in candidates.sorted()) {
            if (found.size >= poly.keys.size) break
            if (evaluate(poly, cand).let { kotlin.math.abs(it) } < 1e-7 &&
                found.none { kotlin.math.abs(it - cand) < 1e-6 }
            ) {
                found += cand
                poly = deflate(poly, cand)
            }
        }
        // Newton probes for remaining real roots
        if (poly.keys.maxOrNull()?.let { it >= 1 } == true) {
            var x = -25.0
            while (x <= 25.0) {
                val r = newton(poly, x)
                if (r != null && found.none { kotlin.math.abs(it - r) < 1e-6 } &&
                    (poly.keys.maxOrNull() ?: 0) > 0
                ) {
                    // verify it is really a root of the CURRENT poly
                    if (kotlin.math.abs(evaluate(poly, r)) < 1e-6) {
                        found += r
                        poly = deflate(poly, r)
                        x = -25.0
                        continue
                    }
                }
                x += 0.5
            }
        }
        return found.distinctBy { Math.round(it * 1e6) / 1e6 }.sorted()
    }

    private fun evaluate(p: Map<Int, Double>, x: Double): Double =
        p.entries.sumOf { (d, c) -> c * Math.pow(x, d.toDouble()) }

    /** Synthetic division by (x - r); the deflated polynomial is returned,
     *  or the ORIGINAL poly when the remainder is too large (bad root). */
    private fun deflate(p: Map<Int, Double>, r: Double): Map<Int, Double> {
        val deg = p.keys.maxOrNull() ?: 0
        val out = mutableMapOf<Int, Double>()
        var carry = 0.0
        for (d in deg downTo 1) {
            carry = (p[d] ?: 0.0) + carry * r
            out[d - 1] = carry
        }
        if (kotlin.math.abs((p[0] ?: 0.0) + carry * r) > 1e-5) return p
        return trim(out)
    }

    private fun newton(p: Map<Int, Double>, seed: Double): Double? {
        var x = seed
        val dp = derivative(p)
        for (i in 0 until 80) {
            val f = evaluate(p, x)
            if (kotlin.math.abs(f) < 1e-10) return x
            val d = evaluate(dp, x)
            if (kotlin.math.abs(d) < 1e-14) return null
            val nx = x - f / d
            if (kotlin.math.abs(nx) > 1e9) return null
            if (kotlin.math.abs(nx - x) < 1e-12) return nx
            x = nx
        }
        return if (kotlin.math.abs(evaluate(p, x)) < 1e-7) x else null
    }

    private fun divisors(n: Long): List<Long> {
        if (n <= 0) return listOf(1L)
        val out = mutableListOf<Long>()
        var i = 1L
        while (i * i <= n) {
            if (n % i == 0L) {
                out += i
                if (i != n / i) out += n / i
            }
            i++
        }
        return out
    }

    // ---------------------------------------------------------------- format

    private fun formatRoots(roots: List<Double>): String =
        if (roots.isEmpty()) "none (no real roots)" else
            "[${roots.joinToString(", ") { FormulaEvaluator.format(it) }}]"

    /** Canonical polynomial text: `9x^2 - 2x + 1` (descending, + / - spacing). */
    internal fun format(p: Map<Int, Double>, v: String): String {
        val deg = p.keys.maxOrNull() ?: 0
        if (p.isEmpty()) return "0"
        val sb = StringBuilder()
        var first = true
        for (d in deg downTo 0) {
            val c = p[d] ?: continue
            if (kotlin.math.abs(c) < 1e-12) continue
            val neg = c < 0
            val mag = kotlin.math.abs(c)
            if (first) {
                if (neg) sb.append("-")
            } else {
                sb.append(if (neg) " - " else " + ")
            }
            val magText = if (d > 0 && isOne(mag)) "" else FormulaEvaluator.format(mag)
            sb.append(magText)
            when (d) {
                0 -> if (magText.isEmpty()) sb.append("1")
                1 -> sb.append(v)
                else -> sb.append(v).append("^").append(d)
            }
            first = false
        }
        return sb.toString().ifEmpty { "0" }
    }

    private fun isOne(x: Double): Boolean = kotlin.math.abs(x - 1.0) < 1e-12
}
