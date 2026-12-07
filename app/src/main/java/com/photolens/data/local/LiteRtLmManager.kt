package com.photolens.data.local

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.*
import com.photolens.data.local.adapters.GemmaAdapter
import com.photolens.data.local.adapters.ModelAdapter
import com.photolens.data.model.AppSettings
import com.photolens.data.model.JsonModel
import com.photolens.data.model.ResponseLength
import com.photolens.util.currentModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import com.photolens.data.model.Backend as AppBackend

data class StreamResult(
    val text: String = "",
    val thoughts: String? = null,
    val isDone: Boolean = false
)

data class AnalysisResult(
    val text: String,
    val thoughts: String? = null
)

/** An image to attach to a chat turn. [key] identifies the photo so it is attached only once. */
data class ChatImage(val key: String, val path: String)

/** The chat session this caller owned was ended or taken over by another screen. */
class ChatSessionLostException : IllegalStateException("The chat session was closed. Please try again.")

/** No model file is available for the selected model. */
class ModelNotDownloadedException : IllegalStateException("No AI model is downloaded. Download one in Settings → AI Models.")

/**
 * Owns the LiteRT-LM engine and its single Conversation.
 *
 * LiteRT-LM allows only one Conversation per Engine at a time, so:
 *  - The engine is created lazily on first use (not at app launch) and can be released under memory pressure.
 *  - A chat screen claims the engine with [prepareChatSession], which returns a token. While a chat owns it,
 *    description/OCR/classification requests *wait* (they don't fail) and resume once the chat ends.
 *  - [endChatSession] only acts if the token is still current, so a late cleanup from a destroyed screen can
 *    never close a newer screen's chat.
 *  - Description-style requests each get a fresh, short-lived Conversation so no context leaks between photos.
 */
@Singleton
class LiteRtLmManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) {
    private val managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // ── Engine ────────────────────────────────────────────────────────────────
    @Volatile private var engine: Engine? = null
    @Volatile private var engineModelId: String? = null
    private val initMutex = Mutex()

    // ── Session ───────────────────────────────────────────────────────────────
    /** Guards [activeSession] and everything that talks to the native conversation. */
    private val sessionMutex = Mutex()
    private var activeSession: Conversation? = null

    private val tokenCounter = AtomicLong(0)
    private val chatOwner = MutableStateFlow<Long?>(null)
    /** True while a chat screen owns the engine. Description work pauses and resumes afterwards. */
    val chatActive: StateFlow<Boolean> = chatOwner.map { it != null }.stateIn(managerScope, SharingStarted.Eagerly, false)
    private val sentImages = mutableSetOf<String>()

    // ── Tool set for photo classification ─────────────────────────────────────
    private class PhotoAnalysisToolSet : ToolSet {
        /** Arguments of the most recent call, captured here because automatic tool calling may consume them. */
        @Volatile var lastArgs: Map<String, Any?>? = null

        @Tool(description = "Provides structured analysis of a photo to categorize it.")
        fun analyze_photo(
            @ToolParam(description = "List of categories. Allowed: Nature, People, Food, Documents, Travel, Architecture, Pets, Sports, Other.")
            categories: List<String>,
            @ToolParam(description = "List of 3-5 relevant keywords or tags for the photo.")
            tags: List<String>,
            @ToolParam(description = "Perceived mood or atmosphere (e.g., Happy, Gloomy, Energetic, Peaceful).")
            mood: String,
            @ToolParam(description = "Brief technical quality assessment (e.g., well-lit, blurry, sharp, overexposed).")
            technicalQuality: String,
            @ToolParam(description = "Optional short description.")
            description: String? = null
        ): Map<String, String> {
            lastArgs = mapOf(
                "categories" to categories, "tags" to tags, "mood" to mood,
                "technicalQuality" to technicalQuality, "description" to description
            )
            return mapOf("status" to "success")
        }
    }

    private fun adapterFor(@Suppress("UNUSED_PARAMETER") model: JsonModel): ModelAdapter = GemmaAdapter()

    // ── Initialisation ────────────────────────────────────────────────────────

    fun isReady() = engine != null

    @OptIn(ExperimentalApi::class)
    suspend fun initialize(settings: AppSettings) {
        if (engine != null) return
        initMutex.withLock {
            if (engine != null) return@withLock
            val model = currentModel(context, settings.currentModelId)
            if (!ModelDownloadService.isModelDownloaded(context, model.filename)) throw ModelNotDownloadedException()
            val modelFile = ModelDownloadService.getModelFile(context, model.filename)

            withContext(Dispatchers.IO) {
                val forceCpu = model.preferredBackend.equals("cpu", ignoreCase = true)
                val backend = if (forceCpu || settings.aiBackend == AppBackend.CPU) Backend.CPU() else Backend.GPU()
                ExperimentalFlags.enableSpeculativeDecoding = true

                val newEngine = Engine(
                    EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = backend,
                        // Follow the user's choice for vision too: forcing GPU breaks devices without OpenCL.
                        visionBackend = if (model.visionSupport) backend else null,
                        cacheDir = context.cacheDir.path
                    )
                )
                try {
                    newEngine.initialize()
                } catch (e: Throwable) {
                    runCatching { newEngine.close() }
                    throw e
                }
                engine = newEngine
                engineModelId = model.id
            }
        }
    }

    private suspend fun ensureReady(settings: AppSettings): Engine {
        engine?.let { return it }
        initialize(settings)
        return engine ?: throw IllegalStateException("AI engine failed to start.")
    }

    private fun samplerFor(settings: AppSettings) = SamplerConfig(
        topK = settings.topK,
        topP = settings.topP.toDouble(),
        temperature = settings.temperature.toDouble()
    )

    private fun lengthInstruction(length: ResponseLength) = when (length) {
        ResponseLength.BRIEF -> "Keep it brief: one or two sentences."
        ResponseLength.BALANCED -> "Keep it concise: a short paragraph."
        ResponseLength.DETAILED -> "Be detailed and thorough."
        ResponseLength.EXTREMELY_DETAILED -> "Be extremely comprehensive and exhaustive."
    }

    /** Replaces the active conversation. Must hold [sessionMutex]. */
    private fun openSession(eng: Engine, config: ConversationConfig): Conversation {
        activeSession?.let { runCatching { it.close() } }
        activeSession = null
        return eng.createConversation(config).also { activeSession = it }
    }

    private fun closeSessionLocked() {
        activeSession?.let { runCatching { it.close() } }
        activeSession = null
        sentImages.clear()
    }

    /**
     * Waits until no chat owns the engine, then runs [block] holding [sessionMutex].
     * Re-checks under the lock so a chat that started in between is never interrupted.
     */
    private suspend fun <T> withDescriptionSlot(block: suspend () -> T): T {
        while (true) {
            chatOwner.first { it == null }
            sessionMutex.lock()
            if (chatOwner.value != null) {
                sessionMutex.unlock()
                continue
            }
            try {
                return block()
            } finally {
                sessionMutex.unlock()
            }
        }
    }

    private fun descriptionConfig(model: JsonModel, settings: AppSettings, tools: List<ToolProvider>? = null): ConversationConfig {
        val adapter = adapterFor(model)
        val detail = if (settings.provideTechnicalDetails)
            "\nInclude technical details such as lighting, composition and image quality when relevant." else ""
        val system = adapter.getSystemInstruction() +
            "\n${lengthInstruction(settings.responseLength)}" +
            "\nAlways respond in the language with code: ${settings.responseLanguage}." + detail
        return adapter.createConversationConfig(samplerFor(settings), system, tools)
    }

    // ── Chat ──────────────────────────────────────────────────────────────────

    /**
     * Claims the engine for a chat screen. Any previous chat is closed. Returns the token the
     * caller must pass to [askQuestionStreaming], [resetChat] and [endChatSession].
     * Throws [ModelNotDownloadedException] if no model is available.
     */
    suspend fun prepareChatSession(settings: AppSettings): Long {
        val eng = ensureReady(settings)
        val model = currentModel(context, settings.currentModelId)
        val token = tokenCounter.incrementAndGet()
        // Claim first so queued description work stops trying to take the slot.
        chatOwner.value = token
        sessionMutex.withLock {
            if (chatOwner.value != token) throw ChatSessionLostException()
            sentImages.clear()
            openSession(eng, chatConfig(model, settings))
        }
        return token
    }

    private fun chatConfig(model: JsonModel, settings: AppSettings): ConversationConfig {
        val detail = if (settings.provideTechnicalDetails)
            "Include technical details like lighting, composition and quality when relevant." else ""
        val system = """
            You are a helpful assistant in a photo gallery app. The user shares photos and asks about them.
            Answer accurately based on what is visible. If something cannot be determined from the photos, say so.
            When several photos are attached, refer to them as Photo 1, Photo 2 and so on, in the order given.
            ${lengthInstruction(settings.responseLength)}
            $detail
            Always respond in the language with code: ${settings.responseLanguage}.
        """.trimIndent()
        return adapterFor(model).createConversationConfig(samplerFor(settings), system)
    }

    /** Starts a fresh conversation for the same owner (e.g. after an error or "clear chat"). */
    suspend fun resetChat(token: Long, settings: AppSettings) {
        val eng = ensureReady(settings)
        val model = currentModel(context, settings.currentModelId)
        sessionMutex.withLock {
            if (chatOwner.value != token) throw ChatSessionLostException()
            sentImages.clear()
            openSession(eng, chatConfig(model, settings))
        }
    }

    /** Releases the engine from a chat screen. A stale token (a newer chat took over) is ignored. */
    suspend fun endChatSession(token: Long) {
        sessionMutex.withLock {
            if (chatOwner.value != token) return
            closeSessionLocked()
            chatOwner.value = null
        }
    }

    fun endChatSessionAsync(token: Long) {
        managerScope.launch { endChatSession(token) }
    }

    /**
     * Streams an answer. Images whose [ChatImage.key] were already attached in this conversation are
     * not re-sent, so follow-up questions don't refill the context window with the same pixels.
     * On failure the conversation is reset (the next question starts clean) and the error rethrown.
     */
    fun askQuestionStreaming(
        token: Long,
        images: List<ChatImage>,
        prompt: String,
        settings: AppSettings
    ): Flow<StreamResult> = flow {
        val eng = ensureReady(settings)
        val model = currentModel(context, settings.currentModelId)
        sessionMutex.withLock {
            if (chatOwner.value != token) throw ChatSessionLostException()
            val session = activeSession ?: openSession(eng, chatConfig(model, settings))
            val newImages = images.filter { it.key !in sentImages }
            val contents = Contents.of(*adapterFor(model).buildAskContent(newImages.map { it.path }, prompt).toTypedArray())
            try {
                session.sendMessageAsync(contents).collect { message -> emit(StreamResult(message.toString())) }
                sentImages += newImages.map { it.key }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Chat turn failed; resetting conversation", e)
                sentImages.clear()
                runCatching { openSession(eng, chatConfig(model, settings)) }
                throw e
            }
            emit(StreamResult(isDone = true))
        }
    }.flowOn(Dispatchers.IO)

    // ── Description / OCR / classification ────────────────────────────────────

    /**
     * Streams a one-shot answer about a single image in a fresh conversation. Waits while a chat
     * screen owns the engine.
     */
    fun streamDescription(imagePath: String, prompt: String, settings: AppSettings): Flow<StreamResult> = channelFlow {
        val eng = ensureReady(settings)
        val model = currentModel(context, settings.currentModelId)
        withDescriptionSlot {
            val session = openSession(eng, descriptionConfig(model, settings))
            var finished = false
            try {
                val contents = Contents.of(*adapterFor(model).buildAnalysisContent(imagePath, prompt).toTypedArray())
                session.sendMessageAsync(contents).collect { message -> send(StreamResult(message.toString())) }
                finished = true
                send(StreamResult(isDone = true))
            } finally {
                // Stopped early (pre-empted or cancelled): halt native generation before closing.
                if (!finished) runCatching { session.cancelProcess() }
                closeSessionLocked()
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Categorises a photo with the analyze_photo tool. Returns JSON with at least a `categories` array. */
    suspend fun classifyPhoto(imagePath: String, settings: AppSettings): AnalysisResult = withContext(Dispatchers.IO) {
        val eng = ensureReady(settings)
        val model = currentModel(context, settings.currentModelId)
        withDescriptionSlot {
            val toolSet = PhotoAnalysisToolSet()
            val tools = if (model.toolCall) listOf(tool(toolSet)) else null
            val session = openSession(eng, descriptionConfig(model, settings, tools))
            try {
                val prompt = if (model.toolCall)
                    "Categorize this photo using the analyze_photo tool. Determine the categories, tags, mood, and technical quality."
                else
                    "Categorize this photo. Reply only with JSON like {\"categories\":[...],\"tags\":[...],\"mood\":\"...\"}. " +
                        "Allowed categories: Nature, People, Food, Documents, Travel, Architecture, Pets, Sports, Other."
                val contents = Contents.of(*adapterFor(model).buildAnalysisContent(imagePath, prompt).toTypedArray())
                val response = cancellableBlocking(session) { session.sendMessage(contents) }
                val args: Map<*, *>? = toolSet.lastArgs
                    ?: response.toolCalls.firstOrNull()?.arguments as? Map<*, *>
                AnalysisResult(adapterFor(model).processResponse(response.toString(), args))
            } finally {
                closeSessionLocked()
            }
        }
    }

    /**
     * Runs a blocking native call; if the coroutine is cancelled meanwhile, asks the conversation to
     * stop so the call returns early instead of holding the engine.
     */
    private suspend fun <T> cancellableBlocking(session: Conversation, block: () -> T): T = coroutineScope {
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val watcher = launch(Dispatchers.IO) {
            try { awaitCancellation() } finally { if (!done.get()) runCatching { session.cancelProcess() } }
        }
        try {
            block().also { ensureActive() }
        } finally {
            done.set(true)
            watcher.cancel()
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    /** Rebuilds the engine with new settings (backend change) if it is loaded and idle. */
    fun reinitialize() {
        managerScope.launch {
            if (engine == null) return@launch
            shutdown()
        }
    }

    /** Frees the engine under memory pressure, unless a chat or request is using it. */
    fun releaseIfIdle() {
        managerScope.launch {
            if (chatOwner.value != null) return@launch
            if (!initMutex.tryLock()) return@launch
            try {
                if (!sessionMutex.tryLock()) return@launch
                try {
                    closeSessionLocked()
                    engine?.let { runCatching { it.close() } }
                    engine = null
                    engineModelId = null
                } finally {
                    sessionMutex.unlock()
                }
            } finally {
                initMutex.unlock()
            }
        }
    }

    /** Full teardown (model switch / delete). Any open chat is ended. */
    suspend fun shutdown() {
        initMutex.withLock {
            sessionMutex.withLock {
                closeSessionLocked()
                chatOwner.value = null
            }
            engine?.let { runCatching { it.close() } }
            engine = null
            engineModelId = null
        }
    }

    /** The model id the loaded engine was built from, or null if none is loaded. */
    fun loadedModelId(): String? = engineModelId

    companion object { private const val TAG = "LiteRtLmManager" }
}
