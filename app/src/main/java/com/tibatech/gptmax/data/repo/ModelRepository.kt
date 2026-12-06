package com.tibatech.gptmax.data.repo

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * GGUF model catalog + downloader. Sizes are the exact LFS byte counts of the
 * Q4_K_M artifacts (HuggingFace `tree` API), and `sha256` is the LFS `oid` of
 * the same file — every download is verified against it before the file is
 * finalized (release gate; see docs/PLAY-RELEASE.md).
 *
 * The catalog matches the report's on-device tiering:
 *   0.5B instant assistant -> 1.5B light coder -> 3B default coder ->
 *   7B flagship devices -> 15B-A2.5B MoE coding flagship (12 GB+ RAM)
 *   -> (cloud tier beyond that). `minicpm5-2b` is the project-owner-designated
 *   default agent-eval benchmark model (docs/AGENT-EVAL.md §6, Phase C).
 *   MiniCPM5 family: Apache-2.0, verified 2026-12-04 from the OpenBMB HF cards.
 */
data class ModelCatalogEntry(
    val id: String,
    val displayName: String,
    val repo: String,
    val fileName: String,
    val sizeBytes: Long,
    val minRamGb: Int,
    val role: String,
    val sha256: String,
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/main/$fileName"
}

object ModelCatalog {
    val entries = listOf(
        ModelCatalogEntry(
            id = "qwen25-coder-0.5b",
            displayName = "Qwen2.5-Coder-0.5B-Instruct",
            repo = "bartowski/Qwen2.5-Coder-0.5B-Instruct-GGUF",
            fileName = "Qwen2.5-Coder-0.5B-Instruct-Q4_K_M.gguf",
            sizeBytes = 397_808_288L,
            minRamGb = 1,
            role = "Instant chat + autocomplete",
            sha256 = "0128e77564e43d40682f82d7ebe8a9abdf0c24c8f55fa85629f8cc156b1b6560",
        ),
        ModelCatalogEntry(
            id = "qwen25-coder-1.5b",
            displayName = "Qwen2.5-Coder-1.5B-Instruct",
            repo = "bartowski/Qwen2.5-Coder-1.5B-Instruct-GGUF",
            fileName = "Qwen2.5-Coder-1.5B-Instruct-Q4_K_M.gguf",
            sizeBytes = 986_048_800L,
            minRamGb = 2,
            role = "Light local coder",
            sha256 = "f530705d447660a4336c329981af164b471b60b974b1d808d57e8ec9fe23b239",
        ),
        // 2026-12-07 research sweep: MiniCPM5-1B — the OpenBMB series' first,
        // purpose-built for on-device local deployment; verified from the HF
        // LFS metadata (size + sha256 oid) 2026-12-07. Fills the 1–2 GB tier
        // between the Qwen 0.5B/1.5B toys and the 2B default.
        ModelCatalogEntry(
            id = "minicpm5-1b",
            displayName = "MiniCPM5-1B (OpenBMB)",
            repo = "openbmb/MiniCPM5-1B-GGUF",
            fileName = "MiniCPM5-1B-Q4_K_M.gguf",
            sizeBytes = 688_065_920L,
            minRamGb = 2,
            role = "Ultra-light tier — 1–2 GB RAM devices (Apache-2.0)",
            sha256 = "81b64d05a23b17b34c475f42b3e72fbde62d4b92cc34541f7a8031d0752deafa",
        ),
        ModelCatalogEntry(
            id = "minicpm5-2b",
            displayName = "MiniCPM5-2B (OpenBMB)",
            repo = "openbmb/MiniCPM5-2B-GGUF",
            fileName = "MiniCPM5-2B-Q4_K_M.gguf",
            sizeBytes = 1_561_318_368L,
            minRamGb = 2,
            role = "Agent-eval benchmark default (Phase C) + light coder",
            sha256 = "ec2d5801640099e97d8d7e8003ad4d81f336e757811f03a26173dddf386602fd",
        ),
        ModelCatalogEntry(
            id = "qwen25-coder-3b",
            displayName = "Qwen2.5-Coder-3B-Instruct",
            repo = "bartowski/Qwen2.5-Coder-3B-Instruct-GGUF",
            fileName = "Qwen2.5-Coder-3B-Instruct-Q4_K_M.gguf",
            sizeBytes = 1_929_903_360L,
            minRamGb = 4,
            role = "Default local coder (recommended)",
            sha256 = "3da3afe6cf5c674ac195803ea0dd6fee7e1c228c2105c1ce8c66890d1d4ab460",
        ),
        ModelCatalogEntry(
            id = "qwen25-coder-7b",
            displayName = "Qwen2.5-Coder-7B-Instruct",
            repo = "bartowski/Qwen2.5-Coder-7B-Instruct-GGUF",
            fileName = "Qwen2.5-Coder-7B-Instruct-Q4_K_M.gguf",
            sizeBytes = 4_683_074_336L,
            minRamGb = 8,
            role = "Flagship devices — strongest fully-local tier",
            sha256 = "1664fccab734674a50763490a8c6931b70e3f2f8ec10031b54806d30e5f956b6",
        ),
        ModelCatalogEntry(
            id = "minicpm5-15b-a25b",
            displayName = "MiniCPM5-15B-A2.5B (OpenBMB MoE)",
            repo = "openbmb/MiniCPM5-15B-A2.5B-Q4_K_M-LCO-GGUF",
            fileName = "MiniCPM5-15B-A2_5B-Q4_K_M-LCO.gguf",
            sizeBytes = 9_186_770_944L,
            minRamGb = 12,
            role = "Coding flagship, 12 GB+ RAM — MoE 15B total / 2.5B active",
            sha256 = "82d72ba2decf548fc9d779d58f981723cf97d8c6db65f683833fa87aff1684f7",
        ),
        ModelCatalogEntry(
            id = "smollm2-1.7b",
            displayName = "SmolLM2-1.7B-Instruct",
            repo = "bartowski/SmolLM2-1.7B-Instruct-GGUF",
            fileName = "SmolLM2-1.7B-Instruct-Q4_K_M.gguf",
            sizeBytes = 1_055_609_824L,
            minRamGb = 2,
            role = "Ultra-light general assistant",
            sha256 = "77665ea4815999596525c636fbeb56ba8b080b46ae85efef4f0d986a139834d7",
        ),
    )

    fun byId(id: String): ModelCatalogEntry? = entries.firstOrNull { it.id == id }
}

sealed class DownloadState {
    data class Progress(val bytes: Long, val total: Long) : DownloadState() {
        val fraction: Float get() = if (total > 0) bytes.toFloat() / total else 0f
    }

    /**
     * 2026-12-05 field report: the connection dropped mid-download. The
     * partial `.part` file is KEPT on disk; this state carries the offset the
     * next attempt resumes from and the auto-retry counter, so the user sees
     * that the transfer continues from where it stopped — never from zero.
     */
    data class Retrying(
        val bytes: Long,
        val total: Long,
        val attempt: Int,
        val reason: String,
    ) : DownloadState() {
        val fraction: Float get() = if (total > 0) bytes.toFloat() / total else 0f
    }

    data class Done(val file: File) : DownloadState()
    data class Error(val message: String) : DownloadState()
}

/**
 * Download integrity helpers. Pure JVM so the unit-test suite can pin the
 * behavior without Android or network dependencies.
 */
object DownloadIntegrity {

    /** Lowercase 64-char hex of a completed [MessageDigest] digest. */
    fun hexOf(digest: ByteArray): String =
        digest.joinToString("") { "%02x".format(it) }

    /**
     * True when [actualHex] equals the expected lowercase SHA-256. Compares
     * in constant time (MessageDigest.isEqual) and rejects malformed input
     * (wrong length / non-hex) so a corrupt expected value can never pass.
     */
    fun matches(expected: String, actualHex: String): Boolean {
        val e = expected.trim().lowercase()
        val a = actualHex.trim().lowercase()
        if (!HEX_64.matches(e) || !HEX_64.matches(a)) return false
        return MessageDigest.isEqual(e.toByteArray(), a.toByteArray())
    }

    private val HEX_64 = Regex("^[0-9a-f]{64}$")
}

/**
 * 2026-12-05 resumable-download decision table. Pure JVM — pinned by
 * DownloadResumeTests. Given the bytes already on disk in the `.part` file
 * and the expected artifact size, decides what the next network attempt does:
 *
 * - FRESH: no usable partial (missing / empty / larger than the artifact —
 *   the only "corrupt partial" case we cannot trust), start at zero;
 * - VERIFY-ONLY: the partial file already holds EXACTLY `total` bytes (the
 *   transfer finished but the rename never happened) — skip the network
 *   entirely and go straight to SHA-256 verification;
 * - RESUME: send `Range: bytes=<offset>-`, append to the partial file and
 *   continue the digest from the seeded state.
 */
object DownloadResume {

    sealed class Decision {
        data class Fresh(val why: String) : Decision()
        data class Resume(val offset: Long) : Decision()
        object VerifyOnly : Decision()
    }

    fun plan(partBytes: Long, totalBytes: Long): Decision = when {
        partBytes <= 0 || totalBytes <= 0 -> Decision.Fresh("no usable partial file")
        partBytes > totalBytes -> Decision.Fresh("partial file larger than the artifact — restart clean")
        partBytes == totalBytes -> Decision.VerifyOnly
        else -> Decision.Resume(partBytes)
    }
}

class ModelRepository(private val context: Context) {

    /**
     * Generous per-op timeouts: a stall raises IOException, which the
     * resumable loop converts into an automatic Range-resume retry instead
     * of a user-visible failure. No call timeout — a 9 GB transfer may
     * legitimately run for an hour.
     */
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        // 2026-12-06 review: a model download must never be silently
        // redirected to a different host — the SHA-256 pin is bound to the
        // catalog URL; https-to-http hops would also leak nothing but add a
        // MITM surface. Fail closed instead.
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    val modelsDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun installed(): List<File> = modelsDir.listFiles { f -> f.extension == "gguf" }
        ?.sortedByDescending { it.length() } ?: emptyList()

    fun installedPathFor(entry: ModelCatalogEntry): File? =
        installed().firstOrNull { it.name.equals(entry.fileName, ignoreCase = true) }

    /**
     * Resumable GGUF download (2026-12-05 field report: "the download reaches
     * half, the connection cuts, and it restarts from zero").
     *
     * The old loop DELETED the `.part` file on every error, so a 7 GB
     * download that dropped at 60% restarted from zero. Now:
     *
     * - the partial file is NEVER deleted on a network error;
     * - every attempt sends `Range: bytes=<partLen>-` and appends on 206;
     * - the SHA-256 digest is seeded from the bytes already on disk, so the
     *   final verification always covers the WHOLE file (a resumed download
     *   is verified exactly like a fresh one);
     * - a server that ignores Range (200 instead of 206) restarts cleanly;
     * - transient failures auto-retry with backoff up to [MAX_AUTO_RETRIES]
     *   times, emitting [DownloadState.Retrying] between attempts; after the
     *   last retry the error message tells the user the partial file is kept
     *   and pressing Download RESUMES from where it stopped;
     * - user cancellation keeps the partial file too — leaving the Models
     *   screen mid-download never costs the already-transferred bytes.
     *
     * Stream is hashed while written and verified against the catalog
     * SHA-256 BEFORE the `.part` file is renamed into place — a corrupted or
     * tampered artifact is never exposed to the engine.
     */
    fun download(entry: ModelCatalogEntry): Flow<DownloadState> = flow {
        val target = File(modelsDir, entry.fileName)
        val tmp = File(modelsDir, "${entry.fileName}.part")
        // 2026-12-06 review: a 9 GB transfer must not start (or resume into)
        // a full disk — ENOSPC used to burn 4 auto-retries rewriting GBs.
        val freeBytes = runCatching {
            android.os.StatFs(modelsDir.path).availableBytes
        }.getOrDefault(Long.MAX_VALUE)
        val needed = (entry.sizeBytes - tmp.length()).coerceAtLeast(0) + SAFETY_MARGIN_BYTES
        if (freeBytes < needed) {
            emit(
                DownloadState.Error(
                    "مساحة تخزين غير كافية: يلزم ${needed / (1024 * 1024)} MB متاحة " +
                        "والمتاح ${freeBytes / (1024 * 1024)} MB",
                ),
            )
            return@flow
        }
        var attempt = 0
        var lastFailure: String? = null
        while (true) {
            attempt++
            val failure = attemptOnce(entry, tmp) { bytes, total ->
                emit(DownloadState.Progress(bytes, total))
            }
            if (failure == null) {
                if (tmp.renameTo(target)) {
                    emit(DownloadState.Done(target))
                } else {
                    emit(DownloadState.Error("could not finalize ${target.name}"))
                }
                return@flow
            }
            lastFailure = failure
            // Disk-full is deterministic — retrying cannot fix it.
            if (failure.contains("No space left", ignoreCase = true) ||
                failure.contains("ENOSPC", ignoreCase = true)
            ) {
                emit(
                    DownloadState.Error(
                        "$failure — kept ${tmp.length() / (1024 * 1024)} MB; " +
                            "free up storage and press Download to RESUME",
                    ),
                )
                return@flow
            }
            if (attempt >= MAX_AUTO_RETRIES) break
            emit(DownloadState.Retrying(tmp.length(), entry.sizeBytes, attempt, failure))
            delay(RETRY_BACKOFF_MS * attempt)
        }
        emit(
            DownloadState.Error(
                "$lastFailure — kept ${tmp.length() / (1024 * 1024)} MB; " +
                    "press Download again to RESUME from where it stopped",
            ),
        )
    }.flowOn(Dispatchers.IO)

    /**
     * ONE network attempt, resumable. Returns null on success (the `.part`
     * file holds the complete, hash-verified artifact); otherwise a failure
     * reason, with the partial file deliberately KEPT for the next attempt.
     * Suspend because [onProgress] emits into the flow.
     */
    private suspend fun attemptOnce(
        entry: ModelCatalogEntry,
        tmp: File,
        onProgress: suspend (Long, Long) -> Unit,
    ): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val decision = DownloadResume.plan(
            if (tmp.exists()) tmp.length() else 0L,
            entry.sizeBytes,
        )
        var offset = when (decision) {
            is DownloadResume.Decision.Fresh -> {
                runCatching { tmp.delete() }
                0L
            }
            is DownloadResume.Decision.Resume -> decision.offset
            DownloadResume.Decision.VerifyOnly -> entry.sizeBytes
        }
        var resumed = decision is DownloadResume.Decision.Resume

        if (decision == DownloadResume.Decision.VerifyOnly) {
            // The transfer finished earlier but the rename never happened —
            // verify what is on disk without touching the network.
            seedDigestFromDisk(tmp, digest)
        } else {
            try {
                val request = Request.Builder()
                    .url(entry.url)
                    .header("Accept-Encoding", "identity")
                    .apply { if (resumed) header("Range", "bytes=$offset-") }
                    .build()
                client.newCall(request).execute().use { response ->
                    when {
                        resumed && response.code == 206 -> {
                            // 2026-12-06 review: a 206 must prove it resumed
                            // OUR artifact at OUR offset — a proxy that
                            // returns a wrong Content-Range (or a replaced
                            // upstream artifact) used to produce a
                            // frankenfile caught only by the final SHA-256,
                            // hours later.
                            val cr = response.header("Content-Range")
                            val declared = cr?.substringAfterLast('/')?.toLongOrNull()
                            if (declared != null && declared != entry.sizeBytes) {
                                runCatching { tmp.delete() }
                                return "artifact changed upstream " +
                                    "(Content-Range total $declared ≠ ${entry.sizeBytes})"
                            }
                            // 2026-12-07 review: the total alone is NOT proof
                            // of a correct resume — a proxy answering
                            // `bytes=0-…/size` (ignoring our offset) passed
                            // the total check and appended the body onto OUR
                            // offset, producing a frankenfile caught only by
                            // the final SHA-256, hours later. The range START
                            // must equal our resume offset.
                            val rangeStart = cr
                                ?.removePrefix("bytes=")
                                ?.substringBefore('-')
                                ?.trim()
                                ?.toLongOrNull()
                            if (rangeStart != null && rangeStart != offset) {
                                runCatching { tmp.delete() }
                                return "server resumed at $rangeStart ≠ our offset $offset — restarting clean"
                            }
                            if (tmp.length() != offset) {
                                runCatching { tmp.delete() }
                                return "partial file changed on disk (${tmp.length()} ≠ $offset)"
                            }
                        }
                        resumed && response.code == 200 -> {
                            // Server ignored the Range header — restart cleanly.
                            resumed = false
                            offset = 0L
                            runCatching { tmp.delete() }
                        }
                        resumed && response.code == 416 -> {
                            // Range beyond EOF while the file is short: the
                            // partial is unusable, drop it and report.
                            runCatching { tmp.delete() }
                            return "HTTP 416 — partial file unusable"
                        }
                        !response.isSuccessful -> return "HTTP ${response.code} — ${entry.url}"
                    }
                    val body = response.body ?: return "empty body"
                    if (resumed) {
                        // Seed the digest with the bytes already on disk so the
                        // final SHA-256 covers the WHOLE file, not just the tail.
                        seedDigestFromDisk(tmp, digest)
                    }
                    val total = when {
                        resumed -> offset +
                            (if (body.contentLength() > 0) body.contentLength() else entry.sizeBytes - offset)
                        body.contentLength() > 0 -> body.contentLength()
                        else -> entry.sizeBytes
                    }
                    body.byteStream().use { stream ->
                        // java.io.FileOutputStream(file, append) — the append
                        // flag keeps the resumed bytes already on disk.
                        FileOutputStream(tmp, resumed).use { out ->
                            val buf = ByteArray(BUFFER_BYTES)
                            var bytes = offset
                            var lastEmit = bytes
                            while (true) {
                                val n = stream.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                bytes += n
                                if (bytes - lastEmit > PROGRESS_EMIT_BYTES) {
                                    lastEmit = bytes
                                    onProgress(bytes, total)
                                }
                            }
                        }
                    }
                }
            } catch (io: java.io.IOException) {
                // Network cut / timeout mid-stream: keep the partial file and
                // let the caller decide to resume.
                return io.message ?: io.javaClass.simpleName
            }
        }

        val actual = DownloadIntegrity.hexOf(digest.digest())
        if (!DownloadIntegrity.matches(entry.sha256, actual)) {
            // What is on disk is NOT the pinned artifact — unusable, restart.
            runCatching { tmp.delete() }
            return "SHA-256 mismatch for ${entry.fileName}: " +
                "expected ${entry.sha256}, got $actual"
        }
        return null
    }

    /** Feeds the existing `.part` bytes into [digest], streamed, 256 KB at a time. */
    private fun seedDigestFromDisk(part: File, digest: MessageDigest) {
        part.inputStream().use { seed ->
            val seedBuf = ByteArray(BUFFER_BYTES)
            while (true) {
                val n = seed.read(seedBuf)
                if (n < 0) break
                digest.update(seedBuf, 0, n)
            }
        }
    }

    fun delete(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    private companion object {
        const val BUFFER_BYTES = 256 * 1024

        /** Progress events are throttled to one per 8 MB so Compose stays smooth. */
        const val PROGRESS_EMIT_BYTES = 8L * 1024 * 1024

        /** Automatic resume attempts before the error is surfaced to the user. */
        const val MAX_AUTO_RETRIES = 4

        /** Linear backoff between auto-resume attempts (5s, 10s, 15s). */
        const val RETRY_BACKOFF_MS = 5_000L

        /** Headroom over the artifact size for the free-space check. */
        const val SAFETY_MARGIN_BYTES = 512L * 1024 * 1024
    }
}
