package com.skydroid.app.llm

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiCompatibleClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OpenAiCompatibleClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OpenAiCompatibleClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `parses streamed content and fragmented tool_calls deltas`() = runTest {
        val sseBody = listOf(
            """data: {"choices":[{"delta":{"content":"Tap "}}]}""",
            """data: {"choices":[{"delta":{"content":"button."}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"tap","arguments":"{\"i"}}]}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"d\":4}"}}]}}]}""",
            """data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""",
            """data: [DONE]"""
        ).joinToString("\n") + "\n"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sseBody)
        )

        val deltas = StringBuilder()
        val baseUrl = server.url("/v1").toString()
        val response = client.streamChatCompletion(
            baseUrl = baseUrl,
            apiKey = "sk-test-1234567890",
            model = "gpt-4o-mini",
            messages = listOf(ChatMessage.UserText("Tap element 4")),
            onTextDelta = { deltas.append(it) }
        )

        assertEquals("Tap button.", deltas.toString())
        assertEquals("Tap button.", response.content)
        assertEquals(1, response.toolCalls.size)
        assertEquals("call_1", response.toolCalls[0].id)
        assertEquals("tap", response.toolCalls[0].name)
        assertEquals("""{"id":4}""", response.toolCalls[0].argumentsJson)
        assertEquals("tool_calls", response.finishReason)
    }

    @Test
    fun `retries on HTTP 429 rate limit and succeeds`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "1")
                .setBody("""{"error":"rate_limited"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}""")
        )

        val res = client.streamChatCompletion(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-retry-test",
            model = "local-model",
            messages = listOf(ChatMessage.UserText("hi")),
            maxRetries = 2
        )
        assertEquals("OK", res.content)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `testConnection returns latency and masks secret key on error`() = runTest {
        val secretKey = "sk-supersecretkey999999"
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":"Invalid key $secretKey"}""")
        )

        val result = client.testConnection(
            baseUrl = server.url("/v1").toString(),
            apiKey = secretKey,
            model = "gpt-4o-mini"
        )
        assertFalse(result.success)
        assertEquals(401, result.httpCode)
        assertFalse(result.message.contains(secretKey))
        assertTrue(result.message.contains("[REDACTED_KEY]"))
    }
}
