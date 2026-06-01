package com.photolens.data.local

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.ai.edge.litertlm.*
import com.photolens.data.local.adapters.*
import com.photolens.data.model.Backend as AppBackend
import com.photolens.data.model.JsonModel
import com.photolens.data.model.ResponseLength
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

data class StreamResult(
    val text: String = "",
    val thoughts: String? = null,
    val isDone: Boolean = false
)

data class AnalysisResult(
    val text: String,
    val thoughts: String? = null
)

/**
 * Gemma 4 / LiteRT-LM constraint: only ONE Conversation may exist at a time on a given Engine.
 * Creating a second Conversation while the first is still open throws an error from the native layer.
 *
 * Architecture we use here:
 *   - A single nullable [activeSession] slot protected by [sessionMutex].
 *   - A [SessionMode] tag so we know what the current session is configured for.
 *   - Before creating any new Conversation we always close the existing one first.
 *   - [analyzePhoto] switches to DESCRIPTION mode, runs, then either:
 *       a) keeps the session open for the next description (if no chat session is needed), or
 *       b) is superseded by [prepareChatSession] which switches to CHAT mode.
 *   - [prepareChatSession] switches to CHAT mode; background description requests wait on
 *     the mutex and will get the session back once chat ends via [endChatSession].
 *   - [endChatSession] closes the CHAT session and re-opens a DESCRIPTION session so
 *     background generation can resume immediately when the user leaves AskScreen.
 */
@Singleton
class LiteRtLmManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) {
    private val managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // ── Engine ────────────────────────────────────────────────────────────────
    private var engine: Engine? = null
    private val initMutex = Mutex()
    @Volatile private var isInitialized = false

    // ── Single session slot ───────────────────────────────────────────────────
    private enum class SessionMode { NONE, DESCRIPTION, CHAT }

    private var activeSession: Conversation? = null
    private var sessionMode: SessionMode = SessionMode.NONE
    private var chatMessageCount = 0

    /**
     * ONE mutex governs the entire session lifecycle.
     * No two callers can create, use, or close the session concurrently.
     */
    private val sessionMutex = Mutex()

    // ── Tool set for photo analysis ───────────────────────────────────────────
    private class PhotoAnalysisToolSet : ToolSet {
        @Tool(description = "Provides detailed structured analysis of a photo.")
        fun analyze_photo(
            @ToolParam(description = "A natural, concise description of the photo (under 3 sentences).")
            description: String,
            @ToolParam(description = "List of categories. Allowed: Nature, People, Food, Documents, Travel, Architecture, Pets, Sports, Other.")
            categories: List<String>,
            @ToolParam(description = "List of 3-5 relevant keywords or tags for the photo.")
            tags: List<String>,
            @ToolParam(description = "Perceived mood or atmosphere (e.g., Happy, Gloomy, Energetic, Peaceful).")
            mood: String,
            @ToolParam(description = "Brief technical quality assessment (e.g., well-lit, blurry, sharp, overexposed).")
            technicalQuality: String
        ): Map<String, String> = mapOf("status" to "success")
    }

    private fun getAdapter(model: JsonModel): ModelAdapter = GemmaAdapter()

    // ── Initialisation ────────────────────────────────────────────────────────

    @OptIn(ExperimentalApi::class)
    suspend fun initialize(settings: com.photolens.data.model.AppSettings) {
        if (isInitialized) return

        initMutex.withLock {
            if (isInitialized) return@withLock

            val models = com.photolens.util.loadModels(context)
            val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()

            if (!ModelDownloadService.isModelDownloaded(context, currentModel.filename)) {
                throw IllegalStateException("Model file not found or incomplete")
            }
            val modelFile = ModelDownloadService.getModelFile(context, currentModel.filename)

            try {
                withContext(Dispatchers.IO) {
                    val preferredBackend = currentModel.preferredBackend.lowercase()
                    val engineBackend = if (preferredBackend == "cpu") Backend.CPU()
                    else when (settings.aiBackend) {
                        AppBackend.GPU -> Backend.GPU()
                        AppBackend.CPU -> Backend.CPU()
                    }
                    val visionBackend = if (currentModel.visionSupport) {
                        if (preferredBackend == "cpu") Backend.CPU() else Backend.GPU()
                    } else null

                    ExperimentalFlags.enableSpeculativeDecoding = true

                    val newEngine = Engine(
                        EngineConfig(
                            modelPath = modelFile.absolutePath,
                            backend = engineBackend,
                            visionBackend = visionBackend ?: engineBackend,
                            cacheDir = context.cacheDir.path
                        )
                    )
                    newEngine.initialize()
                    engine = newEngine

                    // Open the first (and only) session in DESCRIPTION mode.
                    // No chat session exists yet; we create it lazily in prepareChatSession().
                    openDescriptionSession(newEngine, currentModel, settings)
                    isInitialized = true
                }
            } catch (e: Exception) {
                isInitialized = false
                throw e
            }
        }
    }

    // ── Session helpers (all must be called while already holding sessionMutex) ─

    /**
     * Close whatever session is currently open (if any) and open a new DESCRIPTION session.
     * MUST be called inside sessionMutex.withLock { }.
     */
    private fun openDescriptionSession(
        eng: Engine,
        model: JsonModel,
        settings: com.photolens.data.model.AppSettings
    ) {
        activeSession?.close()
        activeSession = null
        sessionMode = SessionMode.NONE

        val adapter = getAdapter(model)
        val detailInstruction = if (settings.provideTechnicalDetails)
            "\nInclude technical details like lighting, resolution, and quality when relevant." else ""
        val systemInstruction = adapter.getSystemInstruction() +
            "\nAlways respond in language code: ${settings.responseLanguage}." +
            detailInstruction
        val config = adapter.createConversationConfig(
            samplerConfig = SamplerConfig(
                topK = settings.topK,
                topP = settings.topP.toDouble(),
                temperature = settings.temperature.toDouble()
            ),
            systemInstruction = systemInstruction,
            tools = if (model.toolCall) listOf(tool(PhotoAnalysisToolSet())) else null
        )
        // Only one createConversation call happens at a time; the previous session
        // was closed above before this line executes.
        activeSession = eng.createConversation(config)
        sessionMode = SessionMode.DESCRIPTION
    }

    /**
     * Close whatever session is currently open and open a new CHAT session.
     * MUST be called inside sessionMutex.withLock { }.
     */
    private fun openChatSession(
        eng: Engine,
        model: JsonModel,
        settings: com.photolens.data.model.AppSettings
    ) {
        activeSession?.close()
        activeSession = null
        sessionMode = SessionMode.NONE
        chatMessageCount = 0

        val adapter = getAdapter(model)

        val lengthInstruction = when (settings.responseLength) {
            ResponseLength.BRIEF -> "Provide a brief, one-sentence answer."
            ResponseLength.BALANCED -> "Provide a concise answer (under 3 sentences)."
            ResponseLength.DETAILED -> "Provide a detailed, thorough answer."
            ResponseLength.EXTREMELY_DETAILED -> "Provide an extremely comprehensive and exhaustive answer."
        }
        val detailInstruction = if (settings.provideTechnicalDetails)
            "Include technical details like lighting, resolution, and quality if relevant." else ""

        val config = adapter.createConversationConfig(
            samplerConfig = SamplerConfig(
                topK = settings.topK,
                topP = settings.topP.toDouble(),
                temperature = settings.temperature.toDouble()
            ),
            systemInstruction = """
                You are a helpful visual assistant for blind or low-vision users.
                Always respond in language code: ${settings.responseLanguage}.
                $lengthInstruction
                $detailInstruction
                Answer accurately based on the visual evidence.
            """.trimIndent()
        )
        activeSession = eng.createConversation(config)
        sessionMode = SessionMode.CHAT
    }

    // ── Public API ────────────────────────────────────────────────────────────

    private suspend fun ensureReady() {
        if (isInitialized) return
        initialize(settingsDataStore.settings.first())
    }

    /**
     * Called by AskViewModel when the user opens AskScreen.
     * Closes the current DESCRIPTION session and opens a CHAT session.
     * Returns false only if the engine itself failed to initialise.
     */
    suspend fun prepareChatSession(settings: com.photolens.data.model.AppSettings): Boolean {
        ensureReady()
        val eng = engine ?: return false

        val models = com.photolens.util.loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()

        sessionMutex.withLock {
            // Close the description session (or any leftover chat session).
            // This is the ONLY place a CHAT session is ever created.
            openChatSession(eng, currentModel, settings)
        }
        return true
    }

    /**
     * Called by AskViewModel.onCleared() when AskScreen is destroyed.
     * Closes the CHAT session and re-opens a DESCRIPTION session so
     * background photo description can resume without requiring a full re-init.
     */
    suspend fun endChatSession() {
        val eng = engine ?: return
        val settings = settingsDataStore.settings.first()
        val models = com.photolens.util.loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()

        sessionMutex.withLock {
            openDescriptionSession(eng, currentModel, settings)
        }
    }

    fun endChatSessionAsync() {
        managerScope.launch {
            endChatSession()
        }
    }

    /**
     * Analyse a photo. Uses the DESCRIPTION session.
     * If the session is currently in CHAT mode this call will wait on sessionMutex
     * until the chat session ends — it will NOT try to create a second session.
     */
    suspend fun analyzePhoto(
        photoUri: Uri,
        model: JsonModel,
        settings: com.photolens.data.model.AppSettings,
        includeThoughts: Boolean? = null
    ): AnalysisResult {
        ensureReady()

        return sessionMutex.withLock {
            // If the session was switched to CHAT (user opened AskScreen during a
            // background generation run), we cannot use it for description.
            // Throw a clear error so PhotoRepository can mark the photo as NOT_GENERATED
            // rather than silently corrupting the chat session.
            if (sessionMode != SessionMode.DESCRIPTION) {
                throw IllegalStateException("Cannot analyse photo while chat session is active. Retry after AskScreen is closed.")
            }

            val eng = engine ?: throw IllegalStateException("Engine not initialised.")

            // Reset the session for each photo so previous conversation history never
            // biases or slows down the current analysis.
            openDescriptionSession(eng, model, settings)

            val session = activeSession
                ?: throw IllegalStateException("Description session not initialised.")

            withContext(Dispatchers.IO) {
                var pfd: ParcelFileDescriptor? = null
                try {
                    val lengthInstruction = when (settings.responseLength) {
                        ResponseLength.BRIEF -> "Provide a brief, one-sentence description focusing on the main subject."
                        ResponseLength.BALANCED -> "Provide a descriptive, balanced output for the main subject and the background (under 3 sentences)."
                        ResponseLength.DETAILED -> "Provide a detailed, step-by-step description of each subject in the image."
                        ResponseLength.EXTREMELY_DETAILED -> "Provide an extremely detailed, full-pass description of every element in the image for best-in-class understanding."
                    }
                    val languageInstruction = "Response in language code: ${settings.responseLanguage}."
                    val detailInstruction = if (settings.provideTechnicalDetails)
                        "Include technical details like lighting, resolution, and quality if relevant." else ""

                    val basePrompt = if (model.toolCall)
                        "Analyze this photo using the analyze_photo tool. $lengthInstruction $languageInstruction $detailInstruction"
                    else "$lengthInstruction $languageInstruction $detailInstruction"

                    val imagePath = if (photoUri.scheme == "file") {
                        photoUri.path ?: throw IllegalArgumentException("Invalid path")
                    } else {
                        pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                            ?: throw IllegalArgumentException("Cannot open $photoUri")
                        "/proc/self/fd/${pfd.fd}"
                    }

                    val contents = Contents.of(*getAdapter(model).buildAnalysisContent(imagePath, basePrompt).toTypedArray())
                    val response = session.sendMessage(contents)
                    val processedText = getAdapter(model).processResponse(response.toString().trim(), response.toolCalls)
                    AnalysisResult(processedText, null)
                } finally {
                    pfd?.close()
                }
            }
        }
    }

    /**
     * Stream a question/answer turn. Uses the CHAT session.
     * Will throw clearly if called without a prior prepareChatSession().
     */
    fun askQuestionStreaming(
        photoUri: Uri,
        prompt: String,
        settings: com.photolens.data.model.AppSettings,
        includeThoughts: Boolean? = null
    ): Flow<StreamResult> = flow {
        ensureReady()

        sessionMutex.withLock {
            if (sessionMode != SessionMode.CHAT) {
                throw IllegalStateException("askQuestionStreaming called but session is not in CHAT mode. Call prepareChatSession first.")
            }

            val session = activeSession
                ?: throw IllegalStateException("Chat session not initialised.")

            var pfd: ParcelFileDescriptor? = null
            try {
                val imagePath = if (photoUri.scheme == "file") {
                    photoUri.path ?: throw IllegalArgumentException("Invalid path")
                } else {
                    pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                        ?: throw IllegalArgumentException("Cannot open $photoUri")
                    "/proc/self/fd/${pfd.fd}"
                }

                val lengthInstruction = when (settings.responseLength) {
                    com.photolens.data.model.ResponseLength.BRIEF -> "Reply in one sentence only."
                    com.photolens.data.model.ResponseLength.BALANCED -> "Reply concisely in under three sentences."
                    com.photolens.data.model.ResponseLength.DETAILED -> "Reply with a detailed answer."
                    com.photolens.data.model.ResponseLength.EXTREMELY_DETAILED -> "Reply with a comprehensive, exhaustive answer."
                }
                val effectivePrompt = "$prompt\n\n[$lengthInstruction Respond in language: ${settings.responseLanguage}.]"
                val contents = if (chatMessageCount == 0) {
                    Contents.of(
                        Content.ImageFile(imagePath),
                        Content.Text(effectivePrompt)
                    )
                } else {
                    Contents.of(
                        Content.Text(effectivePrompt)
                    )
                }
                session.sendMessageAsync(contents).collect { message ->
                    emit(StreamResult(message.toString(), null))
                }
                chatMessageCount++
                emit(StreamResult(isDone = true))
            } finally {
                pfd?.close()
            }
        }
    }

    /**
     * Stream a one-shot prompt against the DESCRIPTION session (e.g. OCR, fallback descriptions).
     * Safe to call from any context that is NOT in CHAT mode.
     */
    fun streamFromDescriptionSession(
        photoUri: Uri,
        prompt: String,
        settings: com.photolens.data.model.AppSettings
    ): Flow<StreamResult> = flow {
        ensureReady()

        sessionMutex.withLock {
            if (sessionMode != SessionMode.DESCRIPTION) {
                throw IllegalStateException("Cannot use description session while chat is active.")
            }

            val eng = engine ?: throw IllegalStateException("Engine not initialised.")
            val models = com.photolens.util.loadModels(context)
            val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()

            openDescriptionSession(eng, currentModel, settings)

            val session = activeSession ?: throw IllegalStateException("Description session not initialised.")

            var pfd: ParcelFileDescriptor? = null
            try {
                val imagePath = if (photoUri.scheme == "file") {
                    photoUri.path ?: throw IllegalArgumentException("Invalid path")
                } else {
                    pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                        ?: throw IllegalArgumentException("Cannot open $photoUri")
                    "/proc/self/fd/${pfd.fd}"
                }

                val contents = Contents.of(*getAdapter(currentModel).buildAnalysisContent(imagePath, prompt).toTypedArray())
                session.sendMessageAsync(contents).collect { message ->
                    emit(StreamResult(message.toString(), null))
                }
                emit(StreamResult(isDone = true))
            } finally {
                pfd?.close()
            }
        }
    }

    fun isReady() = isInitialized

    /**
     * Full teardown. Closes the active session and shuts down the engine.
     * Called by ModelConfigViewModel when the user switches models.
     */
    suspend fun shutdown() {
        initMutex.withLock {
            sessionMutex.withLock {
                activeSession?.close()
                activeSession = null
                sessionMode = SessionMode.NONE
            }
            engine?.close()
            engine = null
            isInitialized = false
        }
    }
}
