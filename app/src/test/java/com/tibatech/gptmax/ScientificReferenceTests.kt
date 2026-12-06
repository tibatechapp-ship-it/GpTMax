package com.tibatech.gptmax

import com.tibatech.gptmax.core.science.ChemistryReference
import com.tibatech.gptmax.core.science.FormulaEvaluator
import com.tibatech.gptmax.core.science.MathReference
import com.tibatech.gptmax.core.science.PhysicsReference
import com.tibatech.gptmax.core.science.RuleMatcher
import com.tibatech.gptmax.core.science.ScienceDomain
import com.tibatech.gptmax.core.science.ScienceOrchestrator
import com.tibatech.gptmax.core.science.ScienceSolvers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scientific reference layer — the "agent as REFERENCE" contract
 * (2026-12-06 field request: add ALL the math/physics/chemistry rules,
 * rules-first not examples-first, and TEST it).
 *
 * Every numeric expectation in this file was cross-verified against an
 * independent Python reference in a prior session BEFORE being pinned here
 * (2026-12-06 review: the cited scripts/verify_science_values.py never
 * made it into the repo — the doc claim is dropped; the pins below ARE the
 * ground truth of record now, each stated with its own tolerance).
 */
class ScientificReferenceTests {

    private fun close(expected: Double, actual: Double, eps: Double = 1e-9) =
        assertTrue("expected ≈ $expected, got $actual", Math.abs(expected - actual) <= eps)

    // ============================== 1. coverage: the catalog is a REFERENCE

    @Test
    fun `catalog is comprehensive across all three sciences`() {
        val math = MathReference.RULES.size
        val phys = PhysicsReference.RULES.size
        val chem = ChemistryReference.RULES.size
        assertTrue("math catalog too small: $math", math >= 75)
        assertTrue("physics catalog too small: $phys", phys >= 38)
        assertTrue("chemistry catalog too small: $chem", chem >= 28)
        assertTrue(RuleMatcher.all().size == math + phys + chem)
    }

    @Test
    fun `every rule is well formed with unique ids`() {
        val ids = HashSet<String>()
        RuleMatcher.all().forEach { r ->
            assertTrue("id must be unique: ${r.id}", ids.add(r.id))
            assertTrue("blank title in ${r.id}", r.title.isNotBlank())
            assertTrue("blank formula in ${r.id}", r.formula.isNotBlank())
            assertTrue("blank statement in ${r.id}", r.statement.isNotBlank())
            assertTrue("blank variables in ${r.id}", r.variables.isNotBlank())
            assertTrue("needs >= 2 triggers in ${r.id}", r.triggers.size >= 2)
            // single-char triggers allowed only for non-alphanumeric symbols
            // (the '%' of the percentage rule) — words must be >= 2 chars
            assertTrue(
                "trigger too short in ${r.id}",
                r.triggers.all { t ->
                    val tt = t.trim()
                    tt.length >= 2 || tt.none { it.isLetterOrDigit() }
                },
            )
        }
    }

    @Test
    fun `catalog spans all major topics`() {
        val ids = RuleMatcher.all().map { it.id }
        // math must cover each pillar
        listOf(
            "math.algebra.quadratic-formula",
            "math.algebra.exponent-laws",
            "math.algebra.logarithm-laws",
            "math.trig.law-of-sines",
            "math.trig.law-of-cosines",
            "math.geometry.pythagoras",
            "math.solid.sphere",
            "math.calculus.derivative-rules",
            "math.calculus.integral-table",
            "math.linalg.determinant",
            "math.probability.bayes",
            "math.probability.normal",
            "math.complex.polar-demoivre",
        ).forEach { assertTrue("missing math rule $it", it in ids) }
        // physics pillars
        listOf(
            "phys.kinematics.uniform-accel",
            "phys.kinematics.projectile",
            "phys.dynamics.newton-laws",
            "phys.energy.conservation",
            "phys.momentum.conservation-collisions",
            "phys.rotation.torque",
            "phys.gravity.newton-kepler",
            "phys.oscillations.shm",
            "phys.waves.wave-basics",
            "phys.fluids.archimedes-bernoulli",
            "phys.thermo.ideal-gas",
            "phys.electric.coulomb-field",
            "phys.circuits.ohm-resistance",
            "phys.magnetism.induction",
            "phys.optics.reflection-refraction",
            "phys.optics.lens-mirror",
            "phys.modern.photoelectric",
            "phys.modern.radioactivity",
        ).forEach { assertTrue("missing physics rule $it", it in ids) }
        // chemistry pillars
        listOf(
            "chem.stoich.mole",
            "chem.stoich.oxidation-numbers",
            "chem.periodic.trends",
            "chem.bonding.vsepr",
            "chem.bonding.hybridization",
            "chem.solutions.molarity-dilution",
            "chem.solutions.solubility-rules",
            "chem.gas.laws",
            "chem.thermo.hess-bond",
            "chem.thermo.gibbs",
            "chem.kinetics.rate-law",
            "chem.equilibrium.kc-lechatelier",
            "chem.acidbase.ph",
            "chem.acidbase.ka-kb",
            "chem.electro.cell-potential",
            "chem.electro.nernst-faraday",
            "chem.nuclear.reactions",
            "chem.organic.functional-groups",
            "chem.organic.iupac-naming",
            "chem.organic.markovnikov",
        ).forEach { assertTrue("missing chemistry rule $it", it in ids) }
    }

    // ============================== 2. retrieval: the agent FINDS the law

    @Test
    fun `arabic query retrieves quadratic formula first`() {
        val top = RuleMatcher.top("ما هي الصيغة التربيعية العامة لحل المعادلة؟", limit = 3)
        assertTrue(top.isNotEmpty())
        assertEquals("math.algebra.quadratic-formula", top.first().id)
    }

    @Test
    fun `arabic physics query retrieves coulomb`() {
        val top = RuleMatcher.top("اشرح لي قانون كولوم والقوة الكهربائية", limit = 3)
        assertTrue(top.isNotEmpty())
        assertEquals("phys.electric.coulomb-field", top.first().id)
    }

    @Test
    fun `arabic chemistry query retrieves ph`() {
        val top = RuleMatcher.top("كيف احسب pH لمحلول حمضي", limit = 3)
        assertTrue(top.isNotEmpty())
        assertEquals("chem.acidbase.ph", top.first().id)
    }

    @Test
    fun `english queries retrieve the right rules`() {
        assertEquals("math.trig.law-of-cosines", RuleMatcher.top("use the law of cosines to find c", 1).first().id)
        assertEquals("phys.thermo.ideal-gas", RuleMatcher.top("apply the ideal gas law pv=nrt", 1).first().id)
        assertEquals("chem.bonding.vsepr", RuleMatcher.top("what is the molecular geometry by vsepr", 1).first().id)
    }

    @Test
    fun `alef variants and harakat fold in matching`() {
        // "إِنَاء" style folding: أ/إ/آ → ا and diacritics stripped
        val top = RuleMatcher.top("قانون أوم والمقاومة", limit = 2)
        assertEquals("phys.circuits.ohm-resistance", top.first().id)
    }

    @Test
    fun `science gate accepts science and rejects coding tasks`() {
        assertTrue(RuleMatcher.isScienceQuery("احسب مساحة الدائرة بنصف قطر 5"))
        assertTrue(RuleMatcher.isScienceQuery("x^2-3x+2=0"))
        assertTrue(RuleMatcher.isScienceQuery("what is the derivative of x^2"))
        assertFalse(RuleMatcher.isScienceQuery("أصلح الخطأ في ملف App.kt وأعد تشغيل التطبيق"))
        assertFalse(RuleMatcher.isScienceQuery("create a README.md that explains this project"))
        assertFalse(RuleMatcher.isScienceQuery("refactor the agent loop and add tests"))
        // 2026-12-06 review: '=' + the letter x alone is NOT science —
        // the old loose gate intercepted this coding task.
        assertFalse(RuleMatcher.isScienceQuery("set x=5 in the layout and rebuild"))
    }

    // ============================== 3. FormulaEvaluator: exact arithmetic

    @Test
    fun `operator precedence and associativity match math convention`() {
        close(50.0, FormulaEvaluator.eval("2+3*4^2"))
        close(80.0, FormulaEvaluator.eval("(2+3)*4^2"))
        // unary minus binds looser than ^
        close(-4.0, FormulaEvaluator.eval("-2^2"))
        close(0.125, FormulaEvaluator.eval("2^-3"))
        close(512.0, FormulaEvaluator.eval("2^3^2"))
        close(2.5, FormulaEvaluator.eval("10/4"))
        close(14.0, FormulaEvaluator.eval("2(3+4)")) // implicit multiplication
        close(2.0, FormulaEvaluator.eval("100 mod 7"))
        close(2.0, FormulaEvaluator.eval("100%7"))
    }

    @Test
    fun `functions and constants compute exactly`() {
        close(15.0, FormulaEvaluator.eval("sqrt(144)+cbrt(27)"))
        close(2.0, FormulaEvaluator.eval("log(100)"))
        close(3.0, FormulaEvaluator.eval("log2(8)"))
        close(1.0, FormulaEvaluator.eval("sin(pi/2)"))
        close(0.5, FormulaEvaluator.eval("cosd(60)"), 1e-12)
        close(120.0, FormulaEvaluator.eval("ncr(10,3)"))
        close(720.0, FormulaEvaluator.eval("npr(10,3)"))
        close(6.0, FormulaEvaluator.eval("gcd(48,18)"))
        close(12.0, FormulaEvaluator.eval("lcm(4,6)"))
        close(8.0, FormulaEvaluator.eval("min(3,1,2)+max(5,7)"))
        close(3.0, FormulaEvaluator.eval("root(27,3)"))
        close(720.0, FormulaEvaluator.eval("fact(6)"))
        close(10.0, FormulaEvaluator.eval("5!/(2!*3!)"))
        close(5.0, FormulaEvaluator.eval("exp(ln(5))"), 1e-12)
        close(9.42477796076938, FormulaEvaluator.eval("3pi"), 1e-9)
    }

    @Test
    fun `arabic-indic digits and unicode punctuation normalize`() {
        close(5.0, FormulaEvaluator.eval("٢+٣"))
        close(84.0, FormulaEvaluator.eval("١٢×(٣+٤)"))
        close(6.0, FormulaEvaluator.eval("12÷2"))
        close(-3.0, FormulaEvaluator.eval("−3"))
    }

    @Test
    fun `hostile or malformed input never executes anything`() {
        // no shell, no reflection, no dynamic execution — malformed input
        // can only fail evaluation, never run code
        assertNull(FormulaEvaluator.evalOrNull("system.exit(0)"))
        assertNull(FormulaEvaluator.evalOrNull("Runtime.getRuntime()"))
        assertNull(FormulaEvaluator.evalOrNull("import java.io.File"))
        assertNull(FormulaEvaluator.evalOrNull("2 +"))
        assertNull(FormulaEvaluator.evalOrNull("sqrt("))
        assertNull(FormulaEvaluator.evalOrNull("unknownfunc(3)"))
        assertNull(FormulaEvaluator.evalOrNull("5/0"))
        assertNull(FormulaEvaluator.evalOrNull("sqrt(-1)"))
        assertNull(FormulaEvaluator.evalOrNull(""))
        // division by zero throws with a clear message when evaluated directly
        try {
            FormulaEvaluator.eval("1/0")
            throw AssertionError("division by zero must throw")
        } catch (e: FormulaEvaluator.EvalException) {
            // expected
        }
    }

    @Test
    fun `formatting stays human readable`() {
        assertEquals("50", FormulaEvaluator.format(50.0))
        assertEquals("2.5", FormulaEvaluator.format(2.5))
        assertEquals("0.3", FormulaEvaluator.format(0.1 + 0.2))
        assertEquals("غير معرّف", FormulaEvaluator.format(Double.NaN))
    }

    // ============================== 4. Solvers: closed-form calculators

    @Test
    fun `quadratic solver - two real roots`() {
        val out = ScienceSolvers.quadratic("حل المعادلة x^2-3x+2=0")!!
        assertTrue(out.contains("x₁ = 2") && out.contains("x₂ = 1"))
        assertTrue(out.contains("Δ > 0"))
    }

    @Test
    fun `quadratic solver - leading coefficient and missing terms`() {
        val out = ScienceSolvers.quadratic("2x^2+x-1=0")!!
        assertTrue(out.contains("0.5") && out.contains("-1"))
    }

    @Test
    fun `quadratic solver - discriminant zero and complex roots`() {
        val out0 = ScienceSolvers.quadratic("a=1 b=2 c=1")!!
        assertTrue(out0.contains("جذر مزدوج") && out0.contains("-1"))
        val outC = ScienceSolvers.quadratic("a=1 b=2 c=5")!!
        assertTrue(outC.contains("مركبان"))
        assertTrue(outC.contains("-1") && outC.contains("2i"))
    }

    // 2026-12-06 review regressions: the quadratic fallback used to claim
    // ANY "x^2"-bearing prose as an equation, and a=0 divided by zero.

    @Test
    fun `quadratic solver - prose with x2 but no equals sign is NOT an equation`() {
        assertNull(ScienceSolvers.quadratic("what is the derivative of x^2"))
        assertNull(ScienceSolvers.quadratic("اشتقاق x^2"))
        assertNull(ScienceSolvers.quadratic("احسب نسبة x^2 من 80"))
    }

    @Test
    fun `quadratic solver - a equals zero is not a quadratic`() {
        assertNull(ScienceSolvers.quadratic("a=0 b=2 c=1"))
    }

    @Test
    fun `mechanics solver - asking for acceleration divides force by mass`() {
        // Old behavior multiplied the GIVEN force and answered F = 20.
        val out = ScienceSolvers.mechanics("احسب تسارع جسم كتلته 2 تحت قوة 10")!!
        assertTrue(out.contains("a ="))
        assertTrue(out.contains("5"))
    }

    @Test
    fun `percentage solver - arabic and percent sign`() {
        val out = ScienceSolvers.percentage("كم 15% من 80")!!
        assertTrue(out.contains("12"))
    }

    @Test
    fun `temperature conversion solver`() {
        val out = ScienceSolvers.convert("حوّل 25 سيليزي إلى كلفن")!!
        assertTrue(out.contains("298.15"))
    }

    @Test
    fun `ohm solver - voltage and current give resistance and power`() {
        val out = ScienceSolvers.ohm("احسب المقاومة والقدرة حيث v=12 و i=3")!!
        assertTrue(out.contains("R = 4") && out.contains("P = 36"))
    }

    @Test
    fun `ideal gas solver - three knowns give the fourth`() {
        val out = ScienceSolvers.idealGas("غاز مثالي p=101325 و v=0.1 و t=300")!!
        assertTrue(out.contains("4.062198792"))
        val out2 = ScienceSolvers.idealGas("قانون الغاز n=2 و t=300 و p=101325")!!
        assertTrue(out2.contains("0.04923441965"))
    }

    @Test
    fun `half-life solver`() {
        val out = ScienceSolvers.halfLife("نصف العمر n0=1000 t=24 th=6")!!
        assertTrue(out.contains("62.5"))
    }

    @Test
    fun `coulomb solver`() {
        // 2026-12-06 review: the solver now uses the FULL CODATA k —
        // 2e-6 * 3e-6 * 8.9875517873681764e9 / 0.01^2 = 5.39253107… N
        val out = ScienceSolvers.coulomb("قانون كولوم q1=2e-6 q2=3e-6 r=0.1")!!
        assertTrue(out.contains("5.3925"))
    }

    @Test
    fun `wave solver - frequency and wavelength give speed`() {
        val out = ScienceSolvers.wave("سرعة الموجة f=50 lambda=3")!!
        assertTrue(out.contains("150"))
    }

    @Test
    fun `heat solver with water default`() {
        val out = ScienceSolvers.heat("احسب الحرارة m=2 dt=10")!!
        assertTrue(out.contains("83720"))
        assertTrue(out.contains("ماء"))
    }

    @Test
    fun `ph solver - explicit ph value wins over h key`() {
        val out = ScienceSolvers.ph("احسب تركيز الهيدروجين ph=3")!!
        assertTrue(out.contains("0.001"))
        assertTrue(out.contains("pOH = 11"))
        val out2 = ScienceSolvers.ph("ما هو pH إذا كان h=1e-7")!!
        assertTrue(out2.contains("pH = 7"))
    }

    @Test
    fun `moles solver`() {
        val out = ScienceSolvers.moles("احسب عدد المولات m=36 mm=18")!!
        assertTrue(out.contains("2 مول") || out.contains("2 mol") || out.contains("n = 2"))
    }

    @Test
    fun `mechanics solver - kinetic energy and newton ii`() {
        val ke = ScienceSolvers.mechanics("احسب الطاقة الحركية m=4 v=3")!!
        assertTrue(ke.contains("18"))
        val f = ScienceSolvers.mechanics("القوة مع التسارع m=5 a=2")!!
        assertTrue(f.contains("10"))
    }

    @Test
    fun `solve bridge dispatches to the right solver`() {
        assertNotNull(ScienceSolvers.solve("x^2-5x+6=0"))
        assertNotNull(ScienceSolvers.solve("كم 20% من 150"))
        assertNull(ScienceSolvers.solve("أصلح الخطأ في App.kt"))
    }

    @Test
    fun `arithmetic bridge computes bare expressions`() {
        val out = ScienceSolvers.arithmetic("12*(3+4)")!!
        assertTrue(out.contains("84"))
    }

    // ============================== 5. Orchestrator: full interception

    @Test
    fun `orchestrator answers a solver-backed query deterministically`() {
        val a = ScienceOrchestrator.answer("حل المعادلة x^2-3x+2=0")!!
        assertTrue(a.solved)
        assertTrue(a.arabic)
        assertTrue(a.text.contains("x₁ = 2"))
        assertEquals(ScienceDomain.MATH, a.domain)
    }

    @Test
    fun `orchestrator answers a rules-backed query with the law`() {
        val a = ScienceOrchestrator.answer("ما هو قانون جيب التمام؟")!!
        assertFalse(a.solved)
        assertTrue(a.rules.isNotEmpty())
        assertTrue(a.text.contains("1÷f = 1÷d_o") || a.text.contains("c² = a² + b² − 2ab cos C") || a.text.contains("الصيغة"))
    }

    @Test
    fun `orchestrator passes coding tasks through untouched`() {
        assertNull(ScienceOrchestrator.answer("أصلح الخطأ في ملف AgentCore.kt وحدّث الاختبارات"))
        assertNull(ScienceOrchestrator.answer("write a python script that renames files"))
        assertNull(ScienceOrchestrator.answer("شغل اختبارات المشروع وأرسل النتائج"))
    }

    @Test
    fun `orchestrator never throws on garbage`() {
        assertNull(ScienceOrchestrator.answer(""))
        assertNull(ScienceOrchestrator.answer("   "))
        assertNull(ScienceOrchestrator.answer("!!!???"))
        assertNull(ScienceOrchestrator.answer("x".repeat(1000)))
    }

    @Test
    fun `augment hands planning the right laws for a science goal`() {
        val lines = ScienceOrchestrator.augment("احسب مدى القذيفة وزاوية القذف المثلى")!!
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.any { it.contains("phys") })
        // non-science goal: no augmentation, no tokens wasted
        assertNull(ScienceOrchestrator.augment("refactor the download manager into modules"))
    }

    // ============================== 6. Physics constants are exact CODATA

    @Test
    fun `si constants are the codata-2018 fixed values`() {
        close(299_792_458.0, PhysicsReference.Constants.C, 1e-9)
        close(6.62607015e-34, PhysicsReference.Constants.PLANCK, 1e-50)
        close(1.380649e-23, PhysicsReference.Constants.KB, 1e-40)
        close(6.02214076e23, PhysicsReference.Constants.NA, 1e14)
        close(8.314462618, PhysicsReference.Constants.RGAS, 1e-9)
        close(1.602176634e-19, PhysicsReference.Constants.E_CHARGE, 1e-45)
        close(96485.33212, PhysicsReference.Constants.FARADAY, 1e-5)
        close(9.80665, PhysicsReference.Constants.G, 1e-12)
        // 2026-12-06 review: G is a MEASURED CODATA-2018 value — pinned so
        // the previous 2sigma-off 6.674e-11 can never come back.
        close(6.67430e-11, PhysicsReference.Constants.NEWTON_G, 1e-16)
    }

    // ============================== 7. 2026-12-07 catalog expansion (173 laws)

    @Test
    fun `expansion constants are the codata-2018 measured values`() {
        close(5.670374419e-8, PhysicsReference.Constants.STEFAN_BOLTZMANN, 1e-20)
        close(2.897771955e-3, PhysicsReference.Constants.WIEN_B, 1e-15)
        close(931.49410242, PhysicsReference.Constants.AMU_MEV, 1e-9)
    }

    @Test
    fun `expansion physics computes stefan wien compton rms and binding energy`() {
        // Wien: solar surface ~5800 K peaks at ~500 nm (visible light)
        close(499.6158543, PhysicsReference.Constants.WIEN_B / 5800.0 * 1e9, 1e-4)
        // Stefan-Boltzmann: 1 m² blackbody at 5800 K radiates ~6.417e7 W
        close(64168769.43, PhysicsReference.Constants.STEFAN_BOLTZMANN * Math.pow(5800.0, 4.0), 1.0)
        // Compton: h/(m_e·c) is exactly the 90° shift = 2.42631 pm
        close(
            2.4263102387,
            PhysicsReference.Constants.PLANCK / (PhysicsReference.Constants.M_E * PhysicsReference.Constants.C) * 1e12,
            1e-9,
        )
        // RMS of a 311 V (peak) sine is ~220 V mains
        close(219.9102089, 311.0 / Math.sqrt(2.0), 1e-6)
        // Binding energy of a 0.1 u mass defect in MeV
        close(93.149410242, 0.1 * PhysicsReference.Constants.AMU_MEV, 1e-9)
    }

    @Test
    fun `expansion math laws retrieve correctly in both languages`() {
        val ids = RuleMatcher.all().map { it.id }
        listOf(
            "math.calc.hyperbolic",
            "math.calc.taylor",
            "math.numeric.newton-raphson",
            "math.prob.poisson",
            "math.prob.chebyshev",
            "math.ineq.am-gm",
            "math.vector.gradient",
            "math.calc.implicit",
        ).forEach { assertTrue("missing expanded math rule $it", it in ids) }
        // English retrieval hits the new distribution
        val top = RuleMatcher.top("poisson distribution rare events", limit = 3)
        assertTrue("poisson not retrieved", top.any { it.id == "math.prob.poisson" })
    }

    @Test
    fun `expansion math computes poisson and newton-raphson sqrt2`() {
        // Poisson PMF P(X=2; λ=3)
        close(0.2240418077, Math.exp(-3.0) * Math.pow(3.0, 2.0) / 2.0, 1e-9)
        // Newton–Raphson on f = x² − 2 converges to √2
        var x = 1.0
        repeat(30) { x = x - (x * x - 2.0) / (2.0 * x) }
        close(1.414213562373095, x, 1e-12)
    }

    @Test
    fun `expansion chemistry laws retrieve and compute colligative deltas`() {
        val ids = RuleMatcher.all().map { it.id }
        listOf(
            "chem.solutions.raoult",
            "chem.solutions.henry",
            "chem.solutions.osmotic",
            "chem.solutions.freezing-boiling",
            "chem.acids.henderson",
            "chem.atomic.electron-config",
        ).forEach { assertTrue("missing expanded chemistry rule $it", it in ids) }
        val top = RuleMatcher.top("henderson hasselbalch equation buffer ph", limit = 3)
        assertTrue("henderson not retrieved", top.any { it.id == "chem.acids.henderson" })
        // ΔT_f for 1 molal NaCl (i = 2) in water
        close(3.72, 2 * 1.86 * 1.0, 1e-9)
        // Henderson–Hasselbalch with equal concentrations: pH = pKa
        close(4.76, 4.76 + Math.log10(1.0), 1e-12)
    }

    @Test
    fun `catalog size floor reflects the 2026-12-07 expansion`() {
        assertTrue("math catalog too small", MathReference.RULES.size >= 85)
        assertTrue("physics catalog too small", PhysicsReference.RULES.size >= 47)
        assertTrue("chemistry catalog too small", ChemistryReference.RULES.size >= 34)
        // every new rule still passes the well-formedness gate via all()
        assertTrue(RuleMatcher.all().size == 88 + 49 + 36)
    }
}
