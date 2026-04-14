package com.photolens.data.local

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.ai.edge.litertlm.*
import com.photolens.data.model.Backend as AppBackend
import com.photolens.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import java.io.InputStreamReader

@Singleton
class LiteRtLmManager @Inject constructor(
    @ApplicationContext private val context: Context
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

    private fun getSystemInstruction(): String {
        return try {
            context.resources.openRawResource(R.raw.system_instruction).use { input ->
                InputStreamReader(input).readText()
            }
        } catch (e: Exception) {
            "You are a visual assistant. Analyze images and use the analyze_photo tool with 'description' and 'categories'."
        }
    }

    suspend fun initialize(backend: AppBackend, temperature: Float, topP: Float, topK: Int) {
        if (isInitialized) return
        
        initMutex.withLock {
            if (isInitialized) return@withLock
            if (!ModelDownloadService.isModelDownloaded(context)) {
                throw IllegalStateException("Model file not found or incomplete")
            }
            val modelFile = ModelDownloadService.getModelFile(context)

            try {
                withContext(Dispatchers.IO) {
                    val engineBackend = when (backend) {
                        AppBackend.GPU -> Backend.GPU()
                        AppBackend.CPU -> Backend.CPU()
                    }
                    val engineConfig = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = engineBackend,
                        visionBackend = Backend.GPU(),
                        cacheDir = context.cacheDir.path
                    )
                    engine = Engine(engineConfig).also { it.initialize() }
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
        temperature: Float,
        topP: Float,
        topK: Int
    ): String {
        ensureReady()
        val eng = engine ?: throw IllegalStateException("Engine is null")

        val samplerConfig = SamplerConfig(
            topK = topK, 
            topP = topP.toDouble(), 
            temperature = temperature.toDouble()
        )
        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of(getSystemInstruction()),
            samplerConfig = samplerConfig,
            tools = listOf(tool(PhotoAnalysisToolSet())),
            automaticToolCalling = false
        )

        return conversationMutex.withLock {
            withContext(Dispatchers.IO) {
                eng.createConversation(conversationConfig).use { conversation ->
                    var pfd: ParcelFileDescriptor? = null
                    try {
                        val contents = if (photoUri.scheme == "file") {
                            val realPath = photoUri.path ?: throw IllegalArgumentException("Invalid path")
                            Contents.of(
                                Content.ImageFile(realPath),
                                Content.Text("Analyze this photo and provide a description and categories using the analyze_photo tool. You MUST include both fields.")
                            )
                        } else {
                            pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                                ?: throw IllegalArgumentException("Cannot open $photoUri")
                            val realPath = "/proc/self/fd/${pfd.fd}"
                            Contents.of(
                                Content.ImageFile(realPath),
                                Content.Text("Analyze this photo and provide a description and categories using the analyze_photo tool. You MUST include both fields.")
                            )
                        }
                        
                        val response = conversation.sendMessage(contents)
                        val toolCalls = response.toolCalls
                        val modelText = response.toString().trim()
                        
                        if (toolCalls.isNotEmpty()) {
                            val args = toolCalls[0].arguments
                            val resultMap = mutableMapOf<String, Any?>()
                            
                            if (args is Map<*, *>) {
                                args.forEach { (k, v) -> resultMap[k.toString()] = v }
                            }
                            
                            // If description is missing in tool but present in model text, merge it
                            if (!resultMap.containsKey("description") && modelText.isNotBlank() && !modelText.startsWith("{")) {
                                resultMap["description"] = modelText
                            }
                            
                            // Ensure categories exists
                            if (!resultMap.containsKey("categories")) {
                                resultMap["categories"] = listOf("Other")
                            }
                            
                            org.json.JSONObject(resultMap as Map<String, *>).toString()
                        } else {
                            // Fallback if no tool call
                            if (modelText.startsWith("{") && modelText.endsWith("}")) {
                                modelText
                            } else {
                                """{"description": "$modelText", "categories": ["Other"]}"""
                            }
                        }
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

        val samplerConfig = SamplerConfig(
            topK = topK,
            topP = topP.toDouble(),
            temperature = temperature.toDouble()
        )
        val conversationConfig = ConversationConfig(
            systemInstruction = Contents.of("You are a visual assistant. Answer questions concisely and accurately."),
            samplerConfig = samplerConfig
        )

        conversationMutex.withLock {
            eng.createConversation(conversationConfig).use { conversation ->
                var pfd: ParcelFileDescriptor? = null
                try {
                    val contents = if (photoUri.scheme == "file") {
                        val realPath = photoUri.path ?: throw IllegalArgumentException("Invalid path")
                        Contents.of(
                            Content.ImageFile(realPath),
                            Content.Text(prompt)
                        )
                    } else {
                        pfd = context.contentResolver.openFileDescriptor(photoUri, "r")
                            ?: throw IllegalArgumentException("Cannot open $photoUri")
                        val realPath = "/proc/self/fd/${pfd.fd}"
                        Contents.of(
                            Content.ImageFile(realPath),
                            Content.Text(prompt)
                        )
                    }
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

    fun shutdown() {
        engine?.close()
        engine = null
        isInitialized = false
    }
}
