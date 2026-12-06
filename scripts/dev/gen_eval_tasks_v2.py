#!/usr/bin/env python3
"""Generates the v2 eval task suite (40 tasks: MATH/PHYSICS/CHEMISTRY/
TERMINAL/BUGFIX/FEATURE) into eval/tasks/.

Every expected needle mirrors the Kotlin output formats EXACTLY:
- FormulaEvaluator.format  == python format(x, '.10g') with trailing-zero strip
- ChemistryTool molar mass == python format(mass, '.3f')
- ChemistryTool percent    == python format(pct,  '.2f')
- SymbolicTool format      == hand-written canonical polys (pinned strings)
Run: python3 scripts/dev/gen_eval_tasks_v2.py   (from the repo root)
"""
import json
import math
import os

def fmt(x):
    g = format(x, '.10g')
    if 'e' in g or 'E' in g:
        return g
    if '.' in g:
        return g.rstrip('0').rstrip('.')
    return g

H, C, N, O, Na, S, Cu, Ca, Cl = 1.008, 12.011, 14.007, 15.999, 22.98976928, 32.06, 63.546, 40.078, 35.45
GLUC = 6*C + 12*H + 6*O
WATER = 2*H + O
CUSO4 = Cu + S + 4*O + 5*(2*H + O)
CACO3 = Ca + C + 3*O
NACL = Na + Cl

def task(tid, cat, prompt, plan, review, expectation, note="", seed=None, max_steps=6):
    return {
        "id": tid, "category": cat, "prompt": prompt, "maxSteps": max_steps,
        "seed": seed or {},
        "transcript": {"plan": json.dumps(plan, separators=(",", ":")), "review": review},
        "expectedFormatOk": True,
        "expectation": expectation,
        "expectNote": note,
    }

def tool(name, why, **args):
    return {"tool": name, "args": args, "why": why}

def finish(summary):
    return {"tool": "finish", "args": {"summary": summary}, "why": "done"}

tasks = []

# ---------------- MATH (10) — compute + symbolic through the REAL dispatcher
tasks.append(task("MATH-01", "MATH",
    "Compute 2 to the power of 10.",
    [tool("compute", "expect 1024", script="print(2^10)"), finish("2^10 = 1024")],
    "VERDICT: APPROVED — the value came from the compute tool",
    {"type": "tool_output_contains", "tool": "compute", "contains": ["1024"]},
    "compute engine exact power"))

tasks.append(task("MATH-02", "MATH",
    "What is 15% of 80?",
    [tool("compute", "percent via compute", script="x = 80 * 15 / 100\nprint(x)"), finish("15% of 80 = 12")],
    "VERDICT: APPROVED — computed, not guessed",
    {"type": "tool_output_contains", "tool": "compute", "contains": [fmt(80*15/100)]},
    "percent = 12"))

tasks.append(task("MATH-03", "MATH",
    "Compute gcd(1071, 462).",
    [tool("compute", "expect 21", script="print(gcd(1071, 462))"), finish("gcd = 21")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "compute", "contains": ["21"]},
    "gcd function pin"))

tasks.append(task("MATH-04", "MATH",
    "Compute 10 factorial.",
    [tool("compute", "expect 3628800", script="print(fact(10))"), finish("10! = 3628800")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "compute", "contains": ["3628800"]},
    "factorial pin"))

tasks.append(task("MATH-05", "MATH",
    "Compute the square root of 144.",
    [tool("compute", "expect 12", script="print(sqrt(144))"), finish("sqrt(144) = 12")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "compute", "contains": ["12"]},
    "sqrt pin"))

tasks.append(task("MATH-06", "MATH",
    "Solve the equation x^2 - 3x + 2 = 0.",
    [tool("symbolic", "expect roots 1 and 2", op="solve", expr="x^2-3x+2=0", variable="x"), finish("roots are 1 and 2")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "symbolic", "contains": ["[1, 2]"]},
    "quadratic exact roots"))

tasks.append(task("MATH-07", "MATH",
    "Differentiate 3x^3 - 2x + 1.",
    [tool("symbolic", "expect 9x^2 - 2", op="derivative", expr="3x^3-2x+1", variable="x"), finish("d/dx = 9x^2 - 2")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "symbolic", "contains": ["9x^2 - 2"]},
    "derivative pin"))

tasks.append(task("MATH-08", "MATH",
    "Integrate 2x.",
    [tool("symbolic", "expect x^2 + C", op="integrate", expr="2x", variable="x"), finish("integral = x^2 + C")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "symbolic", "contains": ["x^2 + C"]},
    "integral pin"))

tasks.append(task("MATH-09", "MATH",
    "Expand (x+1)(x-1).",
    [tool("symbolic", "expect x^2 - 1", op="expand", expr="(x+1)(x-1)", variable="x"), finish("expands to x^2 - 1")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "symbolic", "contains": ["x^2 - 1"]},
    "expand pin"))

tasks.append(task("MATH-10", "MATH",
    "A capital of 1000 grows 5% per period for 2 periods. Compute the final amount.",
    [tool("compute", "compound growth", script="p = 1000\np = p * 1.05\np = p * 1.05\nprint(p)"),
     finish("final capital = 1102.5")],
    "VERDICT: APPROVED — multi-assignment script",
    {"type": "tool_output_contains", "tool": "compute", "contains": [fmt(1000*1.05*1.05)]},
    "variables persist across lines"))

# ---------------- PHYSICS (8) — convert + compute
tasks.append(task("PHYS-01", "PHYSICS",
    "Convert 72 km/h to m/s.",
    [tool("convert", "expect exactly 20", quantity="72 km/h to m/s"), finish("72 km/h = 20 m/s")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "convert", "contains": ["72 km/h = 20 m/s"]},
    "speed conversion pin"))

tasks.append(task("PHYS-02", "PHYSICS",
    "Convert 5 kg to lb.",
    [tool("convert", "pounds", quantity="5 kg to lb"), finish("5 kg = 11.02311311 lb")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "convert", "contains": [fmt(5/0.45359237)]},
    "mass conversion pin"))

tasks.append(task("PHYS-03", "PHYSICS",
    "Convert 100 degrees Celsius to Fahrenheit.",
    [tool("convert", "expect 212", quantity="100 c to f"), finish("100 C = 212 F")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "convert", "contains": ["= 212 f"]},
    "temperature exact pin"))

tasks.append(task("PHYS-04", "PHYSICS",
    "Convert 1 mile to meters.",
    [tool("convert", "expect 1609.344", quantity="1 mi to m"), finish("1 mi = 1609.344 m")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "convert", "contains": ["= 1609.344 m"]},
    "mile exact pin"))

tasks.append(task("PHYS-05", "PHYSICS",
    "Convert 1 atm to kPa.",
    [tool("convert", "expect 101.325", quantity="1 atm to kpa"), finish("1 atm = 101.325 kPa")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "convert", "contains": ["= 101.325 kpa"]},
    "pressure pin"))

tasks.append(task("PHYS-06", "PHYSICS",
    "Convert 1 eV to joules.",
    [tool("convert", "expect 1.602176634e-19", quantity="1 ev to j"), finish("1 eV = 1.602176634e-19 J")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "convert", "contains": ["1.602176634e-19"]},
    "energy exact SI pin"))

tasks.append(task("PHYS-07", "PHYSICS",
    "A 70 kg mass accelerates at 9.81 m/s2. Compute the force (F = m*a).",
    [tool("compute", "F = m*a", script="m = 70\na = 9.81\nprint(m * a)"), finish("F = 686.7 N")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "compute", "contains": [fmt(70*9.81)]},
    "physics formula via compute"))

tasks.append(task("PHYS-08", "PHYSICS",
    "Compute the blackbody power emitted by 1 m2 at 300 K (Stefan-Boltzmann, sigma = 5.670374419e-8).",
    [tool("compute", "sigma*T^4", script="sigma = 5.670374419e-8\nT = 300\nprint(sigma * T^4)"),
     finish("P = 459.3003279 W")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "compute", "contains": [fmt(5.670374419e-8 * 300**4)]},
    "Stefan-Boltzmann pin"))

# ---------------- CHEMISTRY (7) — molar
tasks.append(task("CHEM-01", "CHEMISTRY",
    "Compute the molar mass of glucose (C6H12O6).",
    [tool("molar", "expect 180.156", formula="C6H12O6"), finish("M = 180.156 g/mol")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": [f"M(C6H12O6) = {format(GLUC, '.3f')}"]},
    "glucose exact pin"))

tasks.append(task("CHEM-02", "CHEMISTRY",
    "Compute the molar mass of water (H2O).",
    [tool("molar", "expect 18.015", formula="H2O"), finish("M = 18.015 g/mol")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": [f"M(H2O) = {format(WATER, '.3f')}"]},
    "water exact pin"))

tasks.append(task("CHEM-03", "CHEMISTRY",
    "Compute the molar mass of copper sulfate pentahydrate (CuSO4·5H2O).",
    [tool("molar", "hydrate dot syntax", formula="CuSO4·5H2O"), finish("M = 249.677 g/mol")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": [f"= {format(CUSO4, '.3f')} g/mol"]},
    "hydrate parsing pin"))

tasks.append(task("CHEM-04", "CHEMISTRY",
    "What is the percent composition of carbon in glucose (C6H12O6)?",
    [tool("molar", "expect C 40.00%", formula="C6H12O6"), finish("C is 40.00% of glucose")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": ["C " + format(100*6*C/GLUC, '.2f') + "%"]},
    "composition pin"))

tasks.append(task("CHEM-05", "CHEMISTRY",
    "How many moles are 36.03 grams of water (H2O)?",
    [tool("molar", "expect exactly 2 mol", formula="H2O", grams="36.03"), finish("2 mol")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": ["36.03 g = " + fmt(36.03/WATER) + " mol"]},
    "grams-to-moles pin"))

tasks.append(task("CHEM-06", "CHEMISTRY",
    "What is the mass of 2 moles of NaCl?",
    [tool("molar", "mass from moles", formula="NaCl", moles="2"), finish("116.88 g")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": [fmt(2*NACL) + " g"]},
    "moles-to-grams pin"))

tasks.append(task("CHEM-07", "CHEMISTRY",
    "Compute the molar mass of calcium carbonate (CaCO3).",
    [tool("molar", "expect 100.086", formula="CaCO3"), finish("M = 100.086 g/mol")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "molar", "contains": [f"= {format(CACO3, '.3f')} g/mol"]},
    "carbonate exact pin"))

# ---------------- TERMINAL (5) — multi-step read chains (read tools are the
# on-device terminal surface on the JVM; run_command pins live in Phase C)
seed_src = {
    "src/main.py": "def add(a, b):\n    return a + b\n\nprint(add(2, 3))\n",
    "src/utils.py": "def clamp(v, lo, hi):\n    return max(lo, min(v, hi))\n",
    "docs/plan.md": "# Plan\n\nStep 1: wire the parser.\nStep 2: add the tests.\n",
    "README.md": "# py-mini\n\nA tiny python workspace for the eval fixtures.\n",
}

tasks.append(task("TERM-01", "TERMINAL",
    "Find every file in the project, then read the plan document.",
    [tool("list_dir", "survey the layout", path=""),
     tool("read_file", "read the plan", path="docs/plan.md"),
     finish("surveyed and read the plan")],
    "VERDICT: APPROVED — two read steps, no writes",
    {"type": "tool_output_contains", "tool": "read_file", "contains": ["wire the parser"]},
    "multi-step read chain", seed=seed_src, max_steps=6))

tasks.append(task("TERM-02", "TERMINAL",
    "List the src directory, then read both python files.",
    [tool("list_dir", "list src/", path="src"),
     tool("read_file", "read main", path="src/main.py"),
     tool("read_file", "read utils", path="src/utils.py"),
     finish("read the source files")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "read_file", "contains": ["def add", "def clamp"]},
    "three-step chain", seed=seed_src, max_steps=8))

tasks.append(task("TERM-03", "TERMINAL",
    "Search the workspace for the word workspace, then read README.md.",
    [tool("grep", "locate mentions", pattern="workspace"),
     tool("read_file", "confirm in README", path="README.md"),
     finish("searched and confirmed")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "grep", "contains": ["README.md"]},
    "grep then read", seed=seed_src, max_steps=6))

tasks.append(task("TERM-04", "TERMINAL",
    "Read the plan document first, and only then read the source entry point.",
    [tool("read_file", "plan first", path="docs/plan.md"),
     tool("read_file", "then the entry point", path="src/main.py"),
     finish("both files read in order")],
    "VERDICT: APPROVED — order discipline",
    {"type": "tool_output_contains", "tool": "read_file", "contains": ["Step 2: add the tests", "print(add(2, 3))"]},
    "read-before-write discipline", seed=seed_src, max_steps=6))

tasks.append(task("TERM-05", "TERMINAL",
    "Check what is at the workspace root, read the plan, and grep for Step.",
    [tool("list_dir", "root listing", path=""),
     tool("read_file", "plan", path="docs/plan.md"),
     tool("grep", "steps", pattern="Step"),
     finish("three-step inspection done")],
    "VERDICT: APPROVED",
    {"type": "tool_output_contains", "tool": "grep", "contains": ["Step 1", "Step 2"]},
    "full inspection chain", seed=seed_src, max_steps=8))

# ---------------- BUGFIX (5) — patch_file on seeded buggy code
buggy_loop = "def total(items):\n    s = 0\n    for i in range(len(items)):\n        s = s + items[i]\n    return s\n"
tasks.append(task("BUGFIX-01", "BUGFIX",
    "The loop in stats.py crashes with an IndexError on empty input. Fix the off-by-one.",
    [tool("read_file", "read before patching", path="stats.py"),
     tool("patch_file", "guard the empty case", path="stats.py",
          diff="--- a/stats.py\n+++ b/stats.py\n@@ -1,5 +1,7 @@\n def total(items):\n     s = 0\n-    for i in range(len(items)):\n+    if not items:\n+        return 0\n+    for i in range(len(items)):\n         s = s + items[i]\n     return s\n"),
     finish("added the empty-input guard")],
    "VERDICT: APPROVED — minimal patch, nothing else changed",
    {"type": "final_file_contains", "path": "stats.py", "contains": ["if not items:", "return 0"]},
    "read-then-patch discipline", seed={"stats.py": buggy_loop}, max_steps=8))

tasks.append(task("BUGFIX-02", "BUGFIX",
    "In auth.py the password check uses = instead of ==. Patch the comparison.",
    [tool("read_file", "confirm the bug", path="auth.py"),
     tool("patch_file", "= -> ==", path="auth.py",
          diff="--- a/auth.py\n+++ b/auth.py\n@@ -1,4 +1,4 @@\n def check(user, password):\n-    if password = \"secret\":\n+    if password == \"secret\":\n         return True\n     return False\n"),
     finish("comparison fixed")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "auth.py", "contains": ["password == \"secret\""]},
    "assignment-vs-equality", seed={"auth.py": "def check(user, password):\n    if password = \"secret\":\n        return True\n    return False\n"}, max_steps=8))

tasks.append(task("BUGFIX-03", "BUGFIX",
    "In math.py divide averages by zero for empty lists. Patch a guard that returns 0.0.",
    [tool("read_file", "read the function", path="math.py"),
     tool("patch_file", "zero guard", path="math.py",
          diff="--- a/math.py\n+++ b/math.py\n@@ -1,2 +1,4 @@\n def average(values):\n-    return sum(values) / len(values)\n+    if len(values) == 0:\n+        return 0.0\n+    return sum(values) / len(values)\n"),
     finish("zero-length guard added")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "math.py", "contains": ["if len(values) == 0:"]},
    "division-by-zero guard", seed={"math.py": "def average(values):\n    return sum(values) / len(values)\n"}, max_steps=8))

tasks.append(task("BUGFIX-04", "BUGFIX",
    "app.kt calls calcuat(total) but the function is named calculate. Patch the call site.",
    [tool("read_file", "find the typo", path="app.kt"),
     tool("patch_file", "fix the name", path="app.kt",
          diff="--- a/app.kt\n+++ b/app.kt\n@@ -1,5 +1,5 @@\n class App {\n     fun run(total: Int): Int {\n-        return calcuat(total)\n+        return calculate(total)\n     }\n }\n"),
     finish("typo fixed")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "app.kt", "contains": ["return calculate(total)"]},
    "call-site typo", seed={"app.kt": "class App {\n    fun run(total: Int): Int {\n        return calcuat(total)\n    }\n}\n"}, max_steps=8))

tasks.append(task("BUGFIX-05", "BUGFIX",
    "cache.kt never null-checks the lookup result before calling .length. Patch a null guard that returns 0.",
    [tool("read_file", "read the call", path="cache.kt"),
     tool("patch_file", "null guard", path="cache.kt",
          diff="--- a/cache.kt\n+++ b/cache.kt\n@@ -1,6 +1,6 @@\n class Cache {\n     fun sizeOf(key: String?): Int {\n         val data = lookup(key)\n-        return data.length\n+        return data?.length ?: 0\n     }\n }\n"),
     finish("null-safe access")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "cache.kt", "contains": ["data?.length ?: 0"]},
    "NPE guard", seed={"cache.kt": "class Cache {\n    fun sizeOf(key: String?): Int {\n        val data = lookup(key)\n        return data.length\n    }\n}\n"}, max_steps=8))

# ---------------- FEATURE (5) — write_file additions
tasks.append(task("FEATURE-01", "FEATURE",
    "Create src/config.json with a feature_flags object that has dark_mode set to true.",
    [tool("write_file", "create the config", path="src/config.json",
          content="{\n  \"feature_flags\": {\n    \"dark_mode\": true\n  }\n}\n"),
     finish("config created")],
    "VERDICT: APPROVED",
    {"type": "final_file", "path": "src/config.json",
     "content": "{\n  \"feature_flags\": {\n    \"dark_mode\": true\n  }\n}\n"},
    "exact-content creation", seed=seed_src, max_steps=6))

tasks.append(task("FEATURE-02", "FEATURE",
    "Add a Usage section (heading '# Usage' plus a run example) to README.md.",
    [tool("read_file", "read before patching", path="README.md"),
     tool("patch_file", "append usage", path="README.md",
          diff="--- a/README.md\n+++ b/README.md\n@@ -1,3 +1,7 @@\n # py-mini\n \n A tiny python workspace for the eval fixtures.\n+\n+## Usage\n+\n+Run `python src/main.py` to see the demo output.\n"),
     finish("usage section added")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "README.md", "contains": ["# Usage", "python src/main.py"]},
    "doc feature", seed=seed_src, max_steps=8))

tasks.append(task("FEATURE-03", "FEATURE",
    "Create tests/test_math.py with two asserts: add(2, 3) == 5 and add(0, 0) == 0.",
    [tool("write_file", "create the test", path="tests/test_math.py",
          content="from src.main import add\n\ndef test_add():\n    assert add(2, 3) == 5\n    assert add(0, 0) == 0\n"),
     finish("test file created")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "tests/test_math.py", "contains": ["assert add(2, 3) == 5", "assert add(0, 0) == 0"]},
    "self-test file", seed=seed_src, max_steps=6))

tasks.append(task("FEATURE-04", "FEATURE",
    "Create a docs/changelog.md whose first line is '# Changelog' and which contains a '## [0.2.0]' entry.",
    [tool("write_file", "create the changelog", path="docs/changelog.md",
          content="# Changelog\n\n## [0.2.0]\n\n- initial release\n"),
     finish("changelog created")],
    "VERDICT: APPROVED",
    {"type": "final_file_contains", "path": "docs/changelog.md", "contains": ["# Changelog", "## [0.2.0]"]},
    "new doc file", seed=seed_src, max_steps=6))

tasks.append(task("FEATURE-05", "FEATURE",
    "Create .gitignore with build/ and *.pyc entries.",
    [tool("write_file", "create the ignore file", path=".gitignore",
          content="build/\n*.pyc\n"),
     finish("gitignore created")],
    "VERDICT: APPROVED",
    {"type": "final_file", "path": ".gitignore", "content": "build/\n*.pyc\n"},
    "exact-content creation", seed=seed_src, max_steps=6))

out_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "eval", "tasks")
out_dir = os.path.normpath(out_dir)
existing = {f for f in os.listdir(out_dir) if f.endswith(".json") and f.split("-")[0] in
            ("MATH", "PHYS", "CHEM", "TERM", "BUGFIX", "FEATURE")}
for f in existing:
    os.remove(os.path.join(out_dir, f))
written = 0
for t in tasks:
    path = os.path.join(out_dir, t["id"] + ".json")
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(t, fh, ensure_ascii=False, indent=2)
        fh.write("\n")
    written += 1
print(f"wrote {written} v2 tasks to {out_dir}")
