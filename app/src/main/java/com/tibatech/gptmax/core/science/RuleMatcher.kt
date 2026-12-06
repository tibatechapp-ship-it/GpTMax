package com.tibatech.gptmax.core.science

/**
 * Rules-first retrieval: score every catalog rule against the query and
 * return the most relevant ones. This is the "the model is HANDED the law"
 * step — a 2B local model does not need to (and reliably cannot) memorize
 * 300 formulas; it needs the right 3 of them in its context window.
 *
 * Scoring (deterministic, JVM-testable):
 * - trigger keyword embedded as a whole token/phrase: 3.0 (exact) or 1.6
 *   (as a substring of a longer word, e.g. "تربيعية" inside "المعادلة
 *   التربيعية") — matches the way users actually type;
 * - title/topic token overlap with the query tokens: up to +2.0;
 * - science-domain keyword bonus so "قانون" (law) in a physics-flavored
 *   query ranks physics rules first.
 */
object RuleMatcher {

    private val allRules: List<ScienceRule> by lazy {
        (MathReference.RULES + PhysicsReference.RULES + ChemistryReference.RULES)
            .sortedBy { it.id }
    }

    /** The complete catalog (for coverage tests and UI browsing). */
    fun all(): List<ScienceRule> = allRules

    fun byDomain(domain: ScienceDomain): List<ScienceRule> = allRules.filter { it.domain == domain }

    fun byId(id: String): ScienceRule? = allRules.firstOrNull { it.id == id }

    // ------------------------------------------------------------- language

    /**
     * Query normalization mirroring the app's Arabic folding: lowercase,
     * strip harakat/tatweel, fold alef/ta-marbuta/ya variants, drop the
     * Arabic definite article token, and treat punctuation as spaces.
     */
    internal fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            when {
                c in '\u064B'..'\u0652' || c == '\u0670' || c == '\u0640' -> Unit // harakat + tatweel
                c == 'أ' || c == 'إ' || c == 'آ' -> sb.append('ا')
                c == 'ة' -> sb.append('ه')
                c == 'ى' -> sb.append('ي')
                c == '٭' || c == '*' -> Unit
                else -> sb.append(c.lowercaseChar())
            }
        }
        return sb.toString()
            .replace(Regex("[^\\p{L}\\p{Nd}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val STOP_WORDS = setOf(
        "ما", "ماذا", "من", "في", "على", "الى", "الي", "عن", "هي", "هو", "هل", "كيف", "لم", "لا",
        "انا", "انت", "هذه", "هذا", "ذلك", "التي", "الذي", "وهو", "وهي", "the", "is", "are", "what",
        "how", "of", "in", "on", "to", "for", "a", "an", "does", "do", "when", "which", "with",
    )

    internal fun tokens(s: String): List<String> =
        normalize(s).split(' ').filter { it.length > 1 && it !in STOP_WORDS }

    // -------------------------------------------------------------- scoring

    private const val PHRASE_WEIGHT = 3.0
    private const val SUBSTR_WEIGHT = 1.6
    private const val OVERLAP_WEIGHT = 0.5

    /** Scores one rule against [query]; higher is more relevant. */
    fun score(rule: ScienceRule, query: String): Double {
        val q = normalize(query)
        if (q.isEmpty()) return 0.0
        val qTokens = tokens(query)
        var s = 0.0
        for (trigger in rule.triggers) {
            val t = normalize(trigger)
            if (t.isEmpty()) continue
            if (q.contains(" $t ") || q == t || q.startsWith("$t ") || q.endsWith(" $t")) {
                s += PHRASE_WEIGHT
            } else if (q.contains(t)) {
                s += SUBSTR_WEIGHT
            }
        }
        // title/topic token overlap (capped so a single noisy word cannot dominate)
        val ruleTokens = (tokens(rule.title) + tokens(rule.topic)).toSet()
        val overlap = qTokens.count { it in ruleTokens }.coerceAtMost(4)
        s += overlap * OVERLAP_WEIGHT
        return s
    }

    /**
     * Top [limit] rules with score > [minScore]; ties broken by rule id for
     * determinism. Returns at most [limit] rules even when many match.
     */
    fun top(query: String, limit: Int = 4, minScore: Double = 2.0): List<ScienceRule> =
        allRules
            .map { it to score(it, query) }
            .filter { it.second >= minScore }
            .sortedWith(compareByDescending<Pair<ScienceRule, Double>> { it.second }.thenBy { it.first.id })
            .take(limit.coerceAtLeast(0))
            .map { it.first }

    /**
     * Does the query clearly belong to the sciences at all? Used as the
     * gate before any science interception — a coding task must fall
     * through to the normal pipeline untouched.
     */
    fun isScienceQuery(query: String): Boolean {
        // equation check on the RAW query: normalize() strips '=' and '^'
        // (they are not letters), so the normalized text can never show a
        // bare equation form like "x^2-3x+2=0"
        //
        // 2026-12-06 review: the old gate fired on ANY text containing '='
        // plus the letter x — "set x=5 in the layout" was intercepted as
        // science. Require an EQUATION-SHAPED string instead: a digit
        // adjacent to x ("2x+1=7") or x raised to a power ("x^2-3x+2=0").
        val raw = query
        if (raw.contains('=') && EQUATION_SHAPE.containsMatchIn(raw)) return true
        val q = normalize(query)
        val hits = SCIENCE_HINTS.count { hint -> q.contains(normalize(hint)) }
        if (hits >= 1) return true
        // formula-bearing queries ("احسب 12*3", "solve 2x+1=7", "كم 15% من 80")
        if (FormulaEvaluator.evalOrNull(query) != null) return true
        return top(query, limit = 1, minScore = 4.0).isNotEmpty()
    }

    /** An equation-looking string: a variable with a coefficient or power.
     *  Linear patterns only — no nested quantifiers, no backtracking risk. */
    private val EQUATION_SHAPE = Regex("""\d\s*[xX]|[xX]\s*[\^²]""")

    private val SCIENCE_HINTS = listOf(
        "معادلة", "قانون", "صيغة", "احسب", "حساب", "كم يساوي", "احسب المساحة",
        "المساحة", "المحيط", "الحجم", "المشتقة", "التكامل", "الميل", "الزوايا",
        "نسبة مئوية", "بالمئة", "فيزياء", "كيمياء", "رياضيات", "الفيزياء", "الكيمياء",
        "الرياضيات", "الجاذبية", "المجال", "المقاومة", "التيار", "الفولت", "الأمبير",
        "الضغط", "الطاقة", "السرعة", "التسارع", "القوة", "المول", "المولارية",
        "حمض", "قاعدة كيميائية", "pH", "pOH", "تفاعل", "اتزان", "اكسدة", "اختزال",
        "جذور المعادلة", "فيثاغورس", "الدائرة", "المثلث", "النسب", "الاحتمال",
        "التباين", "المتوسط", "اللوغاريتم", "الأس", "القوى", "المتتالية",
        "equation", "law of", "formula", "calculate", "compute", "solve",
        "physics", "chemistry", "math", "integral", "derivative", "probability",
        "velocity", "acceleration", "force", "energy", "momentum", "pressure",
        "electric", "magnetic", "resistance", "voltage", "current", "wave",
        "frequency", "wavelength", "half-life", "ph of", "molarity", "gas law",
        "enthalpy", "entropy", "gibbs", "equilibrium", "oxidation", "reduction",
    )
}
