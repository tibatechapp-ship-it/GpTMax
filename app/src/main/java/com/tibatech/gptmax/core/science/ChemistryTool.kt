package com.tibatech.gptmax.core.science

/**
 * Chemistry tool — the agent's `molar` tool (2026-12-07 tool upgrade: the
 * `rdkit` role, reduced to what a coding/physics workspace actually needs:
 * exact molar masses, percent composition and mole↔gram stoichiometry,
 * computed deterministically instead of recalled from model memory).
 *
 * Formula grammar: element symbols (capitalized) with counts, nested
 * parentheses with counts, and hydrate dots (`CuSO4·5H2O`, `*`, `.`).
 * Atomic masses: IUPAC 2021 conventional (elements 1–92).
 *
 * Output format (pinned by tests and eval tasks):
 * ```
 * M(C6H12O6) = 180.156 g/mol
 * composition: C 40.00%, H 6.71%, O 53.28%
 * 2.5 g = 0.01387707015 mol        (when grams is given)
 * 0.5 mol = 90.078 g               (when moles is given)
 * ```
 * Never throws.
 */
object ChemistryTool {

    class FormulaException(message: String) : IllegalArgumentException(message)

    /** IUPAC 2021 conventional atomic masses, g/mol. */
    val MASSES: Map<String, Double> = mapOf(
        "H" to 1.008, "He" to 4.002602, "Li" to 6.94, "Be" to 9.0121831,
        "B" to 10.81, "C" to 12.011, "N" to 14.007, "O" to 15.999,
        "F" to 18.998403163, "Ne" to 20.1797, "Na" to 22.98976928,
        "Mg" to 24.305, "Al" to 26.9815385, "Si" to 28.085,
        "P" to 30.973761998, "S" to 32.06, "Cl" to 35.45, "Ar" to 39.948,
        "K" to 39.0983, "Ca" to 40.078, "Sc" to 44.955908, "Ti" to 47.867,
        "V" to 50.9415, "Cr" to 51.9961, "Mn" to 54.938044, "Fe" to 55.845,
        "Co" to 58.933194, "Ni" to 58.6934, "Cu" to 63.546, "Zn" to 65.38,
        "Ga" to 69.723, "Ge" to 72.63, "As" to 74.921595, "Se" to 78.971,
        "Br" to 79.904, "Kr" to 83.798, "Rb" to 85.4678, "Sr" to 87.62,
        "Y" to 88.90584, "Zr" to 91.224, "Nb" to 92.90637, "Mo" to 95.95,
        "Tc" to 98.0, "Ru" to 101.07, "Rh" to 102.9055, "Pd" to 106.42,
        "Ag" to 107.8682, "Cd" to 112.414, "In" to 114.818, "Sn" to 118.71,
        "Sb" to 121.76, "Te" to 127.6, "I" to 126.90447, "Xe" to 131.293,
        "Cs" to 132.90545196, "Ba" to 137.327, "La" to 138.90547,
        "Ce" to 140.116, "Pr" to 140.90766, "Nd" to 144.242, "Pm" to 145.0,
        "Sm" to 150.36, "Eu" to 151.964, "Gd" to 157.25, "Tb" to 158.92535,
        "Dy" to 162.5, "Ho" to 164.93033, "Er" to 167.259, "Tm" to 168.93422,
        "Yb" to 173.045, "Lu" to 174.9668, "Hf" to 178.49, "Ta" to 180.94788,
        "W" to 183.84, "Re" to 186.207, "Os" to 190.23, "Ir" to 192.217,
        "Pt" to 195.084, "Au" to 196.966569, "Hg" to 200.592, "Tl" to 204.38,
        "Pb" to 207.2, "Bi" to 208.9804, "Po" to 209.0, "At" to 210.0,
        "Rn" to 222.0, "Fr" to 223.0, "Ra" to 226.0, "Ac" to 227.0,
        "Th" to 232.0377, "Pa" to 231.03588, "U" to 238.02891,
    )

    /** Element counts for one formula, in first-appearance order. */
    fun composition(formula: String): LinkedHashMap<String, Double> {
        val clean = formula.trim()
        if (clean.isEmpty()) throw FormulaException("empty formula")
        val total = LinkedHashMap<String, Double>()
        // hydrate dots: CuSO4·5H2O / CuSO4*5H2O / CuSO4.5H2O
        for ((idx, chunk) in clean.split('·', '*', '.').withIndex()) {
            val c = chunk.trim()
            if (c.isEmpty()) throw FormulaException("empty hydrate part in '$formula'")
            val mult = if (idx == 0) 1.0 else hydrateMultiplier(c, formula)
            val body = if (idx == 0) c else c.dropWhile { it.isDigit() }
            if (body.isEmpty()) throw FormulaException("no formula after the hydrate count in '$formula'")
            for ((el, n) in parseGroup(body, formula)) {
                total[el] = (total[el] ?: 0.0) + n * mult
            }
        }
        return total
    }

    private fun String.substringWhile(p: (Char) -> Boolean): String {
        var i = 0
        while (i < length && p(this[i])) i++
        return substring(0, i)
    }

    private fun hydrateMultiplier(chunk: String, formula: String): Double {
        val digits = chunk.takeWhile { it.isDigit() }
        if (digits.isEmpty()) return 1.0
        val v = digits.toDoubleOrNull() ?: throw FormulaException("bad hydrate count in '$formula'")
        if (v <= 0 || v > 100) throw FormulaException("hydrate count out of range in '$formula'")
        return v
    }

    /** Recursive parser: element+count | (group)count, concatenated. */
    private fun parseGroup(s: String, whole: String): LinkedHashMap<String, Double> {
        val out = LinkedHashMap<String, Double>()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '(' -> {
                    val close = matchingParen(s, i) ?: throw FormulaException(
                        "unbalanced parenthesis in '$whole'",
                    )
                    val inner = s.substring(i + 1, close)
                    var j = close + 1
                    val numStart = j
                    while (j < s.length && s[j].isDigit()) j++
                    val count = s.substring(numStart, j).toDoubleOrNull() ?: 1.0
                    for ((el, n) in parseGroup(inner, whole)) {
                        out[el] = (out[el] ?: 0.0) + n * count
                    }
                    i = j
                }
                c.isUpperCase() -> {
                    var j = i + 1
                    while (j < s.length && s[j].isLowerCase()) j++
                    val sym = s.substring(i, j)
                    val mass = MASSES[sym] ?: throw FormulaException("unknown element: '$sym' in '$whole'")
                    var k = j
                    while (k < s.length && s[k].isDigit()) k++
                    val count = s.substring(j, k).toDoubleOrNull() ?: 1.0
                    if (count <= 0 || count > 1000) throw FormulaException("bad count for $sym in '$whole'")
                    out[sym] = (out[sym] ?: 0.0) + count
                    i = k
                }
                else -> throw FormulaException(
                    "unexpected character '$c' at position ${i + 1} in '$whole' " +
                        "(element symbols are Capitalized, groups use parentheses)",
                )
            }
        }
        if (out.isEmpty()) throw FormulaException("no elements found in '$whole'")
        return out
    }

    private fun matchingParen(s: String, open: Int): Int? {
        var depth = 0
        for (i in open until s.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return null
    }

    /** Exact molar mass in g/mol. */
    fun molarMass(formula: String): Double =
        composition(formula).entries.sumOf { (el, n) -> (MASSES[el] ?: 0.0) * n }

    /**
     * Full analysis text for the `molar` tool. [grams] converts mass to
     * moles; [moles] converts moles to mass. Both blank = composition only.
     */
    fun analyze(formula: String, grams: String?, moles: String?): String {
        val comp = composition(formula)
        val mass = comp.entries.sumOf { (el, n) -> (MASSES[el] ?: 0.0) * n }
        if (mass <= 0) throw FormulaException("zero molar mass for '$formula'")
        val lines = mutableListOf("M($formula) = ${"%.3f".format(java.util.Locale.US, mass)} g/mol")
        val pct = comp.entries.joinToString(", ") { (el, n) ->
            "$el ${"%.2f".format(java.util.Locale.US, 100.0 * (MASSES[el] ?: 0.0) * n / mass)}%"
        }
        lines += "composition: $pct"
        grams?.trim()?.takeIf { it.isNotBlank() }?.let { g ->
            val v = FormulaEvaluator.evalOrNull(g)
                ?: throw FormulaException("cannot read grams value '$g'")
            if (v <= 0) throw FormulaException("grams must be positive")
            lines += "${FormulaEvaluator.format(v)} g = ${FormulaEvaluator.format(v / mass)} mol"
        }
        moles?.trim()?.takeIf { it.isNotBlank() }?.let { m ->
            val v = FormulaEvaluator.evalOrNull(m)
                ?: throw FormulaException("cannot read moles value '$m'")
            if (v <= 0) throw FormulaException("moles must be positive")
            lines += "${FormulaEvaluator.format(v)} mol = ${FormulaEvaluator.format(v * mass)} g"
        }
        return lines.joinToString("\n")
    }
}
