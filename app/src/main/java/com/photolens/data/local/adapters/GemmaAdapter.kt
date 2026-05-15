package com.photolens.data.local.adapters

import com.google.ai.edge.litertlm.*
import org.json.JSONArray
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
            automaticToolCalling = true
        )
    }

    override fun processResponse(modelText: String, toolCalls: List<ToolCall>?): String {
        // FIX: Build the result JSON using JSONObject instead of string interpolation.
        // Raw string interpolation breaks whenever the model outputs quotes, backslashes,
        // newlines, or any other character that is illegal inside a JSON string value.
        if (!toolCalls.isNullOrEmpty()) {
            val args = toolCalls[0].arguments
            val result = JSONObject()

            if (args is Map<*, *>) {
                args.forEach { (k, v) ->
                    val key = k.toString()
                    when (v) {
                        is List<*> -> {
                            val arr = JSONArray()
                            v.forEach { item -> arr.put(item?.toString() ?: "") }
                            result.put(key, arr)
                        }
                        null -> result.put(key, JSONObject.NULL)
                        else -> result.put(key, v)
                    }
                }
            }

            // If the tool call had no description field but the model also produced raw text, use it.
            if (!result.has("description") && modelText.isNotBlank() && !modelText.startsWith("{")) {
                result.put("description", modelText)
            }

            if (!result.has("categories")) {
                val arr = JSONArray()
                arr.put("Other")
                result.put("categories", arr)
            }

            return result.toString()
        }

        // No tool call — try to return the text as-is if it already looks like JSON,
        // otherwise wrap it safely using JSONObject (which handles all escaping).
        return if (modelText.startsWith("{") && modelText.endsWith("}")) {
            // Validate it is actually parseable before trusting it.
            try {
                JSONObject(modelText) // throws if malformed
                modelText
            } catch (e: Exception) {
                buildFallbackJson(modelText)
            }
        } else {
            buildFallbackJson(modelText)
        }
    }

    // FIX: JSONObject.put() handles all necessary escaping automatically.
    private fun buildFallbackJson(text: String): String {
        val arr = JSONArray()
        arr.put("Other")
        return JSONObject()
            .put("description", text)
            .put("categories", arr)
            .toString()
    }
}
