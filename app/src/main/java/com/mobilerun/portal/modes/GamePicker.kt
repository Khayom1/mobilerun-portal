package com.mobilerun.portal.modes

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import java.util.Locale

internal object GamePicker {
    data class Choice(val packageName: String, val title: String, val game: Boolean)

    /** Only apps visible through the existing launchable-app query; no inventory leaves the device. */
    @Suppress("DEPRECATION")
    fun choices(context: Context): List<Choice> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .mapNotNull { resolve ->
                val activity = resolve.activityInfo ?: return@mapNotNull null
                val pkg = activity.packageName
                if (pkg == context.packageName || !activity.enabled || !activity.applicationInfo.enabled) return@mapNotNull null
                val raw = runCatching { resolve.loadLabel(pm).toString() }.getOrDefault(pkg)
                val title = raw.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(140).ifBlank { pkg.take(140) }
                runCatching { GameProfile(pkg, title, 1) }.getOrNull() ?: return@mapNotNull null
                Choice(pkg, title, activity.applicationInfo.category == ApplicationInfo.CATEGORY_GAME)
            }
            .distinctBy { it.packageName }
            .sortedWith(compareByDescending<Choice> { it.game }.thenBy { it.title.lowercase(Locale.ROOT) }.thenBy { it.packageName })
    }

    fun available(context: Context, profile: GameProfile) =
        runCatching { context.packageManager.getLaunchIntentForPackage(profile.packageName) != null }.getOrDefault(false)
}
