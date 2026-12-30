package com.mobilerun.portal.skydive

import android.content.Context
import android.content.SharedPreferences

/** Independent of both session memory and the separately stored draggable position. */
internal class DockAppearancePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("skydive_dock_appearance", Context.MODE_PRIVATE)
    fun read(): DockAppearance = DockAppearance.decode(
        prefs.getString("size", null), prefs.getInt("opacity", 100),
    )
    fun save(style: DockAppearance) {
        prefs.edit().putString("size", style.size.name)
            .putInt("opacity", style.opacity.coerceIn(DockAppearance.MIN_OPACITY, 100)).apply()
    }
    fun observe(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(listener)
    fun forget(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
}
