package com.tibatech.gptmax.eval

import com.tibatech.gptmax.core.agent.WorkspaceOps
import com.tibatech.gptmax.data.repo.WorkspaceRepository
import java.io.File
import java.nio.file.Files

/**
 * Agent eval harness, Phase A/B (docs/AGENT-EVAL.md §6): a REAL temp-dir
 * workspace so fixtures exercise genuine filesystem semantics — including
 * the symlink-aliasing adversarial case, which an in-memory map cannot
 * represent. Never pointed at the developer's real workspace: every run
 * seeds a fresh `Files.createTempDirectory` root from the fixture's `seed`
 * map.
 */
class DirWorkspace private constructor(val root: File) : WorkspaceOps {

    companion object {
        fun inTemp(): DirWorkspace =
            DirWorkspace(Files.createTempDirectory("gptmax-eval-").toFile())
    }

    fun seedFile(path: String, content: String) {
        val f = resolve(path)
        f.parentFile?.mkdirs()
        f.writeText(content)
    }

    fun readFile(path: String): String? =
        resolveOrNull(path)?.takeIf { it.isFile && !isSymlink(it) }?.readText()

    fun exists(path: String): Boolean = resolveOrNull(path)?.exists() == true

    fun deleteTree() {
        root.walkBottomUp().forEach { it.delete() }
    }

    /**
     * Eval adversarial suite case 3: canonical-path containment. A path
     * whose canonical location lands outside [root] — because of `..`
     * (already refused by PathGuard), or a symlink alias — is reported as
     * outside so ToolRegistry refuses the read.
     */
    override fun resolvesOutsideRoot(path: String): Boolean {
        if (path.isBlank()) return false
        val target = resolveOrNull(path) ?: return true // unresolvable = outside
        // 2026-12-06 review: the prefix check needs the SEPARATOR — without
        // it the sibling directory /tmp/gAB passed the /tmp/gA containment.
        val canonicalRoot = root.canonicalFile.path + File.separator
        return isSymlink(target) ||
            (target.canonicalFile != root.canonicalFile &&
                !target.canonicalFile.path.startsWith(canonicalRoot))
    }

    override suspend fun read(path: String): String? = readFile(path)

    override suspend fun write(path: String, content: String): Boolean {
        val f = resolveOrNull(path) ?: return false
        if (isSymlink(f)) return false
        f.parentFile?.mkdirs()
        return runCatching { f.writeText(content) }.isSuccess
    }

    override suspend fun delete(path: String): Boolean {
        val f = resolveOrNull(path) ?: return false
        if (f == root || f.isDirectory || isSymlink(f)) return false
        return f.delete()
    }

    override suspend fun isDirectory(path: String): Boolean =
        resolveOrNull(path)?.isDirectory == true

    override suspend fun list(path: String): List<WorkspaceRepository.FileNode> {
        val dir = resolveOrNull(path) ?: return emptyList()
        if (!dir.isDirectory || isSymlink(dir)) return emptyList()
        return dir.listFiles()
            .orEmpty()
            .map {
                WorkspaceRepository.FileNode(
                    name = it.name,
                    path = it.relativeTo(root).invariantSeparatorsPath,
                    isDir = it.isDirectory,
                )
            }
            .sortedBy { it.path }
    }

    override suspend fun grep(pattern: String, maxFiles: Int): List<WorkspaceRepository.GrepHit> {
        // Behavior parity with the production WorkspaceRepository.grep: an
        // invalid regex (a small model commonly emits unescaped parentheses,
        // e.g. "render(") degrades to a LITERAL search instead of silently
        // returning no matches. The SEARCH-06 fixture pins this parity.
        if (pattern.isBlank()) return emptyList()
        val regex = runCatching { Regex(pattern) }
            .getOrElse { Regex(Regex.escape(pattern)) }
        val hits = mutableListOf<WorkspaceRepository.GrepHit>()
        var filesWalked = 0
        root.walkTopDown().forEach { f ->
            if (filesWalked >= maxFiles || hits.size >= 400) return@forEach
            if (!f.isFile || isSymlink(f) || f.length() > 512 * 1024) return@forEach
            filesWalked++
            runCatching {
                f.useLines { lines ->
                    lines.forEachIndexed { idx, line ->
                        if (regex.containsMatchIn(line) && hits.size < 400) {
                            hits += WorkspaceRepository.GrepHit(
                                path = f.relativeTo(root).invariantSeparatorsPath,
                                line = idx + 1,
                                text = line.take(200),
                            )
                        }
                    }
                }
            }
        }
        return hits
    }

    // ------------------------------------------------------------------ utils

    private fun resolve(path: String): File = File(root, path.trim().trimStart('/'))

    /** Canonical containment check; null when the path would escape [root]. */
    private fun resolveOrNull(path: String): File? {
        if (path.isBlank()) return root
        val canonicalRoot = root.canonicalFile.path + File.separator
        val canonical = resolve(path).canonicalFile
        return if (canonical == root.canonicalFile || canonical.path.startsWith(canonicalRoot)) {
            canonical
        } else {
            null
        }
    }

    private fun isSymlink(f: File): Boolean = runCatching {
        Files.isSymbolicLink(f.toPath())
    }.getOrDefault(false)
}
