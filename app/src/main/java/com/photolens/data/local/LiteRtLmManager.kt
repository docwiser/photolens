package com.photolens.data.local

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.ai.edge.litertlm.*
import com.photolens.data.local.adapters.*
import com.photolens.data.model.Backend as AppBackend
import com.photolens.data.model.JsonModel
import com.photolens.data.model.ResponseMode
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

@Singleton
class LiteRtLmManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) {
    private var engine: Engine? = null
    private var descriptionSession: Conversation? = null
    private var activeChatSession: Conversation? = null

    private val initMutex = Mutex()
    private val conversationMutex = Mutex()

    @Volatile private var isInitialized = false

    private class PhotoAnalysisToolSet : ToolSet {
        @Tool(description = "Provides detailed structured analysis of a photo.")
        fun analyze_photo(
            @ToolParam(description = "A natural, concise description of the photo (under 3 sentences).")
            description: String,
            @ToolParam(description = "List of categories that best fit the image. Allowed values: Nature, People, Food, Documents, Travel, Architecture, Pets, Sports, Other.")
            categories: List<String>,
            @ToolParam(description = "List of 3-5 relevant keywords or tags for the photo.")
            tags: List<String>,
            @ToolParam(description = "The perceived mood or atmosphere of the photo (e.g., Happy, Gloomy, Energetic, Peaceful).")
            mood: String,
            @ToolParam(description = "A brief assessment of the photo's technical quality (e.g., well-lit, blurry, sharp, overexposed).")
            technicalQuality: String
        ): Map<String, String> {
            return mapOf("status" to "success")
        }
    }

    private fun getAdapter(model: JsonModel): ModelAdapter {
        return GemmaAdapter()
    }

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
                    val engineBackend = if (preferredBackend == "cpu") {
                        Backend.CPU()
                    } else {
                        when (settings.aiBackend) {
                            AppBackend.GPU -> Backend.GPU()
                            AppBackend.CPU -> Backend.CPU()
                        }
                    }
                    val visionBackend = if (currentModel.visionSupport) {
                        if (preferredBackend == "cpu") Backend.CPU() else Backend.GPU()
                    } else null

                    val engineConfig = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = engineBackend,
                        visionBackend = visionBackend ?: engineBackend,
                        cacheDir = context.cacheDir.path
                    )
                    val newEngine = Engine(engineConfig)
                    newEngine.initialize()
                    engine = newEngine
                    
                    // Warm up description session
                    val adapter = getAdapter(currentModel)
                    val samplerConfig = SamplerConfig(
                        topK = settings.topK,
                        topP = settings.topP.toDouble(),
                        temperature = settings.temperature.toDouble()
                    )
                    val conversationConfig = adapter.createConversationConfig(
                        samplerConfig = samplerConfig,
                        systemInstruction = adapter.getSystemInstruction(),
                        tools = if (currentModel.toolCall) listOf(tool(PhotoAnalysisToolSet())) else null
                    )
                    descriptionSession = newEngine.createConversation(conversationConfig)

                    isInitialized = true
                }
            } catch (e: Exception) {
                isInitialized = false
                throw e
            }
        }
    }

    suspend fun prepareChatSession(settings: com.photolens.data.model.AppSettings): Boolean {
        if (!isInitialized) initialize(settings)
        
        val eng = engine ?: return false
        val models = com.photolens.util.loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()
        val adapter = getAdapter(currentModel)

        val samplerConfig = SamplerConfig(
            topK = settings.topK,
            topP = settings.topP.toDouble(),
            temperature = settings.temperature.toDouble()
        )
        
        val lengthInstruction = when(settings.responseLength) {
            ResponseLength.BRIEF -> "Provide a brief, one-sentence answer."
            ResponseLength.BALANCED -> "Provide a concise answer (under 3 sentences)."
            ResponseLength.DETAILED -> "Provide a detailed, thorough answer."
            ResponseLength.EXTREMELY_DETAILED -> "Provide an extremely comprehensive and exhaustive answer."
        }
        
        val detailInstruction = if (settings.provideTechnicalDetails) {
            "Include technical details like lighting, resolution, and quality if relevant."
        } else ""

        val systemInstruction = """
            You are a helpful visual assistant for blind or low-vision users.
            Always respond in language code: ${settings.responseLanguage}.
            $lengthInstruction
            $detailInstruction
            Answer accurately based on the visual evidence.
        """.trimIndent()

        val conversationConfig = adapter.createConversationConfig(
            samplerConfig = samplerConfig,
            systemInstruction = systemInstruction
        )

        conversationMutex.withLock {
            activeChatSession?.close()
            activeChatSession = eng.createConversation(conversationConfig)
        }
        return true
    }

    fun endChatSession() {
        activeChatSession?.close()
        activeChatSession = null
    }

    private suspend fun ensureReady() {
        if (isInitialized) return
        val settings = settingsDataStore.settings.first()
        initialize(settings)
    }

    suspend fun analyzePhoto(
        photoUri: Uri,
        model: JsonModel,
        settings: com.photolens.data.model.AppSettings,
        includeThoughts: Boolean? = null
    ): AnalysisResult {
        ensureReady()
        val adapter = getAdapter(model)

        return conversationMutex.withLock {
            val session = descriptionSession ?: throw IllegalStateException("Description session not initialized")
            withContext(Dispatchers.IO) {
                var pfd: ParcelFileDescriptor? = null
                try {
                    val lengthInstruction = when(settings.responseLength) {
                        ResponseLength.BRIEF -> "Provide a brief, one-sentence description focusing on the main subject."
                        ResponseLength.BALANCED -> "Provide a descriptive, balanced output for the main subject and the background (under 3 sentences)."
                        ResponseLength.DETAILED -> "Provide a detailed, step-by-step description of each subject in the image."
                        ResponseLength.EXTREMELY_DETAILED -> "Provide an extremely detailed, full-pass description of every element in the image for best-in-class understanding."
                    }
                    
                    val languageInstruction = "Response in language code: ${settings.responseLanguage}."
                    val detailInstruction = if (settings.provideTechnicalDetails) "Include technical details like lighting, resolution, and quality if relevant." else ""

                    val basePrompt = if (model.toolCall) {
                        "Analyze this photo using the analyze_photo tool. $lengthInstruction $languageInstruction $detailInstruction"
                    } else {
                        "$lengthInstruction $languageInstruction $detailInstruction"
                    }
                    
                    val imagePath = if (photoUri.scheme == "file") {
                        photoUri.path ?: throw IllegalArgumentException("Invalid path")
                    } else {
                        pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                            ?: throw IllegalArgumentException("Cannot open $photoUri")
                        "/proc/self/fd/${pfd.fd}"
                    }

                    val contentList = adapter.buildAnalysisContent(imagePath, basePrompt)
                    val contents = Contents.of(*contentList.toTypedArray())
                    
                    val response = session.sendMessage(contents)
                    val processedText = adapter.processResponse(response.toString().trim(), response.toolCalls)
                    AnalysisResult(processedText, null)
                } finally {
                    pfd?.close()
                }
            }
        }
    }

    fun askQuestionStreaming(
        photoUri: Uri,
        prompt: String,
        settings: com.photolens.data.model.AppSettings,
        includeThoughts: Boolean? = null
    ): Flow<StreamResult> = flow {
        ensureReady()
        
        val session = activeChatSession ?: throw IllegalStateException("Chat session not prepared. Call prepareChatSession first.")

        conversationMutex.withLock {
            var pfd: ParcelFileDescriptor? = null
            try {
                val imagePath = if (photoUri.scheme == "file") {
                    photoUri.path ?: throw IllegalArgumentException("Invalid path")
                } else {
                    pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                         ?: throw IllegalArgumentException("Cannot open $photoUri")
                    "/proc/self/fd/${pfd.fd}"
                }

                val contentList = mutableListOf<Content>()
                contentList.add(Content.ImageFile(imagePath))
                contentList.add(Content.Text(prompt))
                
                val contents = Contents.of(*contentList.toTypedArray())
                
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

    suspend fun shutdown() {
        initMutex.withLock {
            descriptionSession?.close()
            activeChatSession?.close()
            engine?.close()
            engine = null
            isInitialized = false
        }
    }
}
