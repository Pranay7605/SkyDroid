package com.skydroid.app.security

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.Locale

/**
 * Enforces transport security for LLM API endpoints:
 * - HTTPS is always allowed.
 * - HTTP (cleartext) is allowed ONLY for loopback, RFC-1918 private LAN, link-local,
 *   CGNAT, `.local` mDNS hostnames, and Android emulator host alias (`10.0.2.2`).
 * - Public/remote HTTP endpoints are strictly rejected.
 */
object EndpointPolicy {

    sealed class ValidationResult {
        data class Valid(val normalizedChatCompletionsUrl: String, val isLocalHttp: Boolean) : ValidationResult()
        data class Invalid(val reason: String) : ValidationResult()
    }

    fun validateAndNormalizeBaseUrl(rawBaseUrl: String): ValidationResult {
        val trimmed = rawBaseUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return ValidationResult.Invalid("Base URL cannot be empty.")
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return ValidationResult.Invalid("Invalid URL format. Include https:// or http:// (for local LAN).")

        if (parsed.scheme == "http" && !isLocalHost(parsed.host)) {
            return ValidationResult.Invalid(
                "HTTP is only permitted for local network addresses (localhost, 10.x, 172.16-31.x, 192.168.x, *.local). Use HTTPS for remote hosts."
            )
        }

        val normalized = normalizeChatCompletionsEndpoint(trimmed)
        return ValidationResult.Valid(
            normalizedChatCompletionsUrl = normalized,
            isLocalHttp = parsed.scheme == "http"
        )
    }

    fun normalizeChatCompletionsEndpoint(rawBaseUrl: String): String {
        val clean = rawBaseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/chat/completions") -> clean
            clean.endsWith("/v1") -> "$clean/chat/completions"
            else -> "$clean/v1/chat/completions"
        }
    }

    fun isUrlAllowed(url: HttpUrl): Boolean {
        return when (url.scheme.lowercase(Locale.ROOT)) {
            "https" -> true
            "http" -> isLocalHost(url.host)
            else -> false
        }
    }

    fun isLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().trim('[', ']').lowercase(Locale.ROOT)
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "0.0.0.0") return true
        if (host.endsWith(".local") || host.endsWith(".localhost") || host.endsWith(".lan") || host.endsWith(".home.arpa")) {
            return true
        }
        // Single-label local hostname (e.g., "ollama", "desktop-pc")
        if (!host.contains('.') && !host.contains(':')) {
            return true
        }

        // IPv6 loopback / link-local / unique-local (ULA fc00::/7)
        if (host.contains(':')) {
            return host == "::1" ||
                host.startsWith("fe80:") ||
                host.startsWith("fc") ||
                host.startsWith("fd")
        }

        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false

        val a = octets[0]
        val b = octets[1]
        return when {
            a == 127 -> true                          // Loopback 127.0.0.0/8
            a == 10 -> true                           // RFC-1918 10.0.0.0/8 (includes emulator 10.0.2.2)
            a == 192 && b == 168 -> true              // RFC-1918 192.168.0.0/16
            a == 172 && b in 16..31 -> true           // RFC-1918 172.16.0.0/12
            a == 169 && b == 254 -> true              // Link-local 169.254.0.0/16
            a == 100 && b in 64..127 -> true          // Tailscale / CGNAT 100.64.0.0/10
            else -> false
        }
    }

    /** OkHttp Interceptor enforcing HTTPS for remote hosts at runtime. */
    class LocalHttpOnlyInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            if (!isUrlAllowed(request.url)) {
                throw IOException("Blocked cleartext HTTP request to non-local host: ${request.url.host}")
            }
            return chain.proceed(request)
        }
    }
}
