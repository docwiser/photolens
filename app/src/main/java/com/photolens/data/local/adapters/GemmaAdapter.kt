package com.photolens.data.local.adapters

import com.google.ai.edge.litertlm.*
import org.json.JSONArray
import org.json.JSONObject

class GemmaAdapter : ModelAdapter {
    override fun getSystemInstruction(): String = """
        You are a capable visual assistant inside a photo gallery app.
        When analysing photos you give accurate, natural-language descriptions.
        You use tools to categorise images when asked to.
    """.trimIndent()

    override fun buildAnalysisContent(imagePath: String, basePrompt: String): List<Content> =
        listOf(Content.ImageFile(imagePath), Content.Text(basePrompt))

    override fun buildAskContent(imagePaths: List<String>, userPrompt: String): List<Content> =
        imagePaths.map { Content.ImageFile(it) } + Content.Text(userPrompt)

    override fun createConversationConfig(
        samplerConfig: SamplerConfig,
        systemInstruction: String,
        tools: List<ToolProvider>?
    ): ConversationConfig = ConversationConfig(
        systemInstruction = Contents.of(systemInstruction),
        samplerConfig = samplerConfig,
        tools = tools ?: emptyList(),
        automaticToolCalling = true
    )

    override fun processResponse(modelText: String, toolArgs: Map<*, *>?): String =
        buildResult(modelText.trim(), toolArgs).toString()

    companion object {
        /** Pure JSON shaping, kept separate so it can be unit-tested without the native library. */
        internal fun buildResult(modelText: String, toolArgs: Map<*, *>?): JSONObject {
            if (!toolArgs.isNullOrEmpty()) {
                val result = JSONObject()
                toolArgs.forEach { (k, v) ->
                    val key = k.toString()
                    when (v) {
                        is List<*> -> result.put(key, JSONArray().apply { v.forEach { put(it?.toString() ?: "") } })
                        null -> result.put(key, JSONObject.NULL)
                        else -> result.put(key, v.toString())
                    }
                }
                if (!result.has("description") && modelText.isNotBlank() && !modelText.startsWith("{")) {
                    result.put("description", modelText)
                }
                if (result.optJSONArray("categories")?.length() ?: 0 == 0) {
                    result.put("categories", JSONArray().put("Other"))
                }
                return result
            }

            // No tool call: accept a JSON object the model wrote as text, else wrap the text.
            val json = extractJsonObject(modelText)
            if (json != null && json.optJSONArray("categories") != null) return json
            return JSONObject()
                .put("description", modelText)
                .put("categories", JSONArray().put("Other"))
        }

        private fun extractJsonObject(text: String): JSONObject? {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return try { JSONObject(text.substring(start, end + 1)) } catch (_: Exception) { null }
        }
    }
}
