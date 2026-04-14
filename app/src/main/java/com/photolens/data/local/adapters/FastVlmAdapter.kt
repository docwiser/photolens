package com.photolens.data.local.adapters

import com.google.ai.edge.litertlm.*

class FastVlmAdapter : ModelAdapter {
    override fun getSystemInstruction(): String = "" 

    override fun buildAnalysisContent(imagePath: String, basePrompt: String): List<Content> {
        // Interleaved: Prefix -> Image -> Actual Prompt
        // This mimics the "pre, post = rendered.split('<image>')" logic from Apple's docs
        return listOf(
            Content.Text("cap "),
            Content.ImageFile(imagePath),
            Content.Text("\n$basePrompt")
        )
    }

    override fun buildAskContent(imagePath: String, userPrompt: String): List<Content> {
        return listOf(
            Content.Text("cap "),
            Content.ImageFile(imagePath),
            Content.Text("\n$userPrompt")
        )
    }

    override fun createConversationConfig(
        samplerConfig: SamplerConfig,
        systemInstruction: String,
        tools: List<ToolProvider>?
    ): ConversationConfig {
        return ConversationConfig(samplerConfig = samplerConfig)
    }

    override fun processResponse(modelText: String, toolCalls: List<ToolCall>?): String {
        val cleanText = modelText.replace("\"", "\\\"")
        return """{"description": "$cleanText", "categories": ["Other"]}"""
    }
}
