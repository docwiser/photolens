package com.photolens.data.local.adapters

import com.google.ai.edge.litertlm.*

/**
 * Model-specific prompt formatting for LiteRT-LM.
 */
interface ModelAdapter {
    fun getSystemInstruction(): String

    /** Content for a single-image analysis prompt. */
    fun buildAnalysisContent(imagePath: String, basePrompt: String): List<Content>

    /** Content for a chat turn: any images not yet seen in this conversation, then the question. */
    fun buildAskContent(imagePaths: List<String>, userPrompt: String): List<Content>

    fun createConversationConfig(
        samplerConfig: SamplerConfig,
        systemInstruction: String,
        tools: List<ToolProvider>? = null
    ): ConversationConfig

    /**
     * Normalises a classification response into JSON with at least a `categories` array.
     * [toolArgs] are the arguments the model passed to the classification tool, if any.
     */
    fun processResponse(modelText: String, toolArgs: Map<*, *>?): String
}
