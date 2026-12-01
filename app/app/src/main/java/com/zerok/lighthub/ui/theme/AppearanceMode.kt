package com.zerok.lighthub.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

enum class AppearanceMode(val label: String, private val launcher: String) {
    SYSTEM("跟随系统", "MainActivity"),
    LIGHT("浅色", "LightLauncher"),
    DARK("深色", "DarkLauncher");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    fun updateLauncherIcon(context: Context) {
        val packages = context.packageManager
        val flags = PackageManager.DONT_KILL_APP
        // The active entry goes first so older Android versions always have a launcher entry.
        val updates = (listOf(this) + entries.filter { it != this }).mapNotNull { mode ->
            val component = ComponentName(context.packageName, "${context.packageName}.${mode.launcher}")
            val current = packages.getComponentEnabledSetting(component)
            val enabled = when (current) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> mode == SYSTEM
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                else -> false
            }
            val desired = mode == this
            if (enabled == desired) null
            else component to if (desired) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        if (updates.isEmpty()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.setComponentEnabledSettings(updates.map { (component, state) ->
                PackageManager.ComponentEnabledSetting(component, state, flags)
            })
        } else {
            updates.forEach { (component, state) -> packages.setComponentEnabledSetting(component, state, flags) }
        }
    }

    companion object {
        fun fromPreference(value: String?): AppearanceMode =
            entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}
