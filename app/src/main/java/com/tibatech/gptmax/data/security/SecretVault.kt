package com.tibatech.gptmax.data.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * At-rest secret encryption (2026-12-06 review: "the API key and transcripts
 * are stored in plaintext"). One hardware-backed master key in the Android
 * Keystore encrypts every sensitive payload before it touches disk:
 *
 * - [seal]  -> Base64(iv[12] || ciphertext+tag[16]) under AES-256-GCM;
 * - [open]  -> null on ANY tamper (AEADBadTagException) — callers must treat
 *   null as "no secret" and re-enter / re-create the data, never keep it;
 * - the master key NEVER leaves the Keystore: it is generated with
 *   PURPOSE_ENCRYPT|PURPOSE_DECRYPT, GCM-only, no user-auth gate (the app
 *   must decrypt when the screen is off), randomized IV per operation.
 *
 * Consumers: SettingsStore (cloud API key), TranscriptRepository (chat
 * messages + agent-run goal/summary in Room), WriteJournal (full byte
 * copies of user files), RunResumeStore (run snapshots).
 * SQLCipher is a third-party dependency and is deliberately avoided.
 *
 * JVM unit tests cannot exercise this object (Android Keystore); they pin
 * the CALLERS' fallback behaviour instead (sealed == "" -> unconfigured).
 */
object SecretVault {

    private const val KS = "AndroidKeyStore"
    private const val ALIAS = "gptmax_master_aes"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** GCM-128 tag length in bytes — the smallest valid ciphertext body. */
    private const val TAG_BYTES = 16

    /** Minimum envelope: IV(12) + tag(16); an empty plaintext still carries the tag. */
    private const val MIN_ENVELOPE_BYTES = IV_BYTES + TAG_BYTES

    /**
     * 2026-12-06 review: generation is serialized. KeyGenerator.generateKey()
     * with an existing alias OVERWRITES the key — two concurrent first-time
     * callers (the settings migration and a UI save, both racing at app
     * start) would each mint a key and the loser's payloads would become
     * PERMANENTLY undecryptable. Double-checked locking closes that race.
     */
    private val keyLock = Any()

    /** Loads — or lazily generates — the device-bound master key. */
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KS).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        synchronized(keyLock) {
            (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KS)
            gen.init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            return gen.generateKey()
        }
    }

    /** Encrypts [plain]; null only when the Keystore itself is unusable. */
    fun seal(plain: ByteArray): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val out = ByteArray(iv.size + ct.size)
        iv.copyInto(out)
        ct.copyInto(out, iv.size)
        Base64.encodeToString(out, Base64.NO_WRAP)
    }.getOrNull()

    /**
     * Decrypts a [seal] envelope; null on tamper, truncation or Keystore
     * failure — never throws, never returns plaintext of a modified record.
     */
    fun open(sealed: String): ByteArray? = runCatching {
        val raw = Base64.decode(sealed, Base64.NO_WRAP)
        // Envelope framing gate: IV(12) + GCM-128 tag(16) minimum. The old
        // `> IV_BYTES` accepted 13..27-byte blobs that could only fail inside
        // doFinal — an exact minimum keeps tamper/truncation semantics explicit.
        require(raw.size >= MIN_ENVELOPE_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES))
        cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES)
    }.getOrNull()

    /** Convenience wrappers for the common UTF-8 string payloads. */
    fun sealText(plain: String): String? = seal(plain.toByteArray(Charsets.UTF_8))

    fun openText(sealed: String): String? =
        open(sealed)?.toString(Charsets.UTF_8)
}
