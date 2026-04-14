package com.photolens.data.local.adapters

import com.google.ai.edge.litertlm.*
import org.json.JSONObject

class GemmaAdapter : ModelAdapter {
    override fun getSystemInstruction(): String = """
        You are a highly capable visual assistant. 
        When analyzing photos, you provide detailed, natural language descriptions.
        You use tools to categorize images accurately.
    """.trimIndent()

    override fun buildAnalysisContent(imagePath: String, basePrompt: String): List<Content> {
        return listOf(
            Content.ImageFile(imagePath),
            Content.Text(basePrompt)
        )
    }

    override fun buildAskContent(imagePath: String, userPrompt: String): List<Content> {
        return listOf(
            Content.ImageFile(imagePath),
            Content.Text(userPrompt)
        )
    }

    override fun createConversationConfig(
        samplerConfig: SamplerConfig,
        systemInstruction: String,
        tools: List<ToolProvider>?
    ): ConversationConfig {
        return ConversationConfig(
            systemInstruction = Contents.of(systemInstruction),
            samplerConfig = samplerConfig,
            tools = tools ?: emptyList(),
            automaticToolCalling = false
        )
    }

    override fun processResponse(modelText: String, toolCalls: List<ToolCall>?): String {
        if (!toolCalls.isNullOrEmpty()) {
            val args = toolCalls[0].arguments
            val resultMap = mutableMapOf<String, Any?>()
            
            if (args is Map<*, *>) {
                args.forEach { (k, v) -> resultMap[k.toString()] = v }
            }
            
            if (!resultMap.containsKey("description") && modelText.isNotBlank() && !modelText.startsWith("{")) {
                resultMap["description"] = modelText
            }
            
            if (!resultMap.containsKey("categories")) {
                resultMap["categories"] = listOf("Other")
            }
            
            return JSONObject(resultMap as Map<String, *>).toString()
        }

        return if (modelText.startsWith("{") && modelText.endsWith("}")) {
            modelText
        } else {
            val cleanText = modelText.replace("\"", "\\\"")
            """{"description": "$cleanText", "categories": ["Other"]}"""
        }
    }
}
