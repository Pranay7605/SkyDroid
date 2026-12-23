package com.skydroid.app.llm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Parsed tool call emitted by the OpenAI-compatible streaming /chat/completions response. */
data class LlmToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

/** Complete assembled assistant turn from a streamed chat completion. */
data class LlmTurnResponse(
    val content: String,
    val toolCalls: List<LlmToolCall>,
    val finishReason: String?
)

/** Conversation message supporting text, tool results, assistant tool calls, and optional vision image URLs. */
sealed class ChatMessage {
    data class System(val text: String) : ChatMessage()
    data class UserText(val text: String) : ChatMessage()
    data class UserWithImage(val text: String, val imageDataUri: String) : ChatMessage()
    data class Assistant(val text: String, val toolCalls: List<LlmToolCall> = emptyList()) : ChatMessage()
    data class ToolResult(val toolCallId: String, val toolName: String, val content: String) : ChatMessage()

    fun toJsonObject(): JsonObject = when (this) {
        is System -> buildJsonObject {
            put("role", "system")
            put("content", text)
        }
        is UserText -> buildJsonObject {
            put("role", "user")
            put("content", text)
        }
        is UserWithImage -> buildJsonObject {
            put("role", "user")
            put("content", buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", text)
                })
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject {
                        put("url", imageDataUri)
                        put("detail", "low")
                    })
                })
            })
        }
        is Assistant -> buildJsonObject {
            put("role", "assistant")
            if (text.isNotEmpty() || toolCalls.isEmpty()) {
                put("content", text)
            } else {
                put("content", kotlinx.serialization.json.JsonNull)
            }
            if (toolCalls.isNotEmpty()) {
                put("tool_calls", buildJsonArray {
                    toolCalls.forEach { call ->
                        add(buildJsonObject {
                            put("id", call.id)
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", call.name)
                                put("arguments", call.argumentsJson)
                            })
                        })
                    }
                })
            }
        }
        is ToolResult -> buildJsonObject {
            put("role", "tool")
            put("tool_call_id", toolCallId)
            put("name", toolName)
            put("content", content)
        }
    }
}

/** Result of the Settings screen "Test connection" action. */
data class ConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val httpCode: Int? = null,
    val message: String,
    val endpointUsed: String
)

/** Helper to keep request builders concise. */
internal fun JsonObject.toElement(): JsonElement = this
internal fun stringArr(vararg values: String): JsonArray = buildJsonArray {
    values.forEach { add(JsonPrimitive(it)) }
}
