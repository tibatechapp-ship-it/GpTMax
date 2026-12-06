package com.tibatech.gptmax.core.science

import java.util.Locale
import kotlin.math.PI
import kotlin.math.E
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Deterministic arithmetic engine for the scientific reference — the tool
 * the model CALLS instead of hallucinating arithmetic. A recursive-descent
 * parser over a strictly sandboxed grammar: numbers, + - * / % ^, unary
 * +/-, parentheses, a fixed function table and fixed constants. NO string
 * interpolation, NO reflection, NO dynamic execution — a malformed or
 * hostile expression can only fail with an exception, never run anything.
 *
 * Accepts Unicode math punctuation used by the Arabic UI: × · as multiply,
 * ÷ as divide, − (U+2212) as minus, Arabic-Indic digits ٠-٩.
 *
 * Power is right-associative and binds TIGHTER than unary minus, matching
 * standard math convention: -2^2 = -4, 2^-3 = 0.125, 2^3^2 = 512.
 *
 * Pure Kotlin — JVM-testable; every function below is pinned in
 * [com.tibatech.gptmax.ScientificReferenceTests] against independently
 * verified values.
 */
object FormulaEvaluator {

    /** Evaluation error with a human-readable cause. */
    class EvalException(message: String) : IllegalArgumentException(message)

    // ------------------------------------------------------------------ API

    /** Evaluates [input] and returns the numeric result. Throws [EvalException]. */
    fun eval(input: String): Double = evalOrNull(input)
        ?: throw EvalException("cannot evaluate: $input")

    /**
     * Evaluates [input] or returns null when it is not a pure arithmetic
     * expression (used by solvers to probe candidate substrings).
     *
     * 2026-12-06 review: this entry point is PUBLIC with no length guard —
     * a 100k-char "((((…" input recursed the parser until a
     * StackOverflowError (an Error, NOT caught by the catch blocks below)
     * killed the calling thread. Bounded input length + bounded paren
     * nesting in [tokenize] keep the sandbox total; a StackOverflowError
     * catch remains as a last-resort defense.
     *
     * 2026-12-07 tool upgrade (compute): [vars] is the script executor's
     * variable scope — assignment results are visible to later lines.
     * Built-in constants ALWAYS win over a same-named variable (a script
     * can never shadow `pi`, `e`, `c`, …). Lookup order: function table,
     * then constants, then [vars]; anything else is an unknown symbol.
     */
    fun evalOrNull(input: String, vars: Map<String, Double> = emptyMap()): Double? {
        // 2026-12-06 review: bounded input — a 100k-char "((((…" would
        // recurse the parser to a StackOverflowError (an Error, NOT caught
        // by the catch blocks below). The length + paren-depth bounds keep
        // the sandbox total; the Error catch is a last-resort defense.
        if (input.length > MAX_INPUT_CHARS) return null
        return try {
            val tokens = tokenize(normalizeInput(input))
            val parser = Parser(tokens, vars)
            val value = parser.parseExpression()
            parser.expectEnd()
            if (value.isNaN() || value.isInfinite()) null else value
        } catch (_: EvalException) {
            null
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            null
        }
    }

    /**
     * Result presentation: integers stay integers, otherwise up to 10
     * significant digits with trailing zeros STRIPPED (Java %g keeps them,
     * unlike C); huge/small magnitudes use scientific notation.
     */
    fun format(x: Double): String = when {
        x.isNaN() -> "غير معرّف"
        x.isInfinite() -> if (x > 0) "∞" else "-∞"
        x == floor(x) && abs(x) < 1e15 -> x.toLong().toString()
        else -> {
            val g = String.format(Locale.US, "%.10g", x)
            if (g.contains('e') || g.contains('E')) g
            else if (g.contains('.')) g.trimEnd('0').trimEnd('.')
            else g
        }
    }

    // ------------------------------------------------------------ normalization

    /** Maps UI punctuation onto the ASCII grammar and folds Arabic digits. */
    internal fun normalizeInput(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            when (c) {
                '×', '·', '∙' -> sb.append('*')
                '÷' -> sb.append('/')
                '−', '–', '—' -> sb.append('-')
                in '٠'..'٩' -> sb.append(('0' + (c - '٠')))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    // ---------------------------------------------------------------- tokens

    private sealed class Tok {
        data class Num(val v: Double) : Tok()
        data class Id(val name: String) : Tok()
        data class Op(val ch: Char) : Tok()
        object LP : Tok()
        object RP : Tok()
        object Comma : Tok()
    }

    private fun tokenize(src: String): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = 0
        val n = src.length
        // 2026-12-06 review: nesting depth cap — every '(' costs ~6 parser
        // recursion frames, so unbounded parens = unbounded stack use.
        var depth = 0
        while (i < n) {
            val c = src[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || (c == '.' && i + 1 < n && src[i + 1].isDigit()) -> {
                    var j = i
                    while (j < n && (src[j].isDigit() || src[j] == '.')) j++
                    // scientific notation: 2e-3 / 1.5E+9 — 'e' must be
                    // followed by optional sign + digit to count as exponent
                    if (j < n && (src[j] == 'e' || src[j] == 'E')) {
                        var k = j + 1
                        if (k < n && (src[k] == '+' || src[k] == '-')) k++
                        if (k < n && src[k].isDigit()) {
                            while (k < n && src[k].isDigit()) k++
                            j = k
                        }
                    }
                    val text = src.substring(i, j)
                    val v = text.toDoubleOrNull()
                        ?: throw EvalException("bad number: $text")
                    out += Tok.Num(v)
                    i = j
                }
                c.isLetter() -> {
                    var j = i
                    while (j < n && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                    out += Tok.Id(src.substring(i, j).lowercase(Locale.US))
                    i = j
                }
                c == '(' -> {
                    if (++depth > MAX_PAREN_DEPTH) {
                        throw EvalException("expression nesting too deep (max $MAX_PAREN_DEPTH)")
                    }
                    out += Tok.LP; i++
                }
                c == ')' -> { depth--; out += Tok.RP; i++ }
                c == ',' -> { out += Tok.Comma; i++ }
                c in "+-*/%^!" -> { out += Tok.Op(c); i++ }
                else -> throw EvalException("unexpected character: $c")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- parser

    private class Parser(
        private val toks: List<Tok>,
        private val vars: Map<String, Double> = emptyMap(),
    ) {
        var pos = 0

        fun expectEnd() {
            if (pos != toks.size) throw EvalException("unexpected trailing input")
        }

        private fun peek(): Tok? = toks.getOrNull(pos)

        private fun next(): Tok = toks.elementAtOrElse(pos) { throw EvalException("unexpected end") }
            .also { pos++ }

        /** expression := term (('+'|'-') term)* — written as an if-chain:
         *  `is T if guard` (when-guards) is still experimental in 2.1. */
        fun parseExpression(): Double {
            var acc = parseTerm()
            while (true) {
                val t = peek()
                if (t is Tok.Op && (t.ch == '+' || t.ch == '-')) {
                    next()
                    val rhs = parseTerm()
                    acc = if (t.ch == '+') acc + rhs else acc - rhs
                } else {
                    return acc
                }
            }
        }

        /** term := unary (('*'|'/'|'%'|infix `mod`) unary)* with implicit
         *  multiplication — `mod` is accepted as a word operator too. */
        private fun parseTerm(): Double {
            var acc = parseUnary()
            while (true) {
                val t = peek()
                when {
                    t is Tok.Op && (t.ch == '*' || t.ch == '/' || t.ch == '%') -> {
                        next()
                        val rhs = parseUnary()
                        acc = when (t.ch) {
                            '*' -> acc * rhs
                            '/' -> if (rhs == 0.0) throw EvalException("division by zero") else acc / rhs
                            else -> {
                                if (rhs == 0.0) throw EvalException("modulo by zero")
                                acc - rhs * floor(acc / rhs)
                            }
                        }
                    }
                    t is Tok.Id && t.name == "mod" -> {
                        next()
                        val rhs = parseUnary()
                        if (rhs == 0.0) throw EvalException("modulo by zero")
                        acc -= rhs * floor(acc / rhs)
                    }
                    // implicit multiplication: 2(3+4), 3pi, (1+2)(3)
                    (t is Tok.Num || (t is Tok.Id && t.name != "mod") || t is Tok.LP) -> {
                        acc *= parseUnary()
                    }
                    else -> return acc
                }
            }
        }

        /** unary := ('-'|'+')* power — unary minus binds LOOSER than ^ . */
        private fun parseUnary(): Double {
            val t = peek()
            if (t is Tok.Op && (t.ch == '-' || t.ch == '+')) {
                next()
                val v = parseUnary()
                return if (t.ch == '-') -v else v
            }
            return parsePower()
        }

        /** power := atom postfix! ('^' unary)? — factorial is a postfix on
         *  the atom (5! = 120, (2+1)! = 6); '^' then applies right-assoc. */
        private fun parsePower(): Double {
            var base = parseAtom()
            while (peek() is Tok.Op && (peek() as Tok.Op).ch == '!') {
                next()
                base = factorialOrNull(base)
                    ?: throw EvalException("factorial needs a non-negative integer <= 170")
            }
            val t = peek()
            if (t is Tok.Op && t.ch == '^') {
                next()
                val exponent = parseUnary() // right-assoc; allows 2^-3
                return base.pow(exponent)
            }
            return base
        }

        private fun factorialOrNull(x: Double): Double? {
            if (x < 0 || x != floor(x) || x > 170) return null
            var acc = 1.0
            for (i in 2..x.toInt()) acc *= i
            return acc
        }

        /** atom := NUM | CONST | FUNC '(' args ')' | '(' expr ')' */
        private fun parseAtom(): Double {
            val t = next()
            return when (t) {
                is Tok.Num -> t.v
                is Tok.LP -> {
                    val v = parseExpression()
                    if (peek() !is Tok.RP) throw EvalException("missing closing parenthesis")
                    next()
                    v
                }
                is Tok.Id -> {
                    val fn = FUNCTIONS[t.name]
                    if (fn != null) {
                        if (peek() !is Tok.LP) throw EvalException("function ${t.name} needs parentheses")
                        next()
                        val args = mutableListOf(parseExpression())
                        while (peek() is Tok.Comma) {
                            next()
                            args += parseExpression()
                        }
                        if (peek() !is Tok.RP) throw EvalException("missing closing parenthesis")
                        next()
                        fn(args) ?: throw EvalException("bad arguments for ${t.name}")
                    } else {
                        CONSTANTS[t.name] ?: vars[t.name]
                            ?: throw EvalException("unknown symbol: ${t.name}")
                    }
                }
                else -> throw EvalException("unexpected token")
            }
        }
    }

    // ------------------------------------------------------------- functions

    private fun one(f: (Double) -> Double?): (List<Double>) -> Double? =
        { a -> if (a.size == 1) f(a[0]) else null }

    /** sin/cos/tan in DEGREES (sind/cosd/tand) for school-physics queries. */
    private fun deg(x: Double) = x * PI / 180.0

    private fun factorial(x: Double): Double? {
        if (x < 0 || x != floor(x)) return null
        if (x > 170) return null
        var acc = 1.0
        for (i in 2..x.toInt()) acc *= i
        return acc
    }

    private fun gcd(a: Double, b: Double): Double? {
        if (a <= 0 || b <= 0 || a != floor(a) || b != floor(b)) return null
        var x = a.toLong(); var y = b.toLong()
        while (y != 0L) { val r = x % y; x = y; y = r }
        return x.toDouble()
    }

    private val FUNCTIONS: Map<String, (List<Double>) -> Double?> = mapOf(
        "sqrt" to one(::sqrt),
        "cbrt" to one(::cbrt),
        "abs" to one(::abs),
        "ln" to one(::ln),
        "log" to one(::log10),
        "log10" to one(::log10),
        "log2" to one(::log2),
        "exp" to one(::exp),
        "sin" to one(::sin),
        "cos" to one(::cos),
        "tan" to one(::tan),
        "asin" to one(::asin),
        "acos" to one(::acos),
        "atan" to one(::atan),
        "sinh" to one { sinh(it) },
        "cosh" to one { cosh(it) },
        "tanh" to one { tanh(it) },
        "floor" to one(::floor),
        "ceil" to one(::ceil),
        "round" to one(::round),
        "sign" to one { kotlin.math.sign(it) },
        "sind" to one { sin(deg(it)) },
        "cosd" to one { cos(deg(it)) },
        "tand" to one { tan(deg(it)) },
        "asind" to one { asin(it) * 180.0 / PI },
        "acosd" to one { acos(it) * 180.0 / PI },
        "atand" to one { atan(it) * 180.0 / PI },
        "fact" to one(::factorial),
        "factorial" to one(::factorial),
        "gcd" to { a -> if (a.size == 2) gcd(a[0], a[1]) else null },
        "lcm" to { a ->
            if (a.size == 2) gcd(a[0], a[1])?.let { a[0] * a[1] / it } else null
        },
        "root" to { a ->
            if (a.size == 2 && a[1] != 0.0) {
                val k = a[1]
                if (a[0] < 0 && k % 2 == 1.0) -(-a[0]).pow(1.0 / k)
                else a[0].pow(1.0 / k)
            } else null
        },
        "pow" to { a -> if (a.size == 2) a[0].pow(a[1]) else null },
        "min" to { a -> if (a.size >= 2) a.min() else null },
        "max" to { a -> if (a.size >= 2) a.max() else null },
        "mod" to { a ->
            if (a.size == 2 && a[1] != 0.0) a[0] - a[1] * floor(a[0] / a[1]) else null
        },
        "ncr" to { a ->
            if (a.size == 2) {
                val n = a[0]; val r = a[1]
                if (n == floor(n) && r == floor(r) && n >= 0 && r >= 0 && r <= n) {
                    factorial(n)?.let { fn ->
                        factorial(r)?.let { fr ->
                            factorial(n - r)?.let { fnr -> fn / (fr * fnr) }
                        }
                    }
                } else null
            } else null
        },
        "npr" to { a ->
            if (a.size == 2) {
                val n = a[0]; val r = a[1]
                if (n == floor(n) && r == floor(r) && n >= 0 && r >= 0 && r <= n) {
                    factorial(n)?.let { fn ->
                        factorial(n - r)?.let { fn / it }
                    }
                } else null
            } else null
        },
    )

    /** Fixed constants — the only symbols an expression may reference. */
    val CONSTANTS: Map<String, Double> = mapOf(
        "pi" to PI,
        "e" to E,
        "phi" to (1.0 + sqrt(5.0)) / 2.0,
        // physics/chemistry constants (SI) — same values as the references
        "c" to PHYS_C,
        "g" to PHYS_G,
        "h" to 6.62607015e-34,
        "kb" to 1.380649e-23,
        "na" to 6.02214076e23,
        "r_gas" to 8.314462618,
        "f_faraday" to 96485.33212,
        "e0" to 8.8541878128e-12,
    )

    // SI speed of light and gravity, shared with PhysicsReference.
    const val PHYS_C = 299_792_458.0
    const val PHYS_G = 9.80665

    /**
     * Sandbox bounds (2026-12-06 review): a longer input or deeper nesting
     * is simply "not an expression" — null, never a stack overflow.
     */
    const val MAX_INPUT_CHARS = 1000
    const val MAX_PAREN_DEPTH = 64
}
