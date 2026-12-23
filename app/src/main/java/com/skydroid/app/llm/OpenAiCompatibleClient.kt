package com.skydroid.app.llm

import com.skydroid.app.security.EndpointPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.math.pow
import kotlin.random.Random

/**
 * OpenAI-compatible /chat/completions client with:
 * - SSE streaming of both content deltas and fragmented tool_calls deltas
 * - Strict runtime transport check allowing HTTP only for local/LAN hosts
 * - Exponential backoff + jitter retry on HTTP 429, 5xx, and timeouts
 * - Zero logging of API keys, authorization headers, or prompt secrets
 */
class OpenAiCompatibleClient(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     * Streams a single assistant turn (content + tool_calls).
     * Invokes [onTextDelta] as text chunks arrive so the overlay can show live progress.
     */
    suspend fun streamChatCompletion(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: List<ChatMessage>,
        includeTools: Boolean = true,
        maxRetries: Int = 3,
        onTextDelta: (String) -> Unit = {}
    ): LlmTurnResponse = withContext(Dispatchers.IO) {
        val validation = EndpointPolicy.validateAndNormalizeBaseUrl(baseUrl)
        val endpoint = when (validation) {
            is EndpointPolicy.ValidationResult.Valid -> validation.normalizedChatCompletionsUrl
            is EndpointPolicy.ValidationResult.Invalid -> throw IOException(validation.reason)
        }

        val payload = buildJsonObject {
            put("model", model.trim())
            put("stream", true)
            put("temperature", 0.2)
            put("messages", buildJsonArray {
                messages.forEach { add(it.toJsonObject()) }
            })
            if (includeTools) {
                put("tools", ToolRegistry.buildOpenAiTools())
                put("tool_choice", "auto")
            }
        }

        var attempt = 0
        var lastError: Throwable? = null

        while (attempt <= maxRetries) {
            try {
                val requestBuilder = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "text/event-stream")
                    .header("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

                // Attach bearer token only when provided (local Ollama often requires none)
                if (apiKey.isNotBlank()) {
                    requestBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val code = response.code
                    if (!response.isSuccessful) {
                        val errBody = response.body?.string()?.take(300).orEmpty()
                        val safeErr = sanitizeErrorMessage(errBody, apiKey)
                        if (isRetryableStatus(code) && attempt < maxRetries) {
                            val retryAfterMs = parseRetryAfterMs(response.header("Retry-After"))
                            val backoffMs = retryAfterMs ?: computeBackoffMs(attempt)
                            attempt++
                            delay(backoffMs)
                            return@use
                        }
                        throw IOException("LLM API error HTTP $code: ${safeErr.ifBlank { response.message }}")
                    }

                    val body = response.body ?: throw IOException("Empty response body from LLM server.")
                    val contentType = response.header("Content-Type").orEmpty().lowercase()

                    return@withContext if (contentType.contains("text/event-stream")) {
                        parseSseStream(body.charStream().buffered(), onTextDelta)
                    } else {
                        // Graceful fallback for local servers that ignore stream=true and return JSON
                        parseNonStreamingJson(body.string(), onTextDelta)
                    }
                }
            } catch (e: SocketTimeoutException) {
                lastError = e
                if (attempt < maxRetries) {
                    delay(computeBackoffMs(attempt))
                    attempt++
                    continue
                }
                throw IOException("Request timed out after ${maxRetries + 1} attempts.", e)
            } catch (e: IOException) {
                // Retry network resets / connection glitches but NOT policy or 4xx errors
                val msg = e.message.orEmpty()
                val isPermanent = msg.startsWith("Blocked cleartext") ||
                    msg.startsWith("HTTP is only permitted") ||
                    msg.startsWith("Invalid URL") ||
                    msg.startsWith("LLM API error HTTP 4") && !msg.contains("HTTP 429")
                if (isPermanent || attempt >= maxRetries) {
                    throw e
                }
                lastError = e
                delay(computeBackoffMs(attempt))
                attempt++
            }
        }
        throw IOException(lastError?.message ?: "LLM request failed after retries.", lastError)
    }

    /** Sends a minimal non-tool ping completion to verify Base URL, key, and model name. */
    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val validation = EndpointPolicy.validateAndNormalizeBaseUrl(baseUrl)
        val endpoint = when (validation) {
            is EndpointPolicy.ValidationResult.Valid -> validation.normalizedChatCompletionsUrl
            is EndpointPolicy.ValidationResult.Invalid -> {
                return@withContext ConnectionTestResult(
                    success = false,
                    latencyMs = 0L,
                    message = validation.reason,
                    endpointUsed = baseUrl
                )
            }
        }

        val start = System.currentTimeMillis()
        val payload = buildJsonObject {
            put("model", model.trim())
            put("stream", false)
            put("max_tokens", 12)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "Reply with OK.")
                })
            })
        }

        try {
            val requestBuilder = Request.Builder()
                .url(endpoint)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            if (apiKey.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val safe = sanitizeErrorMessage(rawBody.take(240), apiKey)
                    return@withContext ConnectionTestResult(
                        success = false,
                        latencyMs = latency,
                        httpCode = response.code,
                        message = "HTTP ${response.code}: ${safe.ifBlank { response.message }}",
                        endpointUsed = endpoint
                    )
                }
                val parsed = parseNonStreamingJson(rawBody) {}
                val reply = parsed.content.trim().take(60).ifBlank { "(connected)" }
                val localTag = if (validation.isLocalHttp) " [local HTTP]" else " [HTTPS]"
                ConnectionTestResult(
                    success = true,
                    latencyMs = latency,
                    httpCode = response.code,
                    message = "Connected in ${latency}ms$localTag — reply: \"$reply\"",
                    endpointUsed = endpoint
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            ConnectionTestResult(
                success = false,
                latencyMs = latency,
                message = sanitizeErrorMessage(e.message ?: "Connection failed", apiKey),
                endpointUsed = endpoint
            )
        }
    }

    internal fun parseSseStream(
        reader: BufferedReader,
        onTextDelta: (String) -> Unit
    ): LlmTurnResponse {
        val textBuffer = StringBuilder()
        val toolAccumulators = sortedMapOf<Int, MutableToolAccumulator>()
        var finishReason: String? = null

        reader.useLines { lines ->
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") break

                val chunkObj = try {
                    json.parseToJsonElement(data).jsonObject
                } catch (_: Exception) {
                    continue
                }

                val choices = chunkObj["choices"]?.jsonArray ?: continue
                val firstChoice = choices.firstOrNull()?.jsonObject ?: continue
                firstChoice["finish_reason"]?.jsonPrimitive?.contentOrNull?.let {
                    if (it != "null") finishReason = it
                }

                val delta = firstChoice["delta"]?.jsonObject ?: continue
                delta["content"]?.jsonPrimitive?.contentOrNull?.let { token ->
                    if (token.isNotEmpty()) {
                        textBuffer.append(token)
                        onTextDelta(token)
                    }
                }

                delta["tool_calls"]?.jsonArray?.forEach { tcElement ->
                    val tc = tcElement.jsonObject
                    val index = tc["index"]?.jsonPrimitive?.intOrNull ?: 0
                    val acc = toolAccumulators.getOrPut(index) { MutableToolAccumulator() }
                    tc["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                        acc.id = it
                    }
                    val fn = tc["function"]?.jsonObject
                    fn?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                        acc.name.append(it)
                    }
                    fn?.get("arguments")?.jsonPrimitive?.contentOrNull?.let {
                        acc.arguments.append(it)
                    }
                }
            }
        }

        val toolCalls = toolAccumulators.values.mapIndexed { idx, acc ->
            LlmToolCall(
                id = acc.id.ifBlank { "call_${idx}_${System.currentTimeMillis()}" },
                name = acc.name.toString().trim(),
                argumentsJson = acc.arguments.toString().trim().ifBlank { "{}" }
            )
        }.filter { it.name.isNotEmpty() }

        return LlmTurnResponse(
            content = textBuffer.toString(),
            toolCalls = toolCalls,
            finishReason = finishReason
        )
    }

    internal fun parseNonStreamingJson(
        rawJson: String,
        onTextDelta: (String) -> Unit
    ): LlmTurnResponse {
        val obj: JsonObject = json.parseToJsonElement(rawJson).jsonObject
        val firstChoice = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw IOException("No choices returned by LLM server.")
        val finishReason = firstChoice["finish_reason"]?.jsonPrimitive?.contentOrNull
        val message = firstChoice["message"]?.jsonObject ?: JsonObject(emptyMap())
        val content = message["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (content.isNotEmpty()) onTextDelta(content)

        val toolCalls = message["tool_calls"]?.jsonArray?.mapIndexedNotNull { idx, elem ->
            val tc = elem.jsonObject
            val fn = tc["function"]?.jsonObject ?: return@mapIndexedNotNull null
            val name = fn["name"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            if (name.isEmpty()) return@mapIndexedNotNull null
            LlmToolCall(
                id = tc["id"]?.jsonPrimitive?.contentOrNull ?: "call_$idx",
                name = name,
                argumentsJson = fn["arguments"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "{}" }
            )
        }.orEmpty()

        return LlmTurnResponse(content = content, toolCalls = toolCalls, finishReason = finishReason)
    }

    private fun isRetryableStatus(code: Int): Boolean {
        return code == 429 || code == 408 || code in 500..599
    }

    private fun parseRetryAfterMs(header: String?): Long? {
        val seconds = header?.trim()?.toLongOrNull() ?: return null
        return (seconds.coerceIn(1L, 30L)) * 1000L
    }

    private fun computeBackoffMs(attempt: Int): Long {
        val base = 750.0 * 2.0.pow(attempt.toDouble())
        val jitter = Random.nextDouble(0.85, 1.25)
        return (base * jitter).toLong().coerceIn(500L, 15_000L)
    }

    /** Defensive scrubbing so a server echoing a header or token never leaks the API key into UI/history. */
    private fun sanitizeErrorMessage(message: String, apiKey: String): String {
        var cleaned = message.replace(Regex("\\s+"), " ").trim()
        if (apiKey.length >= 6) {
            cleaned = cleaned.replace(apiKey.trim(), "[REDACTED_KEY]")
        }
        return cleaned.replace(Regex("sk-[A-Za-z0-9_\\-]{8,}"), "[REDACTED_KEY]")
    }

    private class MutableToolAccumulator(
        var id: String = "",
        val name: StringBuilder = StringBuilder(),
        val arguments: StringBuilder = StringBuilder()
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .addInterceptor(EndpointPolicy.LocalHttpOnlyInterceptor())
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
    }
}
