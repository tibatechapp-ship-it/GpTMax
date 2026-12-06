package com.tibatech.gptmax.core.science

/**
 * Unit engine — the agent's `convert` tool (2026-12-07 tool upgrade: the
 * `pint` role). Deterministic, offline, zero dependencies: SI base units +
 * derived units + prefix composition + compound units (`km/h`, `g/mol`),
 * with dimensional analysis that REFUSES cross-dimension conversions.
 *
 * Supported shapes: `72 km/h to m/s`, `5 kg -> lb`, `100 °c to f`,
 * `2.5 kwh to mj`. Temperature converts through exact offsets; everything
 * else converts through SI factors and requires IDENTICAL dimension
 * vectors — a mismatch is a hard error, never a guess.
 *
 * SI case convention (matters for prefixes): lowercase m = milli, capital
 * M = mega. The parser is case-sensitive first (`MPa` = megapascal,
 * `mW` = milliwatt, `MW` = megawatt) with a lowercase fallback for the
 * unambiguous everyday tokens (`km`, `mm`, `kg`, `ml`, `kpa`, …). Full
 * lowercase names (`megawatt`, `milliamp`) always work and are the
 * unambiguous path.
 *
 * Output format (pinned by tests and eval tasks):
 * `<value> <from> = <result> <to>` — e.g. `72 km/h = 20 m/s`.
 * Never throws.
 */
object UnitEngine {

    class ConversionException(message: String) : IllegalArgumentException(message)

    /**
     * Dimension vector over the SI bases: length, mass, time, current,
     * temperature, amount, luminous intensity.
     */
    private fun dims(vararg v: Int): IntArray {
        val a = IntArray(7)
        for (i in v.indices) a[i] = v[i]
        return a
    }

    private data class U(val factor: Double, val dims: IntArray)

    private const val L = 0
    private const val M = 1
    private const val T = 2
    private const val I = 3

    private fun u(factor: Double, vararg d: Int) = U(factor, dims(*d))

    /**
     * Single-token units (prefixes compose on top; `/` composes sideways).
     * Case-sensitive canonical keys; a lowercase alias map follows.
     */
    private val UNITS: Map<String, U> = buildMap {
        // length — m base
        put("m", u(1.0, 1))
        put("in", u(0.0254, 1)); put("inch", u(0.0254, 1)); put("inches", u(0.0254, 1))
        put("ft", u(0.3048, 1)); put("foot", u(0.3048, 1)); put("feet", u(0.3048, 1))
        put("yd", u(0.9144, 1)); put("yard", u(0.9144, 1))
        put("mi", u(1609.344, 1)); put("mile", u(1609.344, 1)); put("miles", u(1609.344, 1))
        put("nmi", u(1852.0, 1))
        put("au", u(1.495978707e11, 1))
        put("ly", u(9.4607304725808e15, 1))
        put("angstrom", u(1e-10, 1))
        // mass — kg base (g carries the 1e-3 factor so kg = k·g)
        put("g", u(1e-3, 0, 1))
        put("kg", u(1.0, 0, 1))
        put("lb", u(0.45359237, 0, 1)); put("pound", u(0.45359237, 0, 1))
        put("oz", u(0.028349523125, 0, 1)); put("ounce", u(0.028349523125, 0, 1))
        put("st", u(6.35029318, 0, 1))
        put("t", u(1000.0, 0, 1)); put("tonne", u(1000.0, 0, 1))
        put("ton", u(907.18474, 0, 1))
        put("u", u(1.66053906660e-27, 0, 1)); put("amu", u(1.66053906660e-27, 0, 1))
        // time — s base
        put("s", u(1.0, 0, 0, 1))
        put("min", u(60.0, 0, 0, 1))
        put("h", u(3600.0, 0, 0, 1)); put("hr", u(3600.0, 0, 0, 1)); put("hour", u(3600.0, 0, 0, 1))
        put("day", u(86400.0, 0, 0, 1))
        put("week", u(604800.0, 0, 0, 1))
        put("year", u(31557600.0, 0, 0, 1))
        // current — A base
        put("A", u(1.0, 0, 0, 0, 1))
        // amount — mol base
        put("mol", u(1.0, 0, 0, 0, 0, 1))
        // luminous — cd base
        put("cd", u(1.0, 0, 0, 0, 0, 0, 1))
        // frequency
        put("Hz", u(1.0, 0, 0, -1))
        put("hertz", u(1.0, 0, 0, -1))
        put("rpm", u(1.0 / 60.0, 0, 0, -1))
        // force
        put("N", u(1.0, 1, 1, -2)); put("newton", u(1.0, 1, 1, -2))
        put("lbf", u(4.4482216152605, 1, 1, -2))
        put("kgf", u(9.80665, 1, 1, -2))
        put("dyn", u(1e-5, 1, 1, -2))
        // pressure
        put("Pa", u(1.0, -1, 1, -2)); put("pascal", u(1.0, -1, 1, -2))
        put("bar", u(1e5, -1, 1, -2))
        put("atm", u(101325.0, -1, 1, -2))
        put("mmHg", u(133.322387415, -1, 1, -2))
        put("torr", u(133.32236842105263, -1, 1, -2))
        put("psi", u(6894.757293168361, -1, 1, -2))
        // energy
        put("J", u(1.0, 2, 1, -2)); put("joule", u(1.0, 2, 1, -2))
        put("cal", u(4.184, 2, 1, -2))
        put("Wh", u(3600.0, 2, 1, -2))
        put("eV", u(1.602176634e-19, 2, 1, -2)); put("ev", u(1.602176634e-19, 2, 1, -2))
        put("BTU", u(1055.05585262, 2, 1, -2))
        // power
        put("W", u(1.0, 2, 1, -3)); put("watt", u(1.0, 2, 1, -3))
        put("hp", u(745.6998715822702, 2, 1, -3))
        // electrical
        put("V", u(1.0, 2, 1, -3, -1)); put("volt", u(1.0, 2, 1, -3, -1))
        put("ohm", u(1.0, 2, 1, -3, -2))
        put("farad", u(1.0, -2, -1, 4, 2))
        put("coulomb", u(1.0, 0, 0, 1, 1))
        // volume / area (composed via exponents too)
        put("L", u(1e-3, 3)); put("l", u(1e-3, 3))
        put("liter", u(1e-3, 3)); put("litre", u(1e-3, 3))
        put("gal", u(3.785411784e-3, 3))
        put("qt", u(9.46352946e-4, 3))
        put("pt", u(4.73176473e-4, 3))
        put("floz", u(2.95735295625e-5, 3))
        put("cup", u(2.365882365e-4, 3))
        put("tbsp", u(1.478676478125e-5, 3))
        put("tsp", u(4.92892159375e-6, 3))
        put("m3", u(1.0, 3))
        put("m2", u(1.0, 2))
        put("ha", u(1e4, 2))
        put("acre", u(4046.8564224, 2))
        // speed single tokens (mi/h etc. compose anyway)
        put("mph", u(0.44704, 1, 0, -1))
        put("knot", u(1852.0 / 3600.0, 1, 0, -1))
        put("kt", u(1852.0 / 3600.0, 1, 0, -1))
    }

    /**
     * Aliases applied when the SI-correct spelling failed: the lowercase
     * disambiguations (convention: pressure/frequency written lowercase
     * almost always mean mega) plus full unit names. Ambiguous tokens
     * (`mw`, `mv`, `ma`) are deliberately NOT aliased — the model must
     * write the SI case (`mW` milli, `MW` mega) or the full name.
     */
    private val LOWER_ALIASES: Map<String, String> = mapOf(
        "mpa" to "MPa", "mhz" to "MHz", "mj" to "MJ",
        // single-letter energy/power/voltage symbols are not SI prefixes —
        // safe to accept lowercase (unlike a/f/p which are prefixes)
        "j" to "J", "w" to "W", "v" to "V",
        "megawatt" to "MW", "milliwatt" to "mW", "kilowatt" to "kW",
        "megahertz" to "MHz", "kilohertz" to "kHz",
        "milliamp" to "mA", "millivolt" to "mV", "kilovolt" to "kV",
        "kilonewton" to "kN", "kilonewtons" to "kN",
        "mole" to "mol", "moles" to "mol",
        "celsius" to "c", "fahrenheit" to "f", "kelvin" to "k",
    )

    /**
     * SI prefixes, case-sensitive. Composition: prefix + a base/derived
     * unit token (`k`+`Pa` = kilopascal). `da`/`µ`/`u` handled explicitly.
     */
    private val PREFIXES: List<Pair<String, Double>> = listOf(
        "Y" to 1e24, "Z" to 1e21, "E" to 1e18, "P" to 1e15,
        "T" to 1e12, "G" to 1e9, "M" to 1e6,
        "k" to 1e3, "h" to 1e2, "da" to 1e1,
        "d" to 1e-1, "c" to 1e-2, "m" to 1e-3,
        "µ" to 1e-6, "u" to 1e-6, "n" to 1e-9, "p" to 1e-12,
        "f" to 1e-15, "a" to 1e-18, "z" to 1e-21, "y" to 1e-24,
    )

    /** Compound aliases resolved BEFORE prefix/table lookup. */

    private val TEMP_UNITS = setOf("c", "f", "k", "r", "°c", "°f", "°k", "°r")

    /**
     * Converts [input] ("72 km/h to m/s") and returns the formatted
     * one-line result, or a deterministic error string. Never throws.
     */
    fun convert(input: String): String = runCatching { convertStrict(input) }
        .getOrElse { e -> "convert failed: ${e.message ?: "invalid quantity"}" }

    private fun convertStrict(input: String): String {
        val cleaned = FormulaEvaluator.normalizeInput(input.trim())
        if (cleaned.isEmpty()) throw ConversionException("empty quantity")
        val parts = cleaned.split(TO_SPLIT)
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw ConversionException("expected '<value> <unit> to <unit>' (e.g. \"72 km/h to m/s\")")
        }
        val left = parts[0].trim()
        val toUnit = parts[1].trim()

        // value + source unit: "72 km/h" (strict: one space; tolerant:
        // no-space fallthrough for "72km/h").
        val sp = left.indexOf(' ')
        val (valueText, fromUnit) = if (sp > 0) {
            left.substring(0, sp).trim() to left.substring(sp + 1).trim()
        } else {
            val m = NUMBER_PREFIX.find(left) ?: throw ConversionException(
                "expected '<value> <unit>' (e.g. \"5 kg\")",
            )
            m.groupValues[1] to m.groupValues[2]
        }
        val value = FormulaEvaluator.evalOrNull(valueText)
            ?: throw ConversionException("cannot read the value '$valueText'")

        val fromT = normalizeTemp(fromUnit)
        val toT = normalizeTemp(toUnit)
        return if (fromT != null && toT != null) {
            val res = convertTemperature(value, fromT, toT)
            "${FormulaEvaluator.format(value)} ${label(fromUnit)} = " +
                "${FormulaEvaluator.format(res)} ${label(toUnit)}"
        } else if (fromT != null || toT != null) {
            throw ConversionException("temperature converts only to temperature (c, f, k, r)")
        } else {
            val from = parseUnit(fromUnit)
            val to = parseUnit(toUnit)
            if (!from.dims.contentEquals(to.dims)) {
                throw ConversionException(
                    "dimension mismatch: ${dimName(from.dims)} cannot convert to ${dimName(to.dims)}",
                )
            }
            val res = value * from.factor / to.factor
            "${FormulaEvaluator.format(value)} ${label(fromUnit)} = " +
                "${FormulaEvaluator.format(res)} ${label(toUnit)}"
        }
    }

    private val TO_SPLIT = Regex("\\s+(?:to|->|→)\\s+")
    private val NUMBER_PREFIX = Regex("^(-?[0-9.eE+\\-*/^()]+)\\s*([^0-9\\s].*)$")

    private fun label(raw: String): String = raw.trim()

    // ------------------------------------------------------------ temperature

    private fun normalizeTemp(raw: String): String? {
        val t = raw.trim().lowercase()
        return TEMP_UNITS.firstOrNull { it == t || it.trimStart('°') == t }
    }

    private fun toKelvin(v: Double, unit: String): Double = when (unit.trimStart('°')) {
        "k" -> v
        "c" -> v + 273.15
        "f" -> (v + 459.67) * 5.0 / 9.0
        "r" -> v * 5.0 / 9.0
        else -> throw ConversionException("unknown temperature unit: $unit")
    }

    private fun fromKelvin(k: Double, unit: String): Double = when (unit.trimStart('°')) {
        "k" -> k
        "c" -> k - 273.15
        "f" -> k * 9.0 / 5.0 - 459.67
        "r" -> k * 9.0 / 5.0
        else -> throw ConversionException("unknown temperature unit: $unit")
    }

    private fun convertTemperature(v: Double, from: String, to: String): Double =
        fromKelvin(toKelvin(v, from), to)

    // ------------------------------------------------------------ unit parse

    /** Parses one unit token (possibly compound `km/h`, `m^2`) to (factor, dims). */
    private fun parseUnit(raw: String): U {
        val token = raw.trim()
        if (token.isEmpty()) throw ConversionException("empty unit")
        parseSingleChain(token)?.let { return it }
        // alias (full names, lowercase disambiguation), then plain lowercase
        LOWER_ALIASES[token.lowercase()]?.let { a ->
            parseSingleChain(a)?.let { return it }
        }
        val lower = token.lowercase()
        if (lower != token) parseSingleChain(lower)?.let { return it }
        throw ConversionException("unknown unit: $raw")
    }

    /** `a/b` composition with optional `^n` exponents per part. */
    private fun parseSingleChain(token: String): U? {
        val parts = token.split('/')
        if (parts.size > 2) throw ConversionException("too many '/' in unit: $token")
        val top = parsePart(parts[0], 1) ?: return null
        return if (parts.size == 2) {
            val bot = parsePart(parts[1], 1) ?: return null
            U(top.factor / bot.factor, IntArray(7) { top.dims[it] - bot.dims[it] })
        } else top
    }

    /** One part: optional SI prefix + base token + optional `^n` exponent. */
    private fun parsePart(raw: String, extraExp: Int): U? {
        var t = raw.trim()
        if (t.isEmpty()) return null
        var exp = extraExp
        val m = Regex("^(.*?)(?:\\^)?([0-9]+)$").find(t)
        if (m != null && m.groupValues[1].isNotBlank()) {
            t = m.groupValues[1]
            exp = extraExp * m.groupValues[2].toInt()
        }
        val base = tableOrPrefixed(t) ?: return null
        return if (exp == 1) base else U(
            Math.pow(base.factor, exp.toDouble()),
            IntArray(7) { base.dims[it] * exp },
        )
    }

    private fun tableOrPrefixed(t: String): U? {
        UNITS[t]?.let { return it }
        // case-sensitive prefix composition (longest prefix symbol first)
        for ((sym, f) in PREFIXES.sortedByDescending { it.first.length }) {
            if (t.startsWith(sym) && t.length > sym.length) {
                val base = t.substring(sym.length)
                UNITS[base]?.let { return U(it.factor * f, it.dims) }
                // k and g are ALWAYS lowercase in SI — a lowercase typed base
                // still means kilo/giga + the Capitalized derived unit
                // ("kpa" -> k+Pa, "kj" -> k+J, "khz" -> k+Hz, "gpa" -> GPa)
                if (sym == "k" || sym == "g") {
                    val cap = base.replaceFirstChar { it.uppercaseChar() }
                    UNITS[cap]?.let { return U(it.factor * f, it.dims) }
                }
            }
        }
        return null
    }

    /** Human name of a dimension vector for the mismatch error. */
    private fun dimName(d: IntArray): String {
        val names = listOf("length", "mass", "time", "current", "temperature", "amount", "luminous")
        val active = d.withIndex().filter { it.value != 0 }
        if (active.isEmpty()) return "a dimensionless quantity"
        if (active.size == 1 && active[0].value == 1) return active[0].let { names[it.index] }
        return "a compound unit ${d.joinToString(",", "[", "]")}"
    }
}
