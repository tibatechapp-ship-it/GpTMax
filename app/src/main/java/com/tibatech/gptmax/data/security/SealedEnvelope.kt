package com.tibatech.gptmax.data.security

/**
 * Pure, JVM-testable envelope framing for SecretVault payloads stored in
 * database columns (2026-12-06 pre-delivery review — encryption priority).
 *
 * Why a prefix: a raw Base64 envelope is indistinguishable from legacy
 * plaintext by shape alone, and a migration must never try to decrypt (and
 * then hide) rows it wrote itself. Every SEALED value stored in Room carries
 * the [PREFIX]; everything else is treated as legacy plaintext and re-sealed
 * by the one-time migration in [com.tibatech.gptmax.data.repo.TranscriptRepository].
 *
 * False-positive safety: a user who literally types "enc1:…" is NOT treated
 * as sealed — the remainder must also match the Base64 alphabet at the
 * length a 28-byte minimum envelope (IV 12 + GCM-128 tag 16) produces
 * (>= 40 chars). Only then is the row handed to [open] for decryption.
 *
 * [openText] never returns tampered bytes: an envelope that fails the
 * AEAD tag check renders as [UNREADABLE], never as attacker-controlled
 * text and never as an empty bubble.
 */
object SealedEnvelope {

    /** Marker prepended to every SecretVault-sealed payload stored in Room. */
    const val PREFIX = "enc1:"

    /**
     * Rendered INSTEAD of the plaintext when a sealed value cannot be
     * decrypted (tamper, truncated record, or the device keystore key was
     * reset). Arabic per the all-Arabic UI mandate.
     */
    const val UNREADABLE =
        "[تعذّر فك تشفير هذا المحتوى — البيانات تالفة أو تغيّرت مفاتيح الجهاز]"

    /** Minimum Base64 length of a valid envelope: IV(12) + tag(16) -> 40 chars. */
    private const val MIN_B64_LENGTH = 40

    private val BASE64_RE = Regex("^[A-Za-z0-9+/]{$MIN_B64_LENGTH,}={0,2}$")

    /** True when [content] is a sealed envelope (prefix AND Base64-shaped). */
    fun isSealed(content: String): Boolean =
        content.startsWith(PREFIX) && BASE64_RE.matches(content.removePrefix(PREFIX))

    /** True when [content] is a pre-encryption plaintext row (migration target). */
    fun isLegacy(content: String): Boolean =
        content.isNotEmpty() && !isSealed(content)

    /**
     * Seals [plain] through [seal] (the SecretVault seal function) and frames
     * it for storage. Empty content is stored as-is. If the Keystore itself
     * is unusable (seal returns null) the PLAINTEXT is stored — availability
     * beats confidentiality for chat text, and the one-time migration seals
     * it on the next launch. Never throws.
     */
    fun sealText(plain: String, seal: (ByteArray) -> String?): String {
        if (plain.isEmpty()) return plain
        val sealed = seal(plain.toByteArray(Charsets.UTF_8)) ?: return plain
        return PREFIX + sealed
    }

    /**
     * Opens [stored] through [open] (the SecretVault open function). Legacy
     * plaintext passes through unchanged; a failing envelope renders as
     * [UNREADABLE]. Never throws, never returns null.
     */
    fun openText(stored: String, open: (String) -> ByteArray?): String = when {
        !isSealed(stored) -> stored
        else -> open(stored.removePrefix(PREFIX))?.toString(Charsets.UTF_8) ?: UNREADABLE
    }
}
