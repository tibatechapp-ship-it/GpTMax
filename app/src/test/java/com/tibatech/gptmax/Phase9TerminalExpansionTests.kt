package com.tibatech.gptmax

import com.tibatech.gptmax.core.guardrails.CommandIsolation
import com.tibatech.gptmax.core.guardrails.CommandSandbox
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Phase 9 (2026-12-05 field report: "expand the terminal commands —
 * professional"): the validator grew from 23 to 50+ read-only binaries and
 * from "bare names only" to traversal-proof RELATIVE paths, so allowlisted
 * commands operate on the read-only workspace snapshot. These tests pin
 * BOTH directions: the new capability passes, and every hole that would
 * write, spawn, traverse or leak is still denied.
 */
class Phase9TerminalExpansionTests {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun allowed(cmd: String) {
        val v = CommandIsolation.validate(cmd)
        assertTrue("expected ALLOWED: '$cmd' -> $v", v is CommandIsolation.Verdict.Allowed)
    }

    private fun denied(cmd: String) {
        val v = CommandIsolation.validate(cmd)
        assertTrue("expected DENIED: '$cmd' -> $v", v is CommandIsolation.Verdict.Denied)
    }

    // ------------------------------------------------------ expanded allowlist

    @Test
    fun `newly allowlisted inspection binaries pass`() {
        allowed("find . -name '*.kt'")
        allowed("sed -n '1,30p' README.md")
        allowed("sed s/old/new/g file.txt")
        allowed("nl -ba src/Main.kt")
        allowed("tac file.txt")
        allowed("rev file.txt")
        allowed("strings libapp.so")
        allowed("xxd -l 64 header.bin")
        allowed("od -c dump.bin")
        allowed("sha1sum release.apk")
        allowed("sha512sum build.gradle")
        allowed("cksum data.bin")
        allowed("cmp a.txt b.txt")
        allowed("comm -12 sorted1 sorted2")
        allowed("basename app/src/Main.kt")
        allowed("dirname app/src/Main.kt")
        allowed("realpath --relative-to=. src")
        allowed("readlink -f link.txt")
        allowed("fold -w 80 long.txt")
        allowed("fmt -w 72 notes.md")
        allowed("expand -t 4 code.py")
        allowed("paste col1.txt col2.txt")
        allowed("seq 1 10")
        allowed("expr 2 + 2")
        allowed("iconv -f utf-8 -t ascii in.txt")
    }

    @Test
    fun `device diagnostics binaries pass`() {
        allowed("uname -a")
        allowed("nproc")
        allowed("uptime")
        allowed("free -m")
        allowed("df -h")
        allowed("du -sh .")
        allowed("ps -A")
        // 2026-12-06 security review: `env` REMOVED from the allowlist —
        // the validator only inspects argv[0], so `env sh -c <script>`
        // smuggled a full shell (with ${IFS} word-splitting inside one
        // token) past every path/substitution guard = sandbox escape.
        denied("env")
        denied("env sh -c id")
        denied("env rm x")
        denied("env toybox ls")
        denied("env sh -c rm${'$'}{IFS}-rf${'$'}{IFS}/data")
        allowed("printenv PATH")
        allowed("id")
        allowed("groups")
        allowed("whoami")
        allowed("hostname")
        allowed("which toybox")
        allowed("date +%s")
        allowed("printf '%s\\n' line")
    }

    // ------------------------------------------------------ relative paths (the snapshot)

    @Test
    fun `relative paths with slashes are allowed`() {
        allowed("grep -rn TODO app/src")
        allowed("cat app/src/main/MainActivity.kt")
        allowed("wc -l src/main/java/App.kt")
        allowed("ls -R src")
        allowed("head -50 docs/guide.md")
        allowed("grep -rn --include='*.kt' fun .")
        allowed("diff old/README.md new/README.md")
    }

    @Test
    fun `absolute paths home expansion and traversal stay denied`() {
        denied("cat /data/data/com.app/files/db.sqlite")
        denied("ls /system/bin")
        denied("cat ~/secrets.txt")
        denied("cat ../../app-private/file.txt")
        denied("grep -r secret ../..")
        denied("cat a/../b.txt")
        denied("ls ..")
        denied("grep --include=src/x.kt TODO .") // long flag carrying a path
    }

    @Test
    fun `backslashes in arguments are inert not forbidden`() {
        // argv runs without a shell: '\' has no escape/separator semantics,
        // so printf escapes stay usable (only the binary name denies '\').
        allowed("printf '%s\\n' line")
        allowed("echo C:\\temp")
    }

    // ------------------------------------------------------ write-flag guards

    @Test
    fun `write-capable flags of allowlisted binaries are denied`() {
        denied("sed -i s/a/b/ file.txt")
        denied("sed --in-place s/a/b/ file.txt")
        denied("sed -i.bak s/a/b/ file.txt")
        denied("sort -o out.txt in.txt")
        denied("sort --output=out.txt in.txt")
        denied("find . -delete")
        denied("find . -exec rm {} \\;")
        denied("find . -execdir cat {} \\;")
        denied("find . -ok rm {} \\;")
        denied("find . -fprint out.txt")
        denied("find . -fprintf out.txt %p")
        denied("iconv -o out.txt -f utf-8 -t ascii in.txt")
        denied("iconv --output=out.txt -f utf-8 -t ascii in.txt")
    }

    @Test
    fun `read flags that merely LOOK like guards still pass`() {
        allowed("find . -name '*.kt' -type f")
        allowed("sed -n 5p file.txt")
        allowed("sort -r -n numbers.txt")
        allowed("sort -t, -k2 table.csv")
        allowed("iconv -f utf-8 -t utf-8 arabic.txt")
    }

    // ------------------------------------------------------ the old walls hold

    @Test
    fun `mutation spawn and injection stay denied`() {
        denied("rm -rf /")
        denied("curl http://example.com")
        denied("sh -c id")
        denied("awk '{system(\"id\")}' f")
        denied("xargs rm < list.txt")
        denied("tee /data/local/tmp/x")
        denied("patch -p0 < fix.diff")
        denied("echo a\nrm -rf x")
        denied("grep `id` file.txt")
        denied("grep \$(echo hi) file")
        denied("/system/bin/ls")
        denied("./ls -la")
        denied("   ")
    }

    // ------------------------------------------------------ end-to-end with the snapshot

    /**
     * The sandbox `prepare` hook drops the read-only workspace snapshot
     * into the fresh scratch cwd — a real child process can now SEE the
     * project files through the validator's relative-path rules.
     */
    @Test
    fun `sandboxed command sees the seeded snapshot`() {
        val root = tmp.newFolder("sandbox-root9")
        val r = CommandSandbox.execute(
            argv = listOf("ls", "-R", "."),
            sandboxRoot = root,
            prepare = { scratch ->
                File(scratch, "app/src").mkdirs()
                File(scratch, "app/src/App.kt").writeText("class App\n")
                File(scratch, "README.md").writeText("# Demo\n")
            },
        )
        assertEquals(0, r.exitCode)
        assertTrue("App.kt must be visible: '${r.output}'", r.output.contains("App.kt"))
        assertTrue(r.output.contains("README.md"))
    }

    @Test
    fun `a failing prepare never aborts the command`() {
        val root = tmp.newFolder("sandbox-root9b")
        val r = CommandSandbox.execute(
            argv = listOf("echo", "still-alive"),
            sandboxRoot = root,
            prepare = { throw IllegalStateException("seed exploded") },
        )
        assertEquals(0, r.exitCode)
        assertTrue(r.output.contains("still-alive"))
    }

    @Test
    fun `grep over the snapshot finds real content`() {
        val root = tmp.newFolder("sandbox-root9c")
        val r = CommandSandbox.execute(
            argv = listOf("grep", "-rn", "TODO", "app/src"),
            sandboxRoot = root,
            prepare = { scratch ->
                File(scratch, "app/src").mkdirs()
                File(scratch, "app/src/App.kt").writeText("class App {\n  // TODO: wire the engine\n}\n")
            },
        )
        assertEquals(0, r.exitCode)
        assertTrue(r.output.contains("TODO: wire the engine"))
    }
}
