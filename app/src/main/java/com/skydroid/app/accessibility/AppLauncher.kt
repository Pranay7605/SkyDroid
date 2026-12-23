package com.skydroid.app.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.util.Locale

/** Resolves human-friendly app names (including common aliases and Telugu names) to launchable packages. */
class AppLauncher(private val context: Context) {

    data class InstalledApp(val label: String, val packageName: String)

    private val aliases = mapOf(
        "whatsapp" to listOf("whatsapp", "వాట్సాప్", "whats app"),
        "youtube" to listOf("youtube", "యూట్యూబ్", "yt"),
        "chrome" to listOf("chrome", "browser", "క్రోమ్"),
        "settings" to listOf("settings", "సెట్టింగ్స్", "సెట్టింగులు"),
        "camera" to listOf("camera", "కెమెరా"),
        "maps" to listOf("maps", "google maps", "మ్యాప్స్"),
        "gmail" to listOf("gmail", "mail", "email", "జీమెయిల్"),
        "messages" to listOf("messages", "sms", "మెసేజెస్"),
        "phone" to listOf("phone", "dialer", "call", "ఫోన్"),
        "calculator" to listOf("calculator", "calc", "కాలిక్యులేటర్"),
        "clock" to listOf("clock", "alarm", "timer", "గడియారం"),
        "photos" to listOf("photos", "gallery", "ఫోటోలు", "గ్యాలరీ"),
        "calendar" to listOf("calendar", "క్యాలెండర్"),
        "telegram" to listOf("telegram", "టెలిగ్రామ్"),
        "instagram" to listOf("instagram", "insta", "ఇన్స్టాగ్రామ్"),
        "spotify" to listOf("spotify", "స్పాటిఫై"),
        "play store" to listOf("play store", "playstore", "ప్లే స్టోర్"),
        "files" to listOf("files", "file manager", "ఫైల్స్"),
        "contacts" to listOf("contacts", "కాంటాక్ట్స్"),
        "notes" to listOf("keep", "notes", "నోట్స్")
    )

    fun listLaunchableApps(): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolveInfos
            .map {
                InstalledApp(
                    label = it.loadLabel(pm).toString(),
                    packageName = it.activityInfo.packageName
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    fun findApp(query: String): InstalledApp? {
        val clean = query.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return null

        val apps = listLaunchableApps()
        // 1. Exact package match
        apps.firstOrNull { it.packageName.equals(clean, ignoreCase = true) }?.let { return it }
        // 2. Exact label match
        apps.firstOrNull { it.label.equals(clean, ignoreCase = true) }?.let { return it }
        // 3. Alias expansion
        val expanded = buildList {
            add(clean)
            for ((canonical, syns) in aliases) {
                if (clean == canonical || syns.any { clean.contains(it) }) {
                    add(canonical)
                    addAll(syns)
                }
            }
        }
        // 4. Starts with match
        for (term in expanded) {
            apps.firstOrNull { it.label.lowercase(Locale.ROOT).startsWith(term) }?.let { return it }
        }
        // 5. Substring match on label or package
        for (term in expanded) {
            apps.firstOrNull {
                it.label.lowercase(Locale.ROOT).contains(term) ||
                    it.packageName.lowercase(Locale.ROOT).contains(term)
            }?.let { return it }
        }
        return null
    }

    fun launch(app: InstalledApp): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
