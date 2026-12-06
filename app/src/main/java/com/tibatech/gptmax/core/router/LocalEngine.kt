package com.tibatech.gptmax.core.router

import com.tibatech.gptmax.bridge.LlamaBridge
import com.tibatech.gptmax.bridge.OnTokenListener
import com.tibatech.gptmax.core.guardrails.InferenceSafety
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Local-first engine: wraps the JNI llama.cpp bridge behind [LlmClient].
 *
 * Prompt formatting uses ChatML, which matches Qwen2.5-Coder / Qwen3 chat
 * templates — the default local coder models for GpTMax.
 *
 * Phase 2 (external review, inference safety): rendered prompts above
 * [InferenceSafety.MAX_PROMPT_CHARS] are refused before they reach the
 * native engine (a giant prompt would pin the phone's memory for minutes),
 * sampling parameters are clamped, and the not-loaded failure now carries
 * the typed [InferenceSafety.FAILURE_PREFIX] marker so the router can
 * fall back to the cloud bridge.
 */
class LocalEngine(
    private val defaultMaxTokens: Int = 1024,
) : LlmClient {

    override val source: Source = Source.LOCAL

    private val generationMutex = Mutex()

    val isLoaded: Boolean
        get() = runCatching { LlamaBridge.nativeIsLoaded() }.getOrDefault(false)

    /**
     * Review #3: true while a generation holds the engine mutex. Model
     * management (load/unload/delete) must check this so a model file is
     * never removed underneath a running generation — chat streaming counts
     * too, not only agent runs.
     */
    val busy: Boolean
        get() = generationMutex.isLocked

    val lastError: String
        get() = runCatching { LlamaBridge.nativeLastError() }.getOrDefault("")

    suspend fun load(modelPath: String, nCtx: Int = 4096, nThreads: Int = 4): Boolean =
        withContext(Dispatchers.Default) {
            // 2026-12-06 review: a failed System.loadLibrary poisons this
            // object with ExceptionInInitializerError — nativeInit must never
            // surface an uncaught Error into a viewModelScope. Fail closed.
            runCatching {
                LlamaBridge.nativeInit(modelPath, nCtx, nThreads, /* nGpuLayers */ 0)
            }.getOrDefault(false)
        }

    /**
     * 2026-12-07 review: [nativeFree] takes the native engine mutex — calling
     * it on the MAIN dispatcher could freeze the UI behind a running
     * generation (ANR). Suspend + Default keeps load/unload symmetric.
     */
    suspend fun unload() {
        withContext(Dispatchers.Default) {
            runCatching { LlamaBridge.nativeFree() }
        }
    }

    fun cancel() {
        runCatching { LlamaBridge.nativeStop() }
    }

    override suspend fun stream(request: LlmRequest, onDelta: (String) -> Unit): LlmResult =
        withContext(Dispatchers.Default) {
            if (!isLoaded) {
                return@withContext LlmResult(
                    text = InferenceSafety.failure(
                        "local engine not loaded — download a GGUF model in Models",
                    ),
                    source = Source.LOCAL,
                )
            }
            val prompt = ChatML.render(request.messages)
            if (InferenceSafety.promptTooLarge(prompt)) {
                return@withContext LlmResult(
                    text = InferenceSafety.failure(
                        "prompt too large for the local engine " +
                            "(${prompt.length} > ${InferenceSafety.MAX_PROMPT_CHARS} chars)",
                    ),
                    source = Source.LOCAL,
                )
            }
            val maxTokens = InferenceSafety.clampMaxTokens(request.maxTokens ?: defaultMaxTokens)
                ?: defaultMaxTokens
            val temperature = InferenceSafety.clampTemperature(request.temperature ?: 0.2f)
                ?: 0.2f

            // 2026-12-06 review: withTimeout over a BLOCKING JNI call does
            // not stop the native generation — the timeout exception only
            // surfaced AFTER the native call returned, so the engine looked
            // hung and queued every later request behind it. On timeout or
            // scope cancellation we now drive the cooperative native stop
            // (the JNI token loop checks the flag between tokens).
            //
            // 2026-12-06 review: the INTERNAL deadline is no
            // longer rethrown as a cancellation. withTimeout throws
            // TimeoutCancellationException (a CancellationException), and
            // rethrowing it crossed InferenceRouter.completeWithFallback and
            // AgentCore's `if (t is CancellationException) throw t` — the run
            // ended with NO terminal event (ghost run, spinner stuck) and the
            // cloud fallback never fired. The internal deadline converts into
            // a TYPED failure the router can fall back on; a genuine EXTERNAL
            // cancellation still propagates.
            //
            // 2026-12-07 review fix: withTimeoutOrNull cannot interrupt a
            // BLOCKING JNI call — the deadline fired only AFTER the native
            // call returned, so a genuinely hung generation kept the engine
            // mutex forever and the Models screen refused load/unload. A
            // watchdog coroutine now drives the cooperative nativeStop()
            // (mutex-free by JNI contract) WHILE the call is in flight; when
            // it fired, the partial output becomes the SAME typed failure the
            // deadline path always produced.
            val text = try {
                generationMutex.withLock {
                    val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
                    val watchdog = launch {
                        delay(GENERATION_TIMEOUT_MS)
                        timedOut.set(true)
                        runCatching { LlamaBridge.nativeStop() }
                    }
                    try {
                        val generated = LlamaBridge.nativeGenerate(
                            prompt = prompt,
                            maxTokens = maxTokens,
                            temperature = temperature,
                            topP = 0.9f,
                            topK = 40,
                            grammar = request.grammar,
                            listener = object : OnTokenListener {
                                override fun onToken(piece: String) {
                                    onDelta(piece)
                                }
                            },
                        )
                        if (timedOut.get()) {
                            return@withContext LlmResult(
                                text = InferenceSafety.failure(
                                    "local generation exceeded the " +
                                        "${GENERATION_TIMEOUT_MS / 60_000} min budget — stopped",
                                ),
                                source = Source.LOCAL,
                            )
                        }
                        generated
                    } finally {
                        watchdog.cancel()
                    }
                }
            } catch (ce: CancellationException) {
                runCatching { LlamaBridge.nativeStop() }
                throw ce
            }
            LlmResult(text = text, source = Source.LOCAL)
        }

    private companion object {
        // Local 3B-class models on phones: generous, but bounded.
        const val GENERATION_TIMEOUT_MS = 10L * 60 * 1000
    }
}

/** ChatML formatting used by Qwen-family chat models. */
object ChatML {
    fun render(messages: List<ChatMessage>): String = buildString {
        for (m in messages) {
            append("<|im_start|>").append(m.role).append('\n')
                .append(m.content)
                .append("<|im_end|>\n")
        }
        append("<|im_start|>assistant\n")
    }
}
