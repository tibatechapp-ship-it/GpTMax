package com.tibatech.gptmax

import com.tibatech.gptmax.core.science.ChemistryTool
import com.tibatech.gptmax.core.science.FormulaEvaluator
import com.tibatech.gptmax.core.science.ScriptEvaluator
import com.tibatech.gptmax.core.science.SymbolicTool
import com.tibatech.gptmax.core.science.UnitEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM pins for the four agent toolbelt engines (2026-12-07 tool upgrade):
 * convert (pint role), molar (rdkit role), compute (safe executor) and
 * symbolic (sympy role). Every expected string is also pinned by the eval
 * fixtures (eval/tasks/MATH-*.json, PHYSICS-*.json, CHEMISTRY-*.json), so
 * the tools, the ToolRegistry dispatch and the eval expectations cannot
 * drift apart silently.
 */
class AgentToolbeltTests {

    // ------------------------------------------------------- convert

    @Test
    fun `convert - speed mass pressure temperature energy exact pins`() {
        assertEquals("72 km/h = 20 m/s", UnitEngine.convert("72 km/h to m/s"))
        assertEquals(
            "5 kg = 11.02311311 lb",
            UnitEngine.convert("5 kg to lb"),
        )
        assertEquals("1 mi = 1609.344 m", UnitEngine.convert("1 mi to m"))
        assertEquals("1 atm = 101.325 kpa", UnitEngine.convert("1 atm to kpa"))
        assertEquals("100 c = 212 f", UnitEngine.convert("100 c to f"))
        assertEquals("32 f = 0 c", UnitEngine.convert("32 f to c"))
        assertEquals("1 ev = 1.602176634e-19 j", UnitEngine.convert("1 ev to j"))
        assertEquals("2.5 kwh = 9 mj", UnitEngine.convert("2.5 kwh to mj"))
    }

    @Test
    fun `convert - compound units and molar-mass style ratios`() {
        assertEquals("9.8 m/s2 = 9.8 m/s^2", UnitEngine.convert("9.8 m/s2 to m/s^2"))
        // g/mol -> mg/mmol is numerically 1:1 (both shrink by 1e-3)
        assertEquals("44.009 g/mol = 44.009 mg/mmol", UnitEngine.convert("44.009 g/mol to mg/mmol"))
        // plain g/mmol is a REAL 1000x shrink — dimensional analysis keeps it
        assertTrue(UnitEngine.convert("44.009 g/mol to g/mmol").contains("0.044009"))
    }

    @Test
    fun `convert - dimension mismatch is a hard error`() {
        val r = UnitEngine.convert("5 kg to m")
        assertTrue(r.startsWith("convert failed:"))
        assertTrue(r.contains("dimension mismatch"))
        val r2 = UnitEngine.convert("5 kg to k")
        assertTrue(r2.contains("temperature converts only to temperature"))
        val r3 = UnitEngine.convert("5 furlong to m")
        assertTrue(r3.contains("unknown unit"))
    }

    // ------------------------------------------------------- molar

    @Test
    fun `molar - molar mass and composition pins`() {
        val glucose = ChemistryTool.analyze("C6H12O6", null, null)
        assertEquals(
            "M(C6H12O6) = 180.156 g/mol\n" +
                "composition: C 40.00%, H 6.71%, O 53.28%",
            glucose,
        )
        assertTrue(ChemistryTool.analyze("H2O", null, null).contains("M(H2O) = 18.015 g/mol"))
        assertTrue(ChemistryTool.analyze("CaCO3", null, null).contains("= 100.086 g/mol"))
        assertTrue(ChemistryTool.analyze("CuSO4·5H2O", null, null).contains("= 249.677 g/mol"))
        assertTrue(ChemistryTool.analyze("NaCl", null, null).contains("= 58.440 g/mol"))
    }

    @Test
    fun `molar - gram and mole conversions`() {
        val g = ChemistryTool.analyze("H2O", "36.03", null)
        assertTrue(g.contains("36.03 g = 2 mol"))
        val m = ChemistryTool.analyze("NaCl", null, "2")
        assertTrue(m.contains("2 mol = 116.8795386 g"))
    }

    @Test
    fun `molar - hostile formulas fail with a clear message`() {
        // analyze() THROWS; the tool registry wraps it into "molar failed:" —
        // mirror the dispatch envelope here
        val r = runCatching { ChemistryTool.analyze("Zz9", null, null) }
            .getOrElse { e -> "molar failed: ${e.message}" }
        assertTrue(r.startsWith("molar failed:") && r.contains("unknown element"))
        val r2 = runCatching { ChemistryTool.analyze("(NaCl", null, null) }
            .getOrElse { e -> "molar failed: ${e.message}" }
        assertTrue(r2.startsWith("molar failed:"))
    }

    // ------------------------------------------------------- compute

    @Test
    fun `compute - assignments variables and prints`() {
        val r = ScriptEvaluator.run("r = 2^10\nprint(r / 4)")
        assertTrue(r.ok)
        assertEquals("256", r.output)
        val p = ScriptEvaluator.run("p = 1000\np = p * 1.05\np = p * 1.05\nprint(p)")
        assertEquals("1102.5", p.output)
        val c = ScriptEvaluator.run("a = 3\nb = 4\nprint(sqrt(a^2 + b^2))")
        assertEquals("5", c.output)
    }

    @Test
    fun `compute - constants cannot be shadowed`() {
        val r = ScriptEvaluator.run("pi = 42\nprint(pi)")
        assertTrue(r.ok)
        // pi stays the built-in 3.14159...; the assignment writes a dead var
        assertTrue(r.output.startsWith("3.14"))
    }

    @Test
    fun `compute - sandbox rejects non-grammar constructs`() {
        assertTrue(ScriptEvaluator.run("").let { !it.ok })
        assertTrue(ScriptEvaluator.run("x = 1").let { !it.ok }) // no print -> no output
        assertTrue(ScriptEvaluator.run("print(1/0)").let { !it.ok })
        assertTrue(ScriptEvaluator.run("open('x')").let { !it.ok })
        assertTrue(ScriptEvaluator.run("while True:").let { !it.ok })
        assertTrue(ScriptEvaluator.run("import os").let { !it.ok })
        val err = ScriptEvaluator.run("print(xxx)")
        assertFalse(err.ok)
        // evalOrNull collapses the typed failure to "cannot evaluate" —
        // the hostile input never leaks, and the line number is present
        assertTrue(err.output.contains("cannot evaluate"))
    }

    // ------------------------------------------------------- symbolic

    @Test
    fun `symbolic - derivative integrate expand evaluate pins`() {
        assertEquals(
            "derivative: 9x^2 - 2",
            SymbolicTool.run("derivative", "3x^3-2x+1", "x", null),
        )
        assertEquals("integral: x^2 + C", SymbolicTool.run("integrate", "2x", "x", null))
        assertEquals("expand: x^2 - 1", SymbolicTool.run("expand", "(x+1)(x-1)", "x", null))
        assertEquals(
            "expand: x^2 + 2x + 1",
            SymbolicTool.run("expand", "(x+1)^2", "x", null),
        )
        assertEquals("value: 25", SymbolicTool.run("evaluate", "x^2 + 9", "x", "4"))
    }

    @Test
    fun `symbolic - solve exact quadratic and cubic`() {
        assertEquals("solutions: [1, 2]", SymbolicTool.run("solve", "x^2-3x+2=0", "x", null))
        assertEquals(
            "solutions: [1, 2, 3]",
            SymbolicTool.run("solve", "x^3-6x^2+11x-6=0", "x", null),
        )
        assertEquals("solutions: [-1.5]", SymbolicTool.run("solve", "2x+3=0", "x", null))
        assertTrue(
            SymbolicTool.run("solve", "x^2+1=0", "x", null).contains("no real roots"),
        )
    }

    /**
     * 2026-12-07 zero-error review: a degree-1 equation with a MISSING
     * constant term (trim() drops the zero coefficient) used to hit
     * `-p[0]!!` and NPE — the user saw "symbolic failed: null" instead of
     * the correct x = 0. Also pins the degree-2 missing-constant path and
     * the deflated-Newton loop guard for the same shape.
     */
    @Test
    fun `symbolic - solve linear with zero constant term never NPEs`() {
        assertEquals("solutions: [0]", SymbolicTool.run("solve", "2x=0", "x", null))
        assertEquals("solutions: [0]", SymbolicTool.run("solve", "x=0", "x", null))
        assertEquals("solutions: [0, 2]", SymbolicTool.run("solve", "x*(x-2)=0", "x", null))
        assertEquals("solutions: [0]", SymbolicTool.run("solve", "x*(x-2)=x*(x+2)", "x", null))
    }

    @Test
    fun `symbolic - non-polynomial input fails closed`() {
        assertTrue(SymbolicTool.run("derivative", "sin(x)", "x", null).contains("unsupported symbol"))
        assertTrue(SymbolicTool.run("derivative", "x^0.5", "x", null).contains("exponent must be"))
        assertTrue(SymbolicTool.run("derivative", "1/x", "x", null).contains("not a polynomial"))
        assertTrue(SymbolicTool.run("solve", "x*y=1", "x", null).contains("unsupported symbol"))
        assertTrue(SymbolicTool.run("wrongop", "x", "x", null).contains("unknown op"))
    }

    // ------------------------------------------ FormulaEvaluator vars

    @Test
    fun `formula evaluator - variable scope with constant precedence`() {
        // NOTE: built-in constants (pi, e, c, g, h, kb, na, ...) ALWAYS win
        // over same-named variables, so the scope uses names that are not
        // in the constants table
        val vars = mapOf("r" to 3.0, "ht" to 10.0)
        assertEquals(
            2 * Math.PI * 3.0 * 10.0,
            FormulaEvaluator.evalOrNull("2*pi*r*ht", vars)!!,
            1e-9,
        )
        // constants win over same-named variables
        val shadow = mapOf("pi" to 42.0)
        assertEquals(Math.PI, FormulaEvaluator.evalOrNull("pi", shadow)!!, 1e-12)
        // unknown variable -> null (never a guessed answer)
        assertEquals(null, FormulaEvaluator.evalOrNull("q + 1", vars))
    }
}
