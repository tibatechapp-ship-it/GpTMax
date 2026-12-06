package com.tibatech.gptmax

import com.tibatech.gptmax.data.repo.DownloadIntegrity
import com.tibatech.gptmax.data.repo.ModelCatalog
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the download integrity gate: SHA-256 hex formatting, expected-vs-actual
 * comparison semantics, and the well-formedness of every catalog hash. These
 * are pure JVM tests — no Android or network dependencies.
 */
class DownloadIntegrityTests {

    @Test
    fun `hexOf matches the standard SHA-256 test vectors`() {
        val md = MessageDigest.getInstance("SHA-256")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DownloadIntegrity.hexOf(md.digest("abc".toByteArray())),
        )
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            DownloadIntegrity.hexOf(MessageDigest.getInstance("SHA-256").digest()),
        )
    }

    @Test
    fun `hexOf hashes a stream chunk by chunk identically to a one-shot digest`() {
        val data = ByteArray(700_001) { (it % 251).toByte() } // spans many 256 KiB chunks
        val oneShot = DownloadIntegrity.hexOf(MessageDigest.getInstance("SHA-256").digest(data))
        val md = MessageDigest.getInstance("SHA-256")
        ByteArrayInputStream(data).use { stream ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        assertEquals(oneShot, DownloadIntegrity.hexOf(md.digest()))
    }

    @Test
    fun `matches accepts equal digests case-insensitively`() {
        val expected = "0128e77564e43d40682f82d7ebe8a9abdf0c24c8f55fa85629f8cc156b1b6560"
        assertTrue(DownloadIntegrity.matches(expected, expected.uppercase()))
        assertTrue(DownloadIntegrity.matches(" $expected ", expected))
    }

    @Test
    fun `matches rejects mismatched or malformed digests`() {
        val expected = "0128e77564e43d40682f82d7ebe8a9abdf0c24c8f55fa85629f8cc156b1b6560"
        val corrupted = "f12a877564e43d40682f82d7ebe8a9abdf0c24c8f55fa85629f8cc156b1b6560"
        assertFalse(DownloadIntegrity.matches(expected, corrupted))
        // Malformed actual values must never pass — a wrong-length or empty
        // digest signals a broken hashing path, not a match.
        assertFalse(DownloadIntegrity.matches(expected, ""))
        assertFalse(DownloadIntegrity.matches(expected, "deadbeef"))
        assertFalse(DownloadIntegrity.matches("", expected))
        assertFalse(DownloadIntegrity.matches("not-a-hash", expected))
    }

    @Test
    fun `every catalog entry carries a well-formed SHA-256 and positive size`() {
        assertTrue(ModelCatalog.entries.isNotEmpty())
        val hex64 = Regex("^[0-9a-f]{64}$")
        ModelCatalog.entries.forEach { entry ->
            assertTrue("${entry.id}: malformed sha256", hex64.matches(entry.sha256))
            assertTrue("${entry.id}: sizeBytes must be positive", entry.sizeBytes > 0)
            assertTrue("${entry.id}: url must be https", entry.url.startsWith("https://"))
        }
        assertEquals(8, ModelCatalog.entries.size)
        assertEquals(8, ModelCatalog.entries.map { it.id }.toSet().size)
    }
}
