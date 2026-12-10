package com.makeout.app.core.designsystem

/**
 * Persisted appearance preference.
 *
 * New installations start on [LIGHT] — white is the product's default look —
 * while a member who has already chosen a mode keeps it, including [DARK] or
 * [SYSTEM] from an earlier release. Stored as a stable string so an older
 * install can still read the value.
 */
enum class AppThemeMode(val storageValue: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    val isDark: Boolean?
        get() = when (this) {
            SYSTEM -> null
            LIGHT -> false
            DARK -> true
        }

    companion object {
        /** First launch (nothing stored) is Light; an explicit choice always wins. */
        val DEFAULT = LIGHT

        fun fromStorage(value: String?): AppThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}
