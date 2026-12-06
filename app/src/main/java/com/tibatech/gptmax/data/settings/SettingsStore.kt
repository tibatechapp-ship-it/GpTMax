package com.tibatech.gptmax.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tibatech.gptmax.core.router.CloudBridge
import com.tibatech.gptmax.core.router.ProviderConfig
import com.tibatech.gptmax.data.security.SecretVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicBoolean

private val Context.dataStore by preferencesDataStore(name = "gptmax_settings")

/** Immutable snapshot used by the router on every request. */
data class GpTMaxSettings(
    val provider: ProviderConfig,
    val cloudFirst: Boolean,
    val cloudFirstAct: Boolean,
    val autoApproveWrites: Boolean,
    val localModelPath: String,
    val nCtx: Int,
    val nThreads: Int,
) {
    val cloudApiKey: String get() = provider.apiKey
}

/**
 * DataStore-backed settings. The API key stays on-device only; the cloud
 * bridge reads it per request (BYOK — never uploaded anywhere else).
 *
 * 2026-12-06 encryption review: the key is NO LONGER stored as plaintext —
 * it is sealed with the Keystore-backed AES-256-GCM [SecretVault] under
 * [Keys.CLOUD_API_KEY_SEALED]. A one-time migration in [migrateLegacyKey]
 * upgrades an existing plaintext key in place (seal, then DELETE the
 * plaintext entry); until that runs, the flow falls back to the legacy
 * value so nothing breaks mid-migration.
 *
 * 2026-12-06 pre-delivery review fixes:
 * - [updateProvider] no longer WIPES the key on a transient Keystore
 *   failure (the old `.orEmpty()` wrote an empty envelope and the key was
 *   silently lost) — the previous sealed envelope is kept instead;
 * - [ProviderConfig.allowMissingKey] is PERSISTED now — the key-less Ollama
 *   LAN preset was dead after every app restart because the flag reset to
 *   false and [InferenceSafety] then refused the http:// endpoint;
 * - temperature / maxTokens round-trip too (the keys existed but nothing
 *   ever wrote them).
 */
class SettingsStore(private val context: Context) {

    private object Keys {
        val CLOUD_NAME = stringPreferencesKey("cloud_name")
        val CLOUD_BASE_URL = stringPreferencesKey("cloud_base_url")
        /** Legacy PLAINTEXT key — read only for the one-time migration. */
        val CLOUD_API_KEY = stringPreferencesKey("cloud_api_key")
        /** AES-256-GCM sealed key (SecretVault envelope). */
        val CLOUD_API_KEY_SEALED = stringPreferencesKey("cloud_api_key_sealed")
        /** Key-less LAN provider flag (Ollama / LM Studio) — persisted so restarts keep it. */
        val CLOUD_ALLOW_MISSING_KEY = booleanPreferencesKey("cloud_allow_missing_key")
        val CLOUD_MODEL = stringPreferencesKey("cloud_model")
        val CLOUD_TEMP = floatPreferencesKey("cloud_temperature")
        val CLOUD_MAX_TOKENS = intPreferencesKey("cloud_max_tokens")
        val CLOUD_FIRST = booleanPreferencesKey("cloud_first")
        val CLOUD_FIRST_ACT = booleanPreferencesKey("cloud_first_act")
        val AUTO_APPROVE = booleanPreferencesKey("auto_approve_writes")
        val LOCAL_MODEL_PATH = stringPreferencesKey("local_model_path")
        val N_CTX = intPreferencesKey("n_ctx")
        val N_THREADS = intPreferencesKey("n_threads")
    }

    private val migrated = AtomicBoolean(false)

    val settingsFlow: Flow<GpTMaxSettings> = context.dataStore.data.map { p ->
        val apiKey = p[Keys.CLOUD_API_KEY_SEALED]
            ?.takeIf { it.isNotBlank() }
            ?.let { SecretVault.openText(it) }
            ?: p[Keys.CLOUD_API_KEY].orEmpty() // legacy plaintext, pre-migration
        GpTMaxSettings(
            provider = ProviderConfig(
                name = p[Keys.CLOUD_NAME] ?: CloudBridge.PRESETS.first().name,
                baseUrl = p[Keys.CLOUD_BASE_URL] ?: CloudBridge.PRESETS.first().baseUrl,
                apiKey = apiKey,
                model = p[Keys.CLOUD_MODEL] ?: CloudBridge.PRESETS.first().model,
                temperature = p[Keys.CLOUD_TEMP] ?: 0.2f,
                maxTokens = p[Keys.CLOUD_MAX_TOKENS] ?: 8192,
                allowMissingKey = p[Keys.CLOUD_ALLOW_MISSING_KEY] ?: false,
            ),
            cloudFirst = p[Keys.CLOUD_FIRST] ?: false,
            cloudFirstAct = p[Keys.CLOUD_FIRST_ACT] ?: false,
            autoApproveWrites = p[Keys.AUTO_APPROVE] ?: false,
            localModelPath = p[Keys.LOCAL_MODEL_PATH] ?: "",
            nCtx = p[Keys.N_CTX] ?: 4096,
            nThreads = p[Keys.N_THREADS]
                ?: (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(2),
        )
    }

    suspend fun snapshot(): GpTMaxSettings {
        migrateLegacyKey()
        return settingsFlow.first()
    }

    /**
     * One-time upgrade: seal a legacy plaintext API key and remove the
     * plaintext entry. Idempotent — the first caller wins, later calls see
     * no legacy key and return immediately.
     */
    private suspend fun migrateLegacyKey() {
        if (migrated.get()) return
        // 2026-12-07 review round 4: the one-shot flag is set ONLY after a
        // successful edit — a transient Keystore failure (cold start, busy
        // device) now RETRIES on the next snapshot()/updateProvider call
        // within this session instead of leaving the legacy plaintext key
        // unsealed until the next full app restart. The runCatching keeps
        // even a persistent failure non-throwing (read() still falls back).
        val done = runCatching {
            context.dataStore.edit { p ->
                val legacy = p[Keys.CLOUD_API_KEY].orEmpty()
                if (legacy.isNotEmpty() && p[Keys.CLOUD_API_KEY_SEALED].isNullOrBlank()) {
                    SecretVault.sealText(legacy)?.let { p[Keys.CLOUD_API_KEY_SEALED] = it }
                    p.remove(Keys.CLOUD_API_KEY)
                }
            }
        }.isSuccess
        if (done) migrated.set(true)
    }

    suspend fun updateProvider(config: ProviderConfig) = context.dataStore.edit {
        it[Keys.CLOUD_NAME] = config.name
        it[Keys.CLOUD_BASE_URL] = config.baseUrl
        // Never persist the key in plaintext: seal it, and drop any legacy
        // entry the migration has not reached yet. 2026-12-06 review: a null
        // seal (Keystore momentarily unusable) must NOT write an empty
        // envelope — the previous sealed envelope is kept so a transient
        // failure can never silently wipe a working key.
        SecretVault.sealText(config.apiKey)?.let { sealed ->
            it[Keys.CLOUD_API_KEY_SEALED] = sealed
            it.remove(Keys.CLOUD_API_KEY)
        }
        it[Keys.CLOUD_MODEL] = config.model
        it[Keys.CLOUD_TEMP] = config.temperature
        it[Keys.CLOUD_MAX_TOKENS] = config.maxTokens
        // The key-less LAN preset must survive restarts: persist the flag
        // and DERIVE it for a saved key-less http:// endpoint, so picking
        // the Ollama preset and hitting Save keeps LAN access. CloudBridge
        // still refuses http:// the moment a real key is attached.
        it[Keys.CLOUD_ALLOW_MISSING_KEY] = config.allowMissingKey ||
            (config.baseUrl.trim().lowercase().startsWith("http://") && config.apiKey.isBlank())
    }

    suspend fun setCloudFirst(value: Boolean) = context.dataStore.edit {
        it[Keys.CLOUD_FIRST] = value
    }

    suspend fun setCloudFirstAct(value: Boolean) = context.dataStore.edit {
        it[Keys.CLOUD_FIRST_ACT] = value
    }

    suspend fun setAutoApprove(value: Boolean) = context.dataStore.edit {
        it[Keys.AUTO_APPROVE] = value
    }

    suspend fun setLocalModel(path: String) = context.dataStore.edit {
        it[Keys.LOCAL_MODEL_PATH] = path
    }

    suspend fun setEngineTuning(nCtx: Int, nThreads: Int) = context.dataStore.edit {
        it[Keys.N_CTX] = nCtx
        it[Keys.N_THREADS] = nThreads
    }
}
