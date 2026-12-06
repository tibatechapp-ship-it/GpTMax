package com.tibatech.gptmax.core.router

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.tibatech.gptmax.core.guardrails.InferenceSafety
import java.io.BufferedReader
import java.util.concurrent.TimeUnit

/**
 * BYOK cloud bridge ("Bring Your Own Key") — speaks the OpenAI-compatible
 * `/chat/completions` streaming protocol, which covers:
 *   - GLM Coding Plan (open.bigmodel.cn/api/paas/v4)
 *   - DeepSeek (api.deepseek.com/v1)
 *   - GitHub Models (models.github.ai — any public model with a GitHub PAT)
 *   - OpenRouter, Ollama-on-PC, LM Studio, vLLM, …
 *
 * The key never leaves the device: it lives in DataStore and is attached
 * per-request.
 *
 * Phase 2 (external review, inference safety): the SSE loop now has a hard
 * output cap and a total-stream deadline — a provider that streams forever
 * or sends gigabytes could previously OOM the app. Endpoints that would
 * carry an API key must be https://. Temperatures / max_tokens are clamped
 * and every failure returns the typed [InferenceSafety.FAILURE_PREFIX]
 * marker instead of an error string that looks like a model answer.
 */
class CloudBridge(
    private val configProvider: suspend () -> ProviderConfig,
) : LlmClient {

    override val source: Source = Source.CLOUD

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun stream(request: LlmRequest, onDelta: (String) -> Unit): LlmResult =
        withContext(Dispatchers.IO) {
            val config = configProvider()
            if (config.apiKey.isBlank() && !config.allowMissingKey) {
                return@withContext LlmResult(
                    text = InferenceSafety.failure(
                        "cloud bridge not configured — add an API key in Settings",
                    ),
                    source = Source.CLOUD,
                )
            }
            // 2026-12-06 review: allowMissingKey must NOT punch through the
            // https guard when the user has ACTUALLY TYPED a key (e.g. picked
            // the key-less Ollama preset and then added a secret) — a secret
            // over cleartext http is a key leak, never an accepted trade.
            val endpoint = InferenceSafety.validateEndpoint(
                config.baseUrl,
                config.allowMissingKey && config.apiKey.isBlank(),
            )
            if (endpoint != null) {
                return@withContext LlmResult(
                    text = InferenceSafety.failure(endpoint),
                    source = Source.CLOUD,
                )
            }

            val body = buildJsonObject {
                put("model", config.model)
                put("stream", true)
                put(
                    "temperature",
                    InferenceSafety.clampTemperature(request.temperature ?: config.temperature)
                        ?.toDouble() ?: 0.2,
                )
                put(
                    "max_tokens",
                    InferenceSafety.clampMaxTokens(request.maxTokens ?: config.maxTokens) ?: 8192,
                )
                put("messages", json.encodeToJsonElement(request.messages.map {
                    buildJsonObject {
                        put("role", it.role)
                        put("content", it.content)
                    }
                }))
            }

            val bodyJson = body.toString()
            if (InferenceSafety.promptTooLarge(bodyJson)) {
                return@withContext LlmResult(
                    text = InferenceSafety.failure(
                        "cloud request too large (${bodyJson.length} chars) — " +
                            "trim the workspace context",
                    ),
                    source = Source.CLOUD,
                )
            }

            val httpRequest = Request.Builder()
                .url(config.baseUrl.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer ${config.apiKey}")
                .header("Accept", "text/event-stream")
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            val sb = StringBuilder()
            client.newCall(httpRequest).execute().use { response ->
                if (!response.isSuccessful) {
                    // Bounded error-body read: a hostile/erroring endpoint can
                    // stream gigabytes before we cap it — peekBody reads at
                    // most 64 KB and never buffers the whole body.
                    val err = InferenceSafety.sanitize(
                        runCatching {
                            response.peekBody(MAX_ERROR_BODY_BYTES).string()
                        }.getOrDefault(""),
                        MAX_ERROR_CHARS,
                    )
                    return@withContext LlmResult(
                        text = InferenceSafety.failure("cloud HTTP ${response.code}: $err"),
                        source = Source.CLOUD,
                    )
                }
                val reader: BufferedReader = response.body?.charStream()?.buffered()
                    ?: return@withContext LlmResult(text = sb.toString(), source = Source.CLOUD)

                // Phase 2: bounded drain — a total-stream deadline plus a hard
                // character cap. readTimeout bounds a single stalled read; the
                // deadline below bounds the WHOLE stream so a provider that
                // dribbles keepalive lines forever cannot hold the app hostage.
                val deadline = System.nanoTime() + STREAM_DEADLINE_NANOS
                var timedOut = false
                var capped = false
                while (true) {
                    // 2026-12-07 review: chat cancel() cancelled the coroutine
                    // but the blocking readLine() kept the socket and the IO
                    // thread until the next line/read-timeout, and late deltas
                    // kept mutating the stream state. Check cancellation at
                    // EVERY loop head so a cancel exits promptly (the response
                    // is closed by use{} on the way out).
                    coroutineContext.ensureActive()
                    val line = reader.readLine() ?: break
                    if (System.nanoTime() > deadline) {
                        timedOut = true
                        break
                    }
                    val payload = line.removePrefix("data: ").trim()
                    when {
                        line.startsWith("data:") && payload == "[DONE]" -> break
                        line.startsWith("data:") -> {
                            val delta = extractDelta(payload)
                            if (delta.isNotEmpty() && sb.length < InferenceSafety.MAX_OUTPUT_CHARS) {
                                sb.append(delta)
                                onDelta(delta)
                            }
                            if (sb.length >= InferenceSafety.MAX_OUTPUT_CHARS && !capped) {
                                capped = true
                                // 2026-12-06 review: this is a LEGITIMATE cap
                                // marker, not a failure — it must NOT collide
                                // with the legacy failure sentinels (the old
                                // "[output truncated …" text made the router
                                // re-send the whole request to the other
                                // provider). Deliberately unbracketed.
                                val marker = "…(output truncated at " +
                                    InferenceSafety.MAX_OUTPUT_CHARS + " chars)"
                                sb.append('\n').append(marker)
                                onDelta("\n$marker")
                                break
                            }
                        }
                    }
                }
                if (timedOut) {
                    return@withContext LlmResult(
                        text = InferenceSafety.failure(
                            "cloud stream exceeded the total deadline " +
                                "(${STREAM_DEADLINE_MINUTES} min) — provider stalled",
                        ),
                        source = Source.CLOUD,
                    )
                }
            }
            LlmResult(text = sb.toString(), source = Source.CLOUD)
        }

    /** choices[0].delta.content from an SSE chunk; empty when absent. */
    private fun extractDelta(payload: String): String = runCatching {
        val obj: JsonObject = json.parseToJsonElement(payload).jsonObject
        val choices = obj["choices"]?.jsonArray ?: return ""
        val first = choices.firstOrNull()?.jsonObject ?: return ""
        first["delta"]?.jsonObject?.get("content")?.jsonPrimitive?.content ?: ""
    }.getOrDefault("")

    companion object {
        /** Curated BYOK presets from the strategy section of the report. */
        val PRESETS = listOf(
            ProviderConfig(
                name = "GLM Coding Plan",
                baseUrl = "https://open.bigmodel.cn/api/paas/v4",
                model = "glm-4.6",
            ),
            ProviderConfig(
                name = "GitHub Models",
                baseUrl = "https://models.github.ai/inference",
                model = "openai/gpt-4o-mini",
            ),
            ProviderConfig(
                name = "DeepSeek",
                baseUrl = "https://api.deepseek.com/v1",
                model = "deepseek-chat",
            ),
            // 2026-12-07 research sweep: the European option — Mistral's
            // La Plateforme is OpenAI-compatible; codestral is its coding
            // model. Bring-your-own-key only, like every preset here.
            ProviderConfig(
                name = "Mistral (Europe)",
                baseUrl = "https://api.mistral.ai/v1",
                model = "codestral-latest",
            ),
            ProviderConfig(
                name = "OpenRouter",
                baseUrl = "https://openrouter.ai/api/v1",
                model = "anthropic/claude-sonnet-4",
            ),
            ProviderConfig(
                name = "Ollama on PC (LAN)",
                baseUrl = "http://192.168.1.10:11434/v1",
                model = "qwen2.5-coder:7b",
                allowMissingKey = true,
            ),
        )

        /** Phase 2: caps and deadlines for the SSE drain. */
        const val STREAM_DEADLINE_MINUTES = 6L
        const val STREAM_DEADLINE_NANOS = STREAM_DEADLINE_MINUTES * 60 * 1_000_000_000L
        const val MAX_ERROR_CHARS = 400
        const val MAX_ERROR_BODY_BYTES = 64_000L
    }
}

@kotlinx.serialization.Serializable
data class ProviderConfig(
    val name: String = "GLM Coding Plan",
    val baseUrl: String = "https://open.bigmodel.cn/api/paas/v4",
    val apiKey: String = "",
    val model: String = "glm-4.6",
    val temperature: Float = 0.2f,
    val maxTokens: Int = 8192,
    /** Ollama / LM Studio endpoints need no key. */
    val allowMissingKey: Boolean = false,
)
