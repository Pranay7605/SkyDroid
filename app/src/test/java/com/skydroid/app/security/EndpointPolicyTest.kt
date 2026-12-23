package com.skydroid.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndpointPolicyTest {

    @Test
    fun `allows http for local and LAN addresses`() {
        listOf(
            "http://localhost:11434/v1",
            "http://127.0.0.1:1234",
            "http://10.0.2.2:11434/v1",
            "http://192.168.1.42:11434/v1",
            "http://172.20.10.3:8080/v1",
            "http://100.64.1.9:11434/v1",
            "http://my-mac.local:11434/v1",
            "http://ollama:11434/v1"
        ).forEach { url ->
            val result = EndpointPolicy.validateAndNormalizeBaseUrl(url)
            assertTrue("Expected valid local HTTP URL: $url", result is EndpointPolicy.ValidationResult.Valid)
            assertTrue((result as EndpointPolicy.ValidationResult.Valid).isLocalHttp)
        }
    }

    @Test
    fun `rejects http for public remote hosts`() {
        listOf(
            "http://api.openai.com/v1",
            "http://example.com/v1",
            "http://8.8.8.8:8080/v1",
            "http://172.32.0.1/v1"
        ).forEach { url ->
            val result = EndpointPolicy.validateAndNormalizeBaseUrl(url)
            assertTrue("Expected rejected remote HTTP URL: $url", result is EndpointPolicy.ValidationResult.Invalid)
        }
    }

    @Test
    fun `allows https for remote hosts and normalizes chat completions path`() {
        val r1 = EndpointPolicy.validateAndNormalizeBaseUrl("https://api.openai.com") as EndpointPolicy.ValidationResult.Valid
        assertEquals("https://api.openai.com/v1/chat/completions", r1.normalizedChatCompletionsUrl)
        assertFalse(r1.isLocalHttp)

        val r2 = EndpointPolicy.validateAndNormalizeBaseUrl("https://api.openai.com/v1/") as EndpointPolicy.ValidationResult.Valid
        assertEquals("https://api.openai.com/v1/chat/completions", r2.normalizedChatCompletionsUrl)

        val r3 = EndpointPolicy.validateAndNormalizeBaseUrl("https://openrouter.ai/api/v1/chat/completions") as EndpointPolicy.ValidationResult.Valid
        assertEquals("https://openrouter.ai/api/v1/chat/completions", r3.normalizedChatCompletionsUrl)
    }
}
