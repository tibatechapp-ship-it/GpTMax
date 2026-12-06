package com.tibatech.gptmax.core.guardrails

/**
 * Single source of truth for paths that must never reach the model context
 * (review item #1). Repo map, digests, grep and tool reads all consult this
 * guard so credentials, SSH identities, env files and keystores never leave
 * the device even when the model asks for them.
 */
object SensitivePaths {

    /** File/directory names that are excluded wherever they appear in a path. */
    private val NAMES = setOf(
        ".aws", ".ssh", ".gnupg", ".gpg", ".kube", ".docker", ".netrc",
        ".npmrc", ".pypirc", ".htpasswd", ".env", ".git-credentials",
        "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519",
        "known_hosts", "authorized_keys",
        "credentials", "credentials.json", "credentials.txt",
        "service-account.json",
        "client_secret.json", "secrets.json", "secrets.properties",
        "secrets.txt", "api_key.txt", "apikey.txt", "password.txt", "passwords.txt",
        "keystore.properties", "secrets",
    )

    /** Name prefixes (.env.local, .env.production, id_rsa.github …). */
    private val NAME_PREFIXES = listOf(".env", "id_rsa", "id_ed25519", "id_ecdsa", "id_dsa")

    /** Extensions that are keys, certs or vaults by definition. */
    private val EXTENSIONS = listOf(
        ".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".kdbx",
        ".asc", ".p8", ".ovpn", ".mobileprovision",
    )

    /** Matched against directory components only, so UI files like
     *  CredentialsScreen.kt stay readable while secrets/ dirs stay closed. */
    private val DIR_FRAGMENTS = listOf("credential", "secret", "private_key", "privatekey")

    /** Committed example templates are safe to read and write (#1 follow-up). */
    private val EXEMPT_NAMES = setOf(
        ".env.example", ".env.sample", ".env.template",
        ".env.test", ".env.test.example", ".env.development.example",
    )

    /** True when [path] (or anything inside it) must not reach the model. */
    fun isSensitive(path: String): Boolean {
        val clean = path.trim().trim('/').lowercase()
        if (clean.isBlank()) return false
        val parts = clean.split('/')
        // A sensitive parent directory always wins over an exempt file name:
        // .ssh/.env.example stays closed even though the name alone is benign.
        val parentSensitive = parts.dropLast(1).any { part ->
            part in NAMES || NAME_PREFIXES.any { part.startsWith(it) } ||
                DIR_FRAGMENTS.any { part.contains(it) }
        }
        if (parentSensitive) return true
        if (parts.last() in EXEMPT_NAMES) return false
        if (parts.any { it in NAMES }) return true
        if (parts.any { part -> NAME_PREFIXES.any { part.startsWith(it) } }) return true
        if (EXTENSIONS.any { clean.endsWith(it) }) return true
        // 2026-12-07 review (read/write asymmetry): fragment matching ran on
        // DIRECTORY components only, so a top-level `secrets.md` or
        // `credentials.md` was READABLE while isProtectedFromWrite (which
        // fragment-checks the final NAME) refused to write it — the model
        // could read exactly the files it could never write. Word-bounded
        // fragment matching on the final name closes the gap while keeping
        // UI files like CredentialsScreen.kt readable (there the fragment is
        // glued to more word characters, so it is not a word-boundary hit).
        // The fragment match runs on the basename STEM (extension stripped)
        // with word boundaries plus an optional plural 's' — so
        // `secrets.md` / `credentials.md` / `my-credentials.txt` /
        // `private_key.md` are closed while `CredentialsScreen.kt` (the
        // fragment is glued to more word characters) stays readable.
        val stem = parts.last().substringBeforeLast('.')
        if (DIR_FRAGMENTS.any { frag ->
                Regex("(^|[^a-z0-9])$frag(s?)([^a-z0-9]|$)").containsMatchIn(stem)
            }
        ) {
            return true
        }
        val dirs = parts.dropLast(1)
        return dirs.any { dir -> DIR_FRAGMENTS.any { dir.contains(it) } }
    }

    /**
     * Review #2 follow-up: irreversible key/keystore/credential material must
     * never be overwritten or deleted by the agent, even behind the approval
     * gate. Read exclusion alone is not enough for destructive operations.
     *
     * 2026-12-06 review: the write guard now ALSO covers sensitive parent
     * directories and fragment/prefix matches on the final name — the old
     * last-name-only check let `.git-credentials`, `credentials.txt`,
     * `secrets/x.txt` or `my-credentials.txt` be overwritten or deleted.
     * Committed example templates stay writable (EXEMPT first).
     */
    fun isProtectedFromWrite(path: String): Boolean {
        val clean = path.trim().trim('/').lowercase()
        if (clean.isBlank()) return false
        val name = clean.substringAfterLast('/')
        if (name in EXEMPT_NAMES) return false
        if (name in NAMES) return true
        if (EXTENSIONS.any { name.endsWith(it) }) return true
        if (NAME_PREFIXES.any { name.startsWith(it) }) return true
        if (DIR_FRAGMENTS.any { name.contains(it) }) return true
        val parents = clean.substringBeforeLast('/')
        if (parents.isNotBlank()) {
            val sensitive = parents.split('/').any { part ->
                part in NAMES || NAME_PREFIXES.any { part.startsWith(it) } ||
                    DIR_FRAGMENTS.any { part.contains(it) }
            }
            if (sensitive) return true
        }
        return false
    }

    fun describe(path: String): String =
        "blocked: $path contains or looks like credentials and never leaves the device"

    fun describeWrite(path: String): String =
        "blocked: $path is key or credential material — the agent never overwrites or deletes it"
}
