package com.tibatech.gptmax.core.science

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Closed-form deterministic solvers for the most common law families.
 * Each solver:
 * - claims the query only when its OWN trigger pattern is present (never
 *   guesses);
 * - extracts numbers with a strict scientific-notation regex (Arabic-Indic
 *   digits are folded first);
 * - computes with [FormulaEvaluator]-grade arithmetic and emits a worked,
 *   step-numbered answer — the exact behavior a 2B model cannot guarantee.
 *
 * Order matters: specific solvers first (quadratic before generic eval),
 * generic arithmetic evaluation last.
 */
object ScienceSolvers {

    private val NUM = Regex("""[-+]?\d*\.?\d+(?:[eE][+-]?\d+)?""")

    private fun numbers(query: String): List<Double> {
        val normalized = FormulaEvaluator.normalizeInput(query)
        return NUM.findAll(normalized)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()
    }

    private fun firstNum(query: String, key: String): Double? {
        val normalized = FormulaEvaluator.normalizeInput(query).lowercase()
        val pattern = Regex(
            """(?:${Regex.escape(key)})\s*[=:]\s*(${NUM.pattern})""",
            RegexOption.IGNORE_CASE,
        )
        return pattern.find(normalized)?.groupValues?.last()?.toDoubleOrNull()
    }

    private fun fmt(x: Double): String = FormulaEvaluator.format(x)

    private fun build(header: String, steps: List<String>, result: String): String =
        buildString {
            append(header).append("\n")
            steps.forEachIndexed { i, s -> append("${i + 1}. ").append(s).append("\n") }
            append("النتيجة: ").append(result)
        }

    // ------------------------------------------------------------- quadratic

    /**
     * Parses ax² + bx + c = 0 from text like "x^2-3x+2=0" / "2x²+x-1=0" /
     * "a=1 b=-3 c=2". Returns (a, b, c) or null. The explicit a=/b=/c= form
     * requires BOTH a and b to be present — otherwise the fallback equation
     * parser runs on the ASCII-stripped text.
     */
    internal fun parseQuadratic(query: String): Triple<Double, Double, Double>? {
        val a = firstNum(query, "a")
        val b = firstNum(query, "b")
        if (a != null && b != null) return Triple(a, b, firstNum(query, "c") ?: 0.0)
        return explicitFallback(query)
    }

    private fun explicitFallback(query: String): Triple<Double, Double, Double>? {
        // 2026-12-06 review: this fallback used to claim ANY text containing
        // "x^2" — "what is the derivative of x^2" became "a=1,b=0,c=0 ⇒
        // x = 0 (جذر مزدوج)" served as a SOLVED answer. An equation needs
        // an '=' sign; prose with x^2 goes to the rules pipeline instead.
        if ('=' !in query) return null
        val eq = query.split('=').firstOrNull() ?: return null
        val s = eq.replace("²", "^2").replace("X", "x").replace(" ", "")
            .replace("−", "-").replace("–", "-")
            // strip everything non-ASCII (Arabic prose around the equation)
            // so "حل المعادلة 2x^2+x-1" parses exactly like "2x^2+x-1"
            .replace(Regex("[^\\x20-\\x7E]"), "")
        if (!s.contains("x")) return null
        if (!s.contains("^2")) return null
        val terms = Regex("""[+-]?[^+-]+""").findAll(s).map { it.value }.toList()
        var a = 0.0; var b = 0.0; var c = 0.0
        for (t in terms) {
            val v = t.replace("x^2", "§2").replace("x", "§1")
            when {
                "§2" in v -> a += coef(v, "§2")
                "§1" in v -> b += coef(v, "§1")
                else -> c += FormulaEvaluator.evalOrNull(t) ?: 0.0
            }
        }
        if (a == 0.0) return null
        return Triple(a, b, c)
    }

    /**
     * Coefficient extraction: the numeric run at the END of the term head
     * ("حلمعادلة2" -> 2, "-3" -> -3, "+" -> 1, "-" -> -1). A bare default
     * of 1.0 applies only when NO number is embedded.
     */
    private fun coef(term: String, marker: String): Double {
        val head = term.replace(marker, "")
        val m = Regex("""([-+]?(?:\d+\.?\d*|\.\d+))\s*$""").find(head)
        return when {
            m != null -> m.groupValues[1].toDoubleOrNull() ?: 1.0
            head.trim().endsWith("-") -> -1.0
            else -> 1.0
        }
    }

    /** Quadratic solver: discriminant analysis + both roots, exact steps. */
    fun quadratic(query: String): String? {
        val (a, b, c) = parseQuadratic(query) ?: return null
        // 2026-12-06 review: a = 0 is NOT a quadratic — the old code divided
        // by zero and printed "x₁ = غير معرّف" as a solved answer.
        if (a == 0.0) return null
        val d = b * b - 4 * a * c
        val header = "حل المعادلة التربيعية ax² + bx + c = 0 حيث a = ${fmt(a)}, b = ${fmt(b)}, c = ${fmt(c)}"
        val steps = mutableListOf(
            "المميز Δ = b² − 4ac = (${fmt(b)})² − 4×(${fmt(a)})×(${fmt(c)}) = ${fmt(d)}",
        )
        return when {
            d > 0 -> {
                val r = sqrt(d)
                val x1 = (-b + r) / (2 * a)
                val x2 = (-b - r) / (2 * a)
                steps += "Δ > 0 ⇒ جذران حقيقيان مختلفان، x = (−b ± √Δ) ÷ 2a"
                steps += "x₁ = (−(${fmt(b)}) + ${fmt(r)}) ÷ (2×${fmt(a)}) = ${fmt(x1)}"
                steps += "x₂ = (−(${fmt(b)}) − ${fmt(r)}) ÷ (2×${fmt(a)}) = ${fmt(x2)}"
                build(header, steps, "x₁ = ${fmt(x1)}، x₂ = ${fmt(x2)}")
            }
            d == 0.0 -> {
                val x = -b / (2 * a)
                steps += "Δ = 0 ⇒ جذر مزدوج، x = −b ÷ 2a"
                build(header, steps, "x = ${fmt(x)} (جذر مزدوج)")
            }
            else -> {
                val re = -b / (2 * a)
                val im = sqrt(-d) / (2 * a)
                steps += "Δ < 0 ⇒ جذران مركبان متقايسان (لا جذور حقيقية)"
                build(
                    header, steps,
                    "x₁ = ${fmt(re)} + ${fmt(im)}i، x₂ = ${fmt(re)} − ${fmt(im)}i",
                )
            }
        }
    }

    // ----------------------------------------------------------- percentage

    /** "X% من Y" / "X percent of Y" / "نسبة X من Y". */
    fun percentage(query: String): String? {
        val q = FormulaEvaluator.normalizeInput(query)
        val pat = Regex("""(\d*\.?\d+)\s*(?:%|بالمئة|نسبه مئويه|نسبة مئوية|percent)\s*(?:من|of|من قيمة)\s*(\d*\.?\d+)""")
        val m = pat.find(q) ?: return null
        val p = m.groupValues[1].toDoubleOrNull() ?: return null
        val total = m.groupValues[2].toDoubleOrNull() ?: return null
        val result = p / 100.0 * total
        return build(
            "حساب النسبة المئوية",
            listOf("القاعدة: x% من y = (x ÷ 100) × y", "(${fmt(p)} ÷ 100) × ${fmt(total)}"),
            "${fmt(p)}% من ${fmt(total)} = ${fmt(result)}",
        )
    }

    /** نسبة التغير: "نسبة التغير من A إلى B". */
    fun percentChange(query: String): String? {
        val q = FormulaEvaluator.normalizeInput(query)
        if (!(q.contains("نسبه التغير") || q.contains("نسبة التغير") || q.contains("نسبة الزيادة") || q.contains("نسبة النقص") || q.contains("percent change"))) return null
        val nums = numbers(query)
        if (nums.size < 2) return null
        val old = nums[0]; val new = nums[1]
        // 2026-12-06 review: old = 0 divides by zero → "زيادة بنسبة ∞%".
        if (old == 0.0) return null
        val change = (new - old) / old * 100.0
        return build(
            "نسبة التغير",
            listOf(
                "القاعدة: (الجديد − القديم) ÷ القديم × 100% (القاس على القديمة)",
                "(${fmt(new)} − ${fmt(old)}) ÷ ${fmt(old)} × 100%",
            ),
            if (change >= 0) "زيادة بنسبة ${fmt(change)}%" else "نقص بنسبة ${fmt(-change)}%",
        )
    }

    // ------------------------------------------------------ unit conversion

    /** Temperature + prefix + energy conversions ("حوّل 25 سيليزي إلى كلفن"). */
    fun convert(query: String): String? {
        // 2026-12-06 review: lowercase so "1 eV to Joule" matches the "ev"
        // pattern (the old code matched case-sensitively and missed it).
        val q = FormulaEvaluator.normalizeInput(query).lowercase()
        if (!(q.contains("حول") || q.contains("حوّل") || q.contains("convert") || q.contains("كم يساوي") || q.contains("ساوي"))) return null
        val nums = numbers(query)
        if (nums.isEmpty()) return null
        val v = nums.first()

        data class Conv(val pattern: Regex, val name: String, val op: (Double) -> Double, val unit: String)
        // NOTE: no \b boundaries — Java \b never fires between Arabic
        // letters (they are not \w by default), so boundaries would kill
        // every Arabic pattern. Word-based alternatives only, no ambiguous
        // single-letter aliases.
        val convs = listOf(
            Conv(Regex("(?:سيليزي|مئويه|مئوية|celsius).{0,15}(?:كلفن|kelvin)"), "سيليزي ← كلفن", { it + 273.15 }, "K"),
            Conv(Regex("(?:كلفن|kelvin).{0,15}(?:سيليزي|مئويه|مئوية|celsius)"), "كلفن ← سيليزي", { it - 273.15 }, "°C"),
            Conv(Regex("(?:فهرنهايت|fahrenheit).{0,15}(?:سيليزي|مئويه|مئوية|celsius)"), "فهرنهايت ← سيليزي", { (it - 32.0) * 5.0 / 9.0 }, "°C"),
            Conv(Regex("(?:سيليزي|مئويه|مئوية|celsius).{0,15}(?:فهرنهايت|fahrenheit)"), "سيليزي ← فهرنهايت", { it * 9.0 / 5.0 + 32.0 }, "°F"),
            Conv(Regex("(?:الكترون فولت|الكترونفولت|ev).{0,15}(?:جول|joule)"), "eV ← جول", { it * 1.602176634e-19 }, "J"),
            Conv(Regex("(?:جول|joule).{0,15}(?:الكترون فولت|الكترونفولت|ev)"), "جول ← eV", { it / 1.602176634e-19 }, "eV"),
            Conv(Regex("(?:كيلومتر|كلم|km).{0,15}(?:متر)"), "كم ← متر", { it * 1000.0 }, "م"),
            Conv(Regex("(?:ساعات|ساعة|ساعه|hour).{0,15}(?:ثوان|ثانيه|ثانية|sec)"), "ساعة ← ثانية", { it * 3600.0 }, "ث"),
            Conv(Regex("(?:دقائق|دقيقة|دقيقه|min).{0,15}(?:ثوان|ثانيه|ثانية|sec)"), "دقيقة ← ثانية", { it * 60.0 }, "ث"),
        )
        for (c in convs) {
            if (c.pattern.containsMatchIn(q)) {
                val out = c.op(v)
                return build(
                    "تحويل وحدات: ${c.name}",
                    listOf(
                        "القيمة المُدخلة: ${fmt(v)}",
                        "تطبيق عامل التحويل (${c.name})",
                    ),
                    "${fmt(v)} = ${fmt(out)} ${c.unit}",
                )
            }
        }
        return null
    }

    // ------------------------------------------------------------ chemistry

    /** Molarity: n = m ÷ M then M = n ÷ V (m بالجرام، M المولية، V باللتر). */
    fun molarity(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("مولاريه") || q.contains("مولارية") || q.contains("تركيز") || q.contains("molarity"))) return null
        val m = firstNum(query, "m") ?: firstNum(query, "الكتله") ?: firstNum(query, "الكتلة")
        val mm = firstNum(query, "mm") ?: firstNum(query, "molar") ?: firstNum(query, "الكتله الموليه") ?: firstNum(query, "الكتلة المولية") ?: firstNum(query, "الموليه")
        val v = firstNum(query, "v") ?: firstNum(query, "الحجم")
        if (m != null && mm != null && v != null && v > 0) {
            val n = m / mm
            val conc = n / v
            return build(
                "حساب المولارية",
                listOf(
                    "عدد المولات: n = m ÷ M = ${fmt(m)} ÷ ${fmt(mm)} = ${fmt(n)} mol",
                    "المولارية: M = n ÷ V = ${fmt(n)} ÷ ${fmt(v)} = ${fmt(conc)} mol/L",
                ),
                "التركيز = ${fmt(conc)} مولاري (mol/L)",
            )
        }
        return null
    }

    /** pH ↔ [H+] وpOH. A bare "ph=" is the pH VALUE — never the [H+] key. */
    fun ph(query: String): String? {
        val q = RuleMatcher.normalize(query)
        val wants = q.contains("ph") || q.contains("poh")
        if (!wants) return null
        // explicit pH value first ("ph=7") — must win over the h= probe
        val phGiven = firstNum(query, "ph")
        if (phGiven != null && phGiven >= 0) {
            val h = 10.0.pow(-phGiven)
            return build(
                "حساب تركيز الهيدروجين من pH",
                listOf("القاعدة العكسية: [H⁺] = 10^(−pH)", "[H⁺] = 10^(−${fmt(phGiven)})"),
                "[H⁺] = ${fmt(h)} mol/L، وpOH = ${fmt(14.0 - phGiven)}",
            )
        }
        val h = firstNum(query, "h") ?: firstNum(query, "h+") ?: firstNum(query, "h3o")
        if (h != null && h > 0) {
            val pH = -log10(h)
            return build(
                "حساب pH من تركيز الهيدروجين",
                listOf("القاعدة: pH = −log[H⁺]", "pH = −log(${fmt(h)})"),
                "pH = ${fmt(pH)}" + (if (pH < 7) " ⇒ وسط حمضي" else if (pH > 7) " ⇒ وسط قاعدي" else " ⇒ متعادل"),
            )
        }
        return null
    }

    /** Moles from mass: n = m ÷ M. */
    fun moles(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("عدد المولات") || q.contains("كم مول") || q.contains("احسب المولات") || q.contains("moles"))) return null
        val m = firstNum(query, "m") ?: firstNum(query, "الكتله") ?: firstNum(query, "الكتلة") ?: numbers(query).getOrNull(0)
        val mm = firstNum(query, "mm") ?: firstNum(query, "molar") ?: firstNum(query, "الكتله الموليه") ?: firstNum(query, "الكتلة المولية") ?: numbers(query).getOrNull(1)
        if (m != null && mm != null && mm > 0) {
            val n = m / mm
            return build(
                "حساب عدد المولات",
                listOf("القاعدة: n = m ÷ M", "n = ${fmt(m)} ÷ ${fmt(mm)} = ${fmt(n)} mol"),
                "n = ${fmt(n)} مول (${fmt(n * 6.02214076e23)} جزيء)",
            )
        }
        return null
    }

    // -------------------------------------------------------------- physics

    /** Ohm/power: أي اثنين من (V, I, R, P) يعطي البقية. */
    fun ohm(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("مقاومه") || q.contains("مقاومة") || q.contains("تيار") || q.contains("فولت") || q.contains("قدره") || q.contains("قدرة") || q.contains("ohm") || q.contains("voltage"))) return null
        val v = firstNum(query, "v") ?: firstNum(query, "الجهد") ?: firstNum(query, "الفولت")
        val i = firstNum(query, "i") ?: firstNum(query, "التيار") ?: firstNum(query, "امبير")
        val r = firstNum(query, "r") ?: firstNum(query, "المقاومه") ?: firstNum(query, "المقاومة")
        val p = firstNum(query, "p") ?: firstNum(query, "القدره") ?: firstNum(query, "القدرة")
        val steps = mutableListOf<String>()
        return when {
            v != null && i != null && i != 0.0 -> {
                steps += "V = I × R ⇒ R = V ÷ I = ${fmt(v)} ÷ ${fmt(i)} = ${fmt(v / i)} Ω"
                steps += "القدرة: P = V × I = ${fmt(v)} × ${fmt(i)} = ${fmt(v * i)} W"
                build("قانون أوم والقدرة الكهربائية", steps, "R = ${fmt(v / i)} أوم، P = ${fmt(v * i)} واط")
            }
            v != null && r != null && r != 0.0 -> {
                steps += "I = V ÷ R = ${fmt(v)} ÷ ${fmt(r)} = ${fmt(v / r)} A"
                steps += "القدرة: P = V² ÷ R = ${fmt(v * v / r)} W"
                build("قانون أوم والقدرة الكهربائية", steps, "I = ${fmt(v / r)} أمبير، P = ${fmt(v * v / r)} واط")
            }
            i != null && r != null -> {
                steps += "V = I × R = ${fmt(i)} × ${fmt(r)} = ${fmt(i * r)} V"
                steps += "القدرة: P = I² × R = ${fmt(i * i * r)} W"
                build("قانون أوم والقدرة الكهربائية", steps, "V = ${fmt(i * r)} فولت، P = ${fmt(i * i * r)} واط")
            }
            else -> null
        }
    }

    /** Ideal gas: PV = nRT — أي ثلاثة معلومة تعطي الرابعة. */
    fun idealGas(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("غاز مثالي") || q.contains("pv nrt") || q.contains("pv=nrt") || q.contains("قانون الغاز"))) return null
        val p = firstNum(query, "p") ?: firstNum(query, "الضغط")
        val v = firstNum(query, "v") ?: firstNum(query, "الحجم")
        val n = firstNum(query, "n") ?: firstNum(query, "المولات")
        val t = firstNum(query, "t") ?: firstNum(query, "الحراره") ?: firstNum(query, "الحرارة")
        val R = 8.314462618 // full CODATA value — rounded R shifts the 4th digit
        val steps = mutableListOf("القانون: P V = n R T حيث R = ${fmt(R)} J/mol·K")
        return when {
            p != null && v != null && t != null && t != 0.0 -> {
                val mol = p * v / (R * t)
                steps += "n = P V ÷ (R T) = (${fmt(p)} × ${fmt(v)}) ÷ (${fmt(R)} × ${fmt(t)})"
                build("قانون الغاز المثالي PV = nRT", steps, "n = ${fmt(mol)} مول")
            }
            p != null && n != null && t != null -> {
                val vol = n * R * t / p
                steps += "V = n R T ÷ P = (${fmt(n)} × ${fmt(R)} × ${fmt(t)}) ÷ ${fmt(p)}"
                build("قانون الغاز المثالي PV = nRT", steps, "V = ${fmt(vol)} م³")
            }
            v != null && n != null && t != null && v != 0.0 -> {
                val pres = n * R * t / v
                steps += "P = n R T ÷ V = (${fmt(n)} × ${fmt(R)} × ${fmt(t)}) ÷ ${fmt(v)}"
                build("قانون الغاز المثالي PV = nRT", steps, "P = ${fmt(pres)} باسكال")
            }
            p != null && v != null && n != null && n != 0.0 -> {
                val temp = p * v / (n * R)
                steps += "T = P V ÷ (n R) = (${fmt(p)} × ${fmt(v)}) ÷ (${fmt(n)} × ${fmt(R)})"
                build("قانون الغاز المثالي PV = nRT", steps, "T = ${fmt(temp)} كلفن")
            }
            else -> null
        }
    }

    /** Q = m c ΔT بالماء افتراضيًا إذا لم تذكر السعة. */
    fun heat(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("حراره") || q.contains("حرارة") || q.contains("تسخين") || q.contains("سعه") || q.contains("سعة") || q.contains("heat") || q.contains("q=mc"))) return null
        val m = firstNum(query, "m") ?: firstNum(query, "الكتله") ?: firstNum(query, "الكتلة")
        val c = firstNum(query, "c") ?: firstNum(query, "السعه") ?: firstNum(query, "السعة")
        val dt = firstNum(query, "dt") ?: firstNum(query, "دلتا تي") ?: firstNum(query, "التغير في الحراره") ?: firstNum(query, "التغير في الحرارة")
        if (m != null && dt != null) {
            val cap = c ?: 4186.0
            val q1 = m * cap * dt
            return build(
                "الحرارة اللازمة Q = m c ΔT",
                listOf(
                    "السعة المستخدمة: c = ${fmt(cap)} J/kg·K" + (if (c == null) " (ماء افتراضًا)" else ""),
                    "Q = ${fmt(m)} × ${fmt(cap)} × ${fmt(dt)}",
                ),
                "Q = ${fmt(q1)} جول",
            )
        }
        return null
    }

    /** Half-life decay (physics/chemistry). */
    fun halfLife(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("نصف العمر") || q.contains("نصف عمر") || q.contains("half life") || q.contains("half-life"))) return null
        val n0 = firstNum(query, "n0") ?: firstNum(query, "الكميه الاوليه") ?: firstNum(query, "الكمية الاولية") ?: firstNum(query, "n_0")
        val t = firstNum(query, "t") ?: firstNum(query, "الزمن") ?: firstNum(query, "بعد")
        val th = firstNum(query, "th") ?: firstNum(query, "t1/2") ?: firstNum(query, "نصف العمر") ?: numbers(query).getOrNull(1)
        if (n0 != null && t != null && th != null && th > 0) {
            val remaining = n0 * 0.5.pow(t / th)
            val periods = t / th
            return build(
                "الاضمحلال بالنصف العمر",
                listOf(
                    "عدد الأنصاف المنقضية: t ÷ t½ = ${fmt(t)} ÷ ${fmt(th)} = ${fmt(periods)}",
                    "القاعدة: N = N₀ × (1÷2)^(t ÷ t½) = ${fmt(n0)} × (0.5)^${fmt(periods)}",
                ),
                "المتبقي = ${fmt(remaining)} أي نسبة المتبقي من الأصل = ${fmt(remaining / n0 * 100.0)}%",
            )
        }
        return null
    }

    /** Coulomb force. */
    fun coulomb(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("كولوم") || q.contains("coulomb") || q.contains("كهرباييه") || q.contains("كهربيه") || q.contains("كهربائيه") || q.contains("electric force"))) return null
        val q1 = firstNum(query, "q1") ?: firstNum(query, "شحنه") ?: firstNum(query, "شحنة") ?: numbers(query).getOrNull(0)
        val q2 = firstNum(query, "q2") ?: numbers(query).getOrNull(1)
        val r = firstNum(query, "r") ?: firstNum(query, "المسافه") ?: firstNum(query, "المسافة") ?: numbers(query).getOrNull(2)
        if (q1 != null && q2 != null && r != null && r > 0) {
            // 2026-12-06 review: full CODATA k = 1/(4πε₀) — the old 3-s.f.
            // 8.99e9 was 10× coarser than the module's own constant policy.
            val k = 8.9875517873681764e9
            val f = k * q1 * q2 / (r * r)
            return build(
                "قانون كولوم",
                listOf(
                    "القاعدة: F = k q₁ q₂ ÷ r² حيث k = 8.9875517873681764×10⁹ N·m²/C²",
                    "F = (${fmt(k)} × ${fmt(q1)} × ${fmt(q2)}) ÷ (${fmt(r)})²",
                ),
                "F = ${fmt(f)} نيوتن",
            )
        }
        return null
    }

    /** Wave equation: v = f × λ — أي اثنين تعطي الثالث. Word-based gate:
     *  normalized text carries the definite article ("الطاقه الحركيه"),
     *  so contiguous multi-word phrases like "طول موجي" never match. */
    fun wave(query: String): String? {
        val q = RuleMatcher.normalize(query)
        if (!(q.contains("موجي") || q.contains("موجه") || q.contains("تردد") || q.contains("wavelength") || q.contains("frequency") || q.contains("wave"))) return null
        val v = firstNum(query, "v") ?: firstNum(query, "السرعه") ?: firstNum(query, "السرعة")
        val f = firstNum(query, "f") ?: firstNum(query, "التردد")
        val wl = firstNum(query, "lambda") ?: firstNum(query, "الطول الموجي") ?: firstNum(query, "لامدا")
        val steps = mutableListOf("القاعدة: v = f × λ")
        return when {
            f != null && wl != null -> {
                steps += "v = ${fmt(f)} × ${fmt(wl)}"
                build("معادلة الموجة v = f λ", steps, "v = ${fmt(f * wl)} م/ث")
            }
            v != null && wl != null && wl != 0.0 -> {
                steps += "f = v ÷ λ = ${fmt(v)} ÷ ${fmt(wl)}"
                build("معادلة الموجة v = f λ", steps, "f = ${fmt(v / wl)} هرتز")
            }
            v != null && f != null && f != 0.0 -> {
                steps += "λ = v ÷ f = ${fmt(v)} ÷ ${fmt(f)}"
                build("معادلة الموجة v = f λ", steps, "λ = ${fmt(v / f)} متر")
            }
            else -> null
        }
    }

    /** F = ma، الطاقة الحركية والكمونية، الشغل. Word-based gates (see wave). */
    fun mechanics(query: String): String? {
        val q = RuleMatcher.normalize(query)
        val nums = numbers(query)
        return when {
            // 2026-12-06 review: the bare forms (قوه/قوة) subsume the
            // definite-article variants and now match "تحت قوة 10" too —
            // the old gate silently declined natural phrasings.
            (q.contains("قوه") || q.contains("قوة") || q.contains("f=ma") || q.contains("force")) && q.contains("تسارع") && nums.size >= 2 -> {
                // 2026-12-06 review: positional numbers() swapped operands —
                // "احسب تسارع جسم كتلته 2 تحت قوة 10" multiplied the GIVEN
                // force and answered "F = 20 نيوتن". Keyed values first;
                // without an explicit a= the ASKED-FOR quantity is the
                // acceleration: a = F ÷ m, not F = m × a.
                val m = firstNum(query, "m") ?: firstNum(query, "كتله") ?: firstNum(query, "كتلة") ?: nums.getOrNull(0)
                val aKey = firstNum(query, "a")
                if (m != null && m != 0.0 && aKey != null) {
                    build(
                        "قانون نيوتن الثاني F = m a",
                        listOf("F = ${fmt(m)} × ${fmt(aKey)}"),
                        "F = ${fmt(m * aKey)} نيوتن",
                    )
                } else if (m != null && m != 0.0) {
                    val f = firstNum(query, "f") ?: firstNum(query, "قوه") ?: firstNum(query, "قوة")
                        ?: nums.getOrNull(1)
                        ?: return null
                    build(
                        "قانون نيوتن الثاني F = m a",
                        listOf("a = F ÷ m = ${fmt(f)} ÷ ${fmt(m)}"),
                        "a = ${fmt(f / m)} م/ث²",
                    )
                } else {
                    null
                }
            }
            (q.contains("حركيه") || q.contains("kinetic")) && nums.size >= 2 -> {
                val m = nums[0]; val v = nums[1]
                build(
                    "الطاقة الحركية KE = ½ m v²",
                    listOf("KE = ½ × ${fmt(m)} × (${fmt(v)})²"),
                    "KE = ${fmt(0.5 * m * v * v)} جول",
                )
            }
            (q.contains("كمونيه") || q.contains("كامنه") || q.contains("potential energy")) && nums.size >= 2 -> {
                val m = nums[0]; val h = nums[1]
                build(
                    "الطاقة الكمونية الجاذبية PE = m g h",
                    listOf("PE = ${fmt(m)} × ${fmt(9.80665)} × ${fmt(h)}"),
                    "PE = ${fmt(m * 9.80665 * h)} جول",
                )
            }
            else -> null
        }
    }

    // --------------------------------------------------------------- bridge

    /** Runs every solver in claim order; returns the first NON-null hit.
     *  NOTE: a plain `return s(query)` inside runCatching would return
     *  unconditionally on the FIRST solver (even null) — the claim must be
     *  checked before returning. */
    fun solve(query: String): String? {
        val solvers = listOf(
            ::quadratic, ::percentage, ::percentChange, ::convert, ::ph,
            ::molarity, ::moles, ::halfLife, ::coulomb, ::idealGas,
            ::ohm, ::wave, ::heat, ::mechanics,
        )
        for (s in solvers) {
            val claim = runCatching { s(query) }.getOrNull()
            if (claim != null) return claim
        }
        return null
    }

    /** Pure-arithmetic bridge: evaluate the query itself when it is math only. */
    fun arithmetic(query: String): String? {
        val clean = query.trim()
        if (clean.length > 200) return null
        if (!clean.any { it.isDigit() }) return null
        val value = FormulaEvaluator.evalOrNull(clean) ?: return null
        return build(
            "حساب حتمي (مقيّم بآلة GpTMax الداخلية)",
            listOf("العبارة: $clean"),
            "النتيجة = ${fmt(value)}",
        )
    }
}
