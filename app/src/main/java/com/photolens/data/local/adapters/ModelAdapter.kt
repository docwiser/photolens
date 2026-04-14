package com.photolens.data.local.adapters

import com.google.ai.edge.litertlm.*

/**
 * Interface for model-specific adaptations in LiteRT-LM.
 */
interface ModelAdapter {
    fun getSystemInstruction(): String

    /**
     * Builds the content list for photo analysis, allowing for model-specific interleaving.
     */
    fun buildAnalysisContent(imagePath: String, basePrompt: String): List<Content>

    /**
     * Builds the content list for interactive chat.
     */
    fun buildAskContent(imagePath: String, userPrompt: String): List<Content>

    fun createConversationConfig(
        samplerConfig: SamplerConfig,
        systemInstruction: String,
        tools: List<ToolProvider>? = null
    ): ConversationConfig

    fun processResponse(modelText: String, toolCalls: List<ToolCall>?): String
}
