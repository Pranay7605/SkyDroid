package com.skydroid.app.agent

import java.util.Locale

/**
 * Handles simple, unambiguous commands locally with zero LLM latency or token cost.
 * Supports both English and Telugu phrasing.
 */
object LocalCommandRouter {

    sealed class LocalCommand {
        data class OpenApp(val appQuery: String) : LocalCommand()
        data object GoHome : LocalCommand()
        data object GoBack : LocalCommand()
        data class Scroll(val direction: String) : LocalCommand()
        data class Swipe(val direction: String) : LocalCommand()
    }

    private val openAppPrefixes = listOf(
        "open ", "launch ", "start ", "switch to ", "go to "
    )

    private val teluguOpenSuffixes = listOf(
        " తెరువు", " ఓపెన్ చేయి", " ఓపెన్ చెయ్యి", " స్టార్ట్ చేయి", " తెరవండి"
    )

    private val multiStepHints = listOf(
        " and ", " then ", " after ", " search ", " message ", " send ", " type ",
        " play ", " find ", " book ", " order ", " turn on", " turn off", " toggle ",
        " check ", " reply ", " call ", " scroll to ", " click ", " tap ", " మరియు ",
        " తర్వాత ", " మెసేజ్ ", " వెతుకు ", " పంపు ", " టైప్ "
    )

    fun parse(rawInput: String): LocalCommand? {
        val cleaned = rawInput.trim().trimEnd('.', '!', '?', '।')
        if (cleaned.isEmpty()) return null
        val lower = cleaned.lowercase(Locale.ROOT)

        // Bail out to the LLM if the command looks multi-step or complex
        if (multiStepHints.any { lower.contains(it) }) {
            return null
        }

        // Home
        if (lower in setOf("home", "go home", "home screen", "go to home", "హోమ్", "హోమ్ వెళ్ళు", "హోమ్ స్క్రీన్")) {
            return LocalCommand.GoHome
        }

        // Back
        if (lower in setOf("back", "go back", "press back", "navigate back", "వెనక్కి", "వెనక్కి వెళ్ళు", "బ్యాక్")) {
            return LocalCommand.GoBack
        }

        // Scroll
        when (lower) {
            "scroll down", "క్రిందికి స్క్రోల్ చేయి", "కిందికి స్క్రోల్" -> return LocalCommand.Scroll("down")
            "scroll up", "పైకి స్క్రోల్ చేయి", "పైకి స్క్రోల్" -> return LocalCommand.Scroll("up")
            "scroll left", "ఎడమకు స్క్రోల్ చేయి" -> return LocalCommand.Scroll("left")
            "scroll right", "కుడికి స్క్రోల్ చేయి" -> return LocalCommand.Scroll("right")
        }

        // Swipe
        when (lower) {
            "swipe up" -> return LocalCommand.Swipe("up")
            "swipe down" -> return LocalCommand.Swipe("down")
            "swipe left" -> return LocalCommand.Swipe("left")
            "swipe right" -> return LocalCommand.Swipe("right")
        }

        // English "open <App>"
        for (prefix in openAppPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = cleaned.substring(prefix.length)
                    .removePrefix("the ")
                    .removeSuffix(" app")
                    .trim()
                if (target.isNotEmpty() && target.split(Regex("\\s+")).size <= 3) {
                    return LocalCommand.OpenApp(target)
                }
            }
        }

        // Telugu "<App> తెరువు" / "<App> ఓపెన్ చేయి"
        for (suffix in teluguOpenSuffixes) {
            if (cleaned.endsWith(suffix)) {
                val target = cleaned.removeSuffix(suffix).trim()
                if (target.isNotEmpty() && target.split(Regex("\\s+")).size <= 3) {
                    return LocalCommand.OpenApp(target)
                }
            }
        }

        return null
    }
}
