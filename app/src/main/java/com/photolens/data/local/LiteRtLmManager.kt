package com.photolens.data.local

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.ai.edge.litertlm.*
import com.photolens.data.local.adapters.*
import com.photolens.data.model.Backend as AppBackend
import com.photolens.data.model.JsonModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LiteRtLmManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDataStore: SettingsDataStore
) {
    private var engine: Engine? = null
    private val initMutex = Mutex()
    private val conversationMutex = Mutex()

    @Volatile private var isInitialized = false

    private class PhotoAnalysisToolSet : ToolSet {
        @Tool(description = "Provides structured analysis of a photo including description and categories.")
        fun analyze_photo(
            @ToolParam(description = "A natural, concise description of the photo (under 3 sentences).")
            description: String,
            @ToolParam(description = "List of categories that best fit the image. Allowed values: Nature, People, Food, Documents, Travel, Other.")
            categories: List<String>
        ): Map<String, String> {
            return mapOf("status" to "success")
        }
    }

    private fun getAdapter(model: JsonModel): ModelAdapter {
        return when (model.adapter.lowercase()) {
            "fastvlm" -> FastVlmAdapter()
            else -> GemmaAdapter()
        }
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
                    isInitialized = true
                }
            } catch (e: Exception) {
                isInitialized = false
                throw e
            }
        }
    }

    private suspend fun ensureReady() {
        if (isInitialized) return
        initMutex.withLock {
            if (!isInitialized) {
                throw IllegalStateException("Engine not initialized.")
            }
        }
    }

    suspend fun analyzePhoto(
        photoUri: Uri,
        model: JsonModel,
        temperature: Float,
        topP: Float,
        topK: Int
    ): String {
        ensureReady()
        val eng = engine ?: throw IllegalStateException("Engine is null")
        val adapter = getAdapter(model)

        val samplerConfig = SamplerConfig(
            topK = topK, 
            topP = topP.toDouble(), 
            temperature = temperature.toDouble()
        )
        
        val conversationConfig = adapter.createConversationConfig(
            samplerConfig = samplerConfig,
            systemInstruction = adapter.getSystemInstruction(),
            tools = if (model.toolCall) listOf(tool(PhotoAnalysisToolSet())) else null
        )

        return conversationMutex.withLock {
            withContext(Dispatchers.IO) {
                eng.createConversation(conversationConfig).use { conversation ->
                    var pfd: ParcelFileDescriptor? = null
                    try {
                        val basePrompt = if (model.toolCall) {
                            "Analyze this photo and provide a description and categories using the analyze_photo tool. You MUST include both fields."
                        } else {
                            "Analyze this photo and provide a concise description (under 3 sentences)."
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
                        
                        val response = conversation.sendMessage(contents)
                        adapter.processResponse(response.toString().trim(), response.toolCalls)
                    } finally {
                        pfd?.close()
                    }
                }
            }
        }
    }

    fun askQuestionStreaming(
        photoUri: Uri,
        prompt: String,
        temperature: Float,
        topP: Float,
        topK: Int
    ): Flow<String> = flow {
        ensureReady()
        val eng = engine ?: throw IllegalStateException("Engine is null")
        
        val settings = settingsDataStore.settings.first()
        val models = com.photolens.util.loadModels(context)
        val currentModel = models.find { it.id == settings.currentModelId } ?: models.first()
        val adapter = getAdapter(currentModel)

        val samplerConfig = SamplerConfig(
            topK = topK,
            topP = topP.toDouble(),
            temperature = temperature.toDouble()
        )
        
        val conversationConfig = adapter.createConversationConfig(
            samplerConfig = samplerConfig,
            systemInstruction = "You are a visual assistant. Answer questions concisely and accurately."
        )

        conversationMutex.withLock {
            eng.createConversation(conversationConfig).use { conversation ->
                var pfd: ParcelFileDescriptor? = null
                try {
                    val imagePath = if (photoUri.scheme == "file") {
                        photoUri.path ?: throw IllegalArgumentException("Invalid path")
                    } else {
                        pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                            ?: throw IllegalArgumentException("Cannot open $photoUri")
                        "/proc/self/fd/${pfd.fd}"
                    }

                    val contentList = adapter.buildAskContent(imagePath, prompt)
                    val contents = Contents.of(*contentList.toTypedArray())
                    
                    conversation.sendMessageAsync(contents).collect { message ->
                        emit(message.toString())
                    }
                } finally {
                    pfd?.close()
                }
            }
        }
    }

    fun isReady() = isInitialized

    suspend fun shutdown() {
        initMutex.withLock {
            engine?.close()
            engine = null
            isInitialized = false
        }
    }
}
