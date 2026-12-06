package com.tibatech.gptmax.core.guardrails

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Sandbox validator for the `run_command` tool.
 *
 * Commands run only after explicit user approval (the tool is marked
 * isWrite, so the ApprovalGate always asks first), and only when they pass
 * this allowlist scan. Execution itself is isolated: bare-environment
 * process, pinned scratch working directory, hard timeout and output cap.
 *
 * Pure Kotlin: unit-testable on the JVM without Android.
 *
 * Phase 1 (data-safety lockdown, external review):
 * - Path-argument isolation: the sandbox pins cwd to an empty scratch
 *   directory, but nothing before now stopped `cat ../../data/x` from
 *   REACHING outside it.
 * - Bounded output: [readBounded] is the only sanctioned way to consume a
 *   process stream — never readBytes() the raw stream, which blocks forever
 *   (or exhausts memory) when a process never closes stdout.
 *
 * Phase 9 (2026-12-05 field report: "expand the terminal commands —
 * professional"). Three changes, each strictly contained:
 *
 * 1. ALLOWLIST 23 -> 50+ read-only binaries: the inspection half of toybox
 *    (find/sed -n/nl/tac/rev/xxd/od/strings/iconv/ps/uname/nproc/free/…).
 *    Binaries that can spawn processes (awk `system()`, xargs), mutate
 *    state (tee/touch/patch/dd) or touch the network stay absent — see the
 *    FLAG_GUARDS table for the per-binary flags that WOULD write and are
 *    denied (sed -i, sort -o, find -exec/-delete, iconv --output).
 * 2. RELATIVE-PATH ARGUMENTS. Phase 1 denied every '/' so commands could
 *    only see bare names in an EMPTY scratch dir — `grep TODO App.kt` could
 *    never find anything. The scratch dir now holds a READ-ONLY SNAPSHOT of
 *    the workspace (core/agent/WorkspaceMirror), so '/' arguments are the
 *    point: they are allowed, under a traversal-proof rule — the binary
 *    itself stays a bare name, absolute paths ('/…'), home expansions
 *    ('~/…'), backslashes, '..' SEGMENTS and '--flag=/path' forms are all
 *    denied, and the mirror contains only SensitivePaths-filtered plain
 *    files (never symlinks) written by the app itself.
 * 3. Shell-substitution denial and the injection guard are unchanged: no
 *    shell, FORBIDDEN_CHARS on the raw string, $( / <( denied.
 */
object CommandIsolation {

    /**
     * Read-only inspection binaries available via toybox on Android.
     * Grouped by purpose; everything that can spawn, write or phone home
     * is deliberately absent.
     */
    val ALLOWED_BINARIES = setOf(
        // — workspace listing & navigation —
        "ls", "pwd", "find", "stat", "du", "df", "file", "which",
        // — identity / device diagnostics (bare env: PATH+HOME only) —
        // 2026-12-06 security review: "env" was REMOVED — the validator only
        // checks argv[0], and `env sh -c <script>` (with \${IFS} word-splitting
        // inside the single token) smuggled a full shell past every path and
        // substitution guard = sandbox escape. `printenv` covers inspection.
        "whoami", "id", "groups", "hostname", "uname", "nproc", "uptime",
        "free", "printenv", "ps", "date",
        // — reading text —
        "cat", "head", "tail", "nl", "tac", "rev", "fold", "fmt", "expand",
        "paste", "strings", "od", "xxd", "base64", "iconv", "wc",
        // — searching & comparing —
        "grep", "diff", "cmp", "comm", "cksum",
        "md5sum", "sha1sum", "sha256sum", "sha512sum",
        // — stdout-only transforms —
        "sort", "uniq", "cut", "tr", "sed", "seq", "expr",
        "basename", "dirname", "realpath", "readlink",
        "echo", "printf",
    )

    /**
     * Phase 9: per-binary WRITE-CAPABLE flags, denied by prefix match
     * (prefix coverage: `-exec` catches `-execdir`; `-ok` catches `-okdir`;
     * `-fprint` catches `-fprint0` and `-fprintf`). Everything in this
     * table would create/modify a file or run a child process — the whole
     * tool is read-only, so they never pass, even though the BINARY is
     * allowlisted.
     */
    private val FLAG_GUARDS: Map<String, Set<String>> = mapOf(
        "sed" to setOf("-i", "--in-place", "-c"),
        "sort" to setOf("-o", "--output"),
        "iconv" to setOf("--output", "-o"),
        "find" to setOf("-exec", "-ok", "-delete", "-fprint"),
    )

    sealed class Verdict {
        data class Allowed(val argv: List<String>) : Verdict()
        data class Denied(val reason: String) : Verdict()
    }

    private const val MAX_TOKENS = 64
    private const val MAX_TOKEN_LENGTH = 4_096
    private val FORBIDDEN_CHARS = charArrayOf('\n', '\r', '\u0000', '`')
    /**
     * Phase 4 defense-in-depth: commands run WITHOUT a shell, so shell
     * substitution syntax is inert today — but it is also never a
     * legitimate input for the read-only allowlist. Denying it here keeps
     * the validator honest if the execution path ever changes.
     */
    private val FORBIDDEN_SUBSTRINGS = listOf("$(", "<(")
    private val WHITESPACE = Regex("\\s+")

    fun validate(raw: String): Verdict {
        // Injection guard runs on the RAW string first: splitting on
        // whitespace would otherwise launder newlines/CRs into argument
        // separators instead of denying them (caught by CommandIsolationTest).
        if (raw.any { it in FORBIDDEN_CHARS }) {
            return Verdict.Denied("forbidden character in command")
        }
        for (s in FORBIDDEN_SUBSTRINGS) {
            if (s in raw) {
                return Verdict.Denied("shell substitution is not available (commands run without a shell)")
            }
        }
        val argv = raw.trim().split(WHITESPACE).filter { it.isNotBlank() }
        if (argv.isEmpty()) return Verdict.Denied("empty command")
        if (argv.size > MAX_TOKENS) return Verdict.Denied("too many arguments (${argv.size})")
        val binary = argv[0]
        if (binary.contains('/') || binary.contains('\\')) {
            return Verdict.Denied("binary must be a bare name, got: $binary")
        }
        if (binary.lowercase() !in ALLOWED_BINARIES) {
            return Verdict.Denied("binary not allowlisted: $binary")
        }

        // Phase 9: write-capable flags of allowlisted binaries are denied
        // by prefix (the tool contract is strictly read-only).
        FLAG_GUARDS[binary.lowercase()]?.let { guards ->
            for (token in argv.drop(1)) {
                val guard = guards.firstOrNull { token == it || token.startsWith(it) }
                if (guard != null) {
                    return Verdict.Denied(
                        "flag '$token' can write or spawn ('$binary' stays read-only)",
                    )
                }
            }
        }

        // 2026-12-07 security review (HIGH): sed's DSL embeds FILENAMES
        // inside the script text — toybox sed parses `w FILE`, `r FILE`,
        // `W FILE` and the `s///w FILE` flag, taking everything after the
        // letter (zero-or-more spaces skipped) as the path (verified against
        // toybox sed.c). A token like `w/data/.../file` carries an ABSOLUTE
        // path that none of the argv-prefix rules below can see (the token
        // starts with 'w', not '/'). Every script must pass the walker.
        if (binary.lowercase() == "sed") {
            var expectScript = false
            var scriptSeen = false
            for (token in argv.drop(1)) {
                val t = token.removeSurrounding("'").removeSurrounding("\"")
                when {
                    expectScript -> {
                        if (!isSafeSedScript(t)) return Verdict.Denied(sedScriptReason(token))
                        expectScript = false
                    }
                    // Script FILES bypass script validation entirely (the
                    // file's CONTENT is never argv) — denied outright.
                    t == "-f" || t.startsWith("-f") ||
                        t == "--file" || t.startsWith("--file=") || t.startsWith("--file") -> {
                        return Verdict.Denied(
                            "sed script files are not allowed — pass the script inline",
                        )
                    }
                    t == "-e" -> expectScript = true
                    t.startsWith("-e") && t.length > 2 -> {
                        if (!isSafeSedScript(t.drop(2))) return Verdict.Denied(sedScriptReason(token))
                    }
                    t.startsWith("--expression=") -> {
                        if (!isSafeSedScript(t.dropAfterFirst('='))) {
                            return Verdict.Denied(sedScriptReason(token))
                        }
                    }
                    t.startsWith("-") -> Unit // other flags: -n, -E, --quiet… (flag-guarded above)
                    !scriptSeen -> {
                        // First positional argument IS the script.
                        scriptSeen = true
                        if (!isSafeSedScript(t)) return Verdict.Denied(sedScriptReason(token))
                    }
                    else -> Unit // remaining positionals are input files
                }
            }
            if (expectScript) {
                return Verdict.Denied("-e requires an inline sed script argument")
            }
        }

        for (token in argv) {
            if (token.length > MAX_TOKEN_LENGTH) return Verdict.Denied("argument too long")
            if (FORBIDDEN_CHARS.any { it in token }) {
                return Verdict.Denied("forbidden character in argument")
            }
            // Phase 9 rule A17: commands run WITHOUT a shell, so a quoted
            // argument reaches toybox literally — "sed -n '1,30p' f" would
            // make toybox parse '1,30p' as a range including the quotes.
            // Strip surrounding quotes for the PATH RULES only (the raw
            // token is still what gets executed as argv).
            val bare = token.removeSurrounding("'").removeSurrounding("\"")
            // NOTE: backslashes in ARGUMENTS are inert by construction —
            // argv is executed directly with no shell, so '\\' is a literal
            // filename character with no escape or separator semantics
            // (printf '%s\n' escapes therefore stay usable). Only the
            // binary name keeps its backslash denial.
            // Phase 9 traversal-proof path rule. Relative paths are the
            // POINT (commands address the read-only workspace snapshot):
            //   - absolute paths and home expansions cannot exist in the
            //     snapshot and would only reach app-private storage;
            //   - a '..' SEGMENT would escape the scratch cwd upwards —
            //     denied in every token (a rare sed script containing a
            //     literal '..' segment is the accepted false positive);
            //   - long flags carrying paths ('--output=/etc/x') die here
            //     even when the binary itself has no dedicated guard.
            if (bare.startsWith('/')) {
                return Verdict.Denied("absolute paths are not allowed — use a path relative to the workspace snapshot")
            }
            if (bare.startsWith('~')) {
                return Verdict.Denied("'~' paths are not allowed — use a path relative to the workspace snapshot")
            }
            if (bare.startsWith("--") && bare.contains('/')) {
                return Verdict.Denied("flags cannot carry paths ('$token') — pass the path as an argument")
            }
            // 2026-12-07 security review (HIGH): toybox accepts ATTACHED values
            // for argument-taking short flags (lib/args.c: "Handle -xblah and
            // -x blah") — `grep -f/data/.../db` smuggles an absolute path past
            // every prefix rule (the token starts with '-', not '/'). Any
            // single-dash token carrying '/' is denied, EXCEPT the delimiter
            // idiom `-d/` / `-t/` (one flag char + one slash = '/' used as the
            // delimiter itself for cut/paste).
            if (bare.startsWith("-") && !bare.startsWith("--") && bare.contains('/')) {
                if (!Regex("^-[a-zA-Z]/$").matches(bare)) {
                    return Verdict.Denied(
                        "attached flag values cannot carry paths ('$token')",
                    )
                }
            }
            if (bare.split('/').any { it == ".." }) {
                return Verdict.Denied("parent traversal ('..') is not allowed — paths are relative to the workspace snapshot")
            }
        }
        return Verdict.Allowed(argv)
    }

    /**
     * 2026-12-07 security review: safe-sed-script walker. Allows only sed
     * commands that CANNOT touch a file or spawn a process — `r`, `w`, `W`
     * (file primitives) and `e` (shell execution) are denied; the `s///w`
     * write-file flag and the `e` flag are denied inside substitutions; `-f`
     * script files are denied at the call site. Addresses, substitutions,
     * transliterations, text commands, labels and block braces are walked;
     * ANY unrecognized construct is denied (fail-closed).
     */
    private fun isSafeSedScript(script: String): Boolean {
        val n = script.length
        var i = 0

        /** Skips a delimited section starting after the opening delimiter. */
        fun skipSection(start: Int, delim: Char): Int {
            var j = start
            while (j < n && (script[j] != delim || (j > 0 && script[j - 1] == '\\'))) j++
            return if (j < n) j + 1 else -1
        }

        while (i < n) {
            val c = script[i]
            when {
                c.isWhitespace() || c == ';' -> i++
                c.isDigit() || c == '$' || c == ',' || c == '!' ||
                    c == '+' || c == '-' || c == '~' -> i++
                c == '{' || c == '}' -> i++
                c == '#' -> return false // comments hide commands — deny outright
                c == '/' -> { // regex address: skip to the unescaped closing '/'
                    val end = skipSection(i + 1, '/')
                    if (end < 0) return false
                    i = end
                }
                c == '\\' && i + 1 < n -> { // \c…c custom-delimiter regex address
                    val delim = script[i + 1]
                    val end = skipSection(i + 2, delim)
                    if (end < 0) return false
                    i = end
                }
                c == 's' -> {
                    if (i + 1 >= n) return false
                    val delim = script[i + 1]
                    if (delim.isLetterOrDigit() || delim == '\\') return false
                    var end = skipSection(i + 2, delim) // regex part
                    if (end < 0) return false
                    end = skipSection(end, delim) // replacement part
                    if (end < 0) return false
                    i = end
                    while (i < n && !script[i].isWhitespace() && script[i] != ';') {
                        when (script[i]) {
                            'g', 'p', 'i', 'I', 'm', 'M' -> i++
                            in '1'..'9' -> i++
                            // 'w FILE' writes a file; 'e' executes shell — both DENIED
                            else -> return false
                        }
                    }
                }
                c == 'y' -> {
                    if (i + 1 >= n) return false
                    val delim = script[i + 1]
                    if (delim.isLetterOrDigit() || delim == '\\') return false
                    var end = skipSection(i + 2, delim)
                    if (end < 0) return false
                    end = skipSection(end, delim)
                    if (end < 0) return false
                    i = end
                }
                c == 'a' || c == 'i' || c == 'c' -> { // text commands — inert payload
                    i++
                    if (i < n && script[i] == '\\') i++
                    while (i < n && script[i] != ';') i++
                }
                c == 'b' || c == 't' || c == 'T' || c == ':' -> { // labels — inert names
                    i++
                    while (i < n && script[i] != ';' && !script[i].isWhitespace()) i++
                }
                // 'r FILE' / 'w FILE' / 'W FILE' read+emit / write files,
                // 'e' executes a shell command — all DENIED.
                c == 'r' || c == 'w' || c == 'W' || c == 'e' -> return false
                c in "nNdDgGhHxlpPqQ=" -> i++
                c == 'v' -> i++
                else -> return false // unknown construct — deny-closed
            }
        }
        return true
    }

    private fun sedScriptReason(token: String): String =
        "sed scripts may not reference files or run commands ('$token') — " +
            "only substitutions, selections and formatting are allowed"

    private fun String.dropAfterFirst(sep: Char): String {
        val idx = indexOf(sep)
        return if (idx < 0) "" else substring(idx + 1)
    }

    /**
     * Phase 1: read a process output stream with a HARD byte cap. Stops
     * reading at [maxBytes] — a process producing endless output can no
     * longer block the caller forever or grow memory without bound. Pair
     * with a drain thread + waitFor(timeout) so the timeout applies WHILE
     * the stream is being drained, not after the read finished.
     */
    fun readBounded(input: InputStream, maxBytes: Int): String =
        readBoundedCounted(input, maxBytes).text

    /**
     * Phase 4: the counted variant — [BoundedRead.reachedCap] reports whether
     * the byte cap was hit, so the sandbox can label output as truncated
     * instead of silently dropping the tail. Kept next to [readBounded] as
     * one single loop: both exits share the cap, buffer, and UTF-8 decode.
     */
    data class BoundedRead(val text: String, val reachedCap: Boolean)

    fun readBoundedCounted(input: InputStream, maxBytes: Int): BoundedRead {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val buf = ByteArray(8_192)
        val out = ByteArrayOutputStream(minOf(maxBytes, 1 shl 16))
        var total = 0
        while (total < maxBytes) {
            val want = minOf(buf.size, maxBytes - total)
            val n = input.read(buf, 0, want)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
        }
        // Reading EXACTLY up to the cap is reported as reached: the process
        // may have written more that was never consumed. Overreporting for
        // an output of exactly maxBytes bytes is safe (a "(truncated)" note),
        // underreporting would be a silent lie.
        return BoundedRead(out.toString("UTF-8"), total >= maxBytes)
    }
}
