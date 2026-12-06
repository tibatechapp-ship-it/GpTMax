package com.tibatech.gptmax

import com.tibatech.gptmax.data.security.SealedEnvelope
import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM pins for the pure envelope framing used by [TranscriptRepository]
 * (2026-12-06 pre-delivery review — encryption priority). SecretVault itself
 * needs the Android Keystore and stays covered by device tests; these tests
 * pin the FRAMING contract every Room column relies on.
 */
class SealedEnvelopeTest {

    /**
     * Deterministic fake of SecretVault.seal: a GCM-like AUTHENTICATED
     * envelope — Base64(HDR || plain || sha256(plain)[0..7]). The 29-byte
     * fake header plus the 8-byte tag keep every envelope >= 28 bytes
     * (>= 40 Base64 chars), exactly the MIN_ENVELOPE_BYTES shape a real
     * AES-256-GCM envelope (IV 12 + tag 16) always satisfies. The tag is
     * what makes tampering detectable — without it the fake would happily
     * decrypt modified bytes, which no real AEAD ever does.
     */
    private val fakeSeal: (ByteArray) -> String? = { plain ->
        Base64.getEncoder().encodeToString(FAKE_HEADER + plain + tag(plain))
    }

    /** Deterministic fake of SecretVault.open: verifies the tag; null on garbage. */
    private val fakeOpen: (String) -> ByteArray? = { sealed ->
        runCatching {
            val raw = Base64.getDecoder().decode(sealed)
            val bodyStart = FAKE_HEADER.size
            if (raw.size > bodyStart + TAG_LEN && raw.copyOfRange(0, bodyStart).contentEquals(FAKE_HEADER)) {
                val payload = raw.copyOfRange(bodyStart, raw.size - TAG_LEN)
                if (tag(payload).contentEquals(raw.copyOfRange(raw.size - TAG_LEN, raw.size))) {
                    payload
                } else {
                    null
                }
            } else {
                null
            }
        }.getOrNull()
    }

    private fun tag(payload: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(payload).copyOf(TAG_LEN)

    private val fakeSealDown: (ByteArray) -> String? = { null }

    private companion object {
        val FAKE_HEADER = "FAKE::IV12BYTES::TAG16BYTES::".toByteArray(Charsets.UTF_8)
        const val TAG_LEN = 8
    }

    @Test
    fun `seal then open round-trips any text`() {
        val text = "رسالة عربية مع code snippet: fun main() = 42"
        val sealed = SealedEnvelope.sealText(text, fakeSeal)
        assertTrue(sealed.startsWith(SealedEnvelope.PREFIX))
        assertTrue(SealedEnvelope.isSealed(sealed))
        assertEquals(text, SealedEnvelope.openText(sealed, fakeOpen))
    }

    @Test
    fun `empty text is stored empty and opens empty`() {
        val sealed = SealedEnvelope.sealText("", fakeSeal)
        assertEquals("", sealed)
        assertEquals("", SealedEnvelope.openText("", fakeOpen))
    }

    @Test
    fun `legacy plaintext passes through unchanged`() {
        val legacy = "old row written before encryption existed"
        assertFalse(SealedEnvelope.isSealed(legacy))
        assertTrue(SealedEnvelope.isLegacy(legacy))
        assertEquals(legacy, SealedEnvelope.openText(legacy, fakeOpen))
    }

    @Test
    fun `tampered envelope renders as UNREADABLE not as attacker bytes`() {
        val sealed = SealedEnvelope.sealText("secret message", fakeSeal)
        val tampered = sealed.dropLast(4) + "QUJD" // break the payload
        assertEquals(SealedEnvelope.UNREADABLE, SealedEnvelope.openText(tampered, fakeOpen))
        // An entirely different (non-decodable) envelope too.
        assertEquals(
            SealedEnvelope.UNREADABLE,
            SealedEnvelope.openText(SealedEnvelope.PREFIX + "AAAA".repeat(10), fakeOpen),
        )
    }

    @Test
    fun `user typed enc1 prefix is NOT mistaken for a sealed envelope`() {
        val typed = SealedEnvelope.PREFIX + "hello world" // far too short / not Base64
        assertFalse(SealedEnvelope.isSealed(typed))
        assertTrue(SealedEnvelope.isLegacy(typed))
        assertEquals(typed, SealedEnvelope.openText(typed, fakeOpen))
    }

    @Test
    fun `keystore outage stores plaintext for the later migration`() {
        val sealed = SealedEnvelope.sealText("fallback", fakeSealDown)
        assertEquals("fallback", sealed)
        assertTrue(SealedEnvelope.isLegacy(sealed))
    }

    @Test
    fun `blank content is legacy and stays readable`() {
        assertFalse(SealedEnvelope.isLegacy(""))
        assertEquals("", SealedEnvelope.openText("", fakeOpen))
    }
}
