package de.libf.kordbook.data.settings

import de.libf.kordbook.data.sync.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** App-wide preferences that are not tied to sync, persisted in [KeyValueStore]. */
class AppSettings(private val store: KeyValueStore) {
    private val _themeMode = MutableStateFlow(
        store.get(KEY_THEME_MODE)?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } } ?: ThemeMode.SYSTEM
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        store.set(KEY_THEME_MODE, mode.name)
    }

    private companion object {
        const val KEY_THEME_MODE = "app.themeMode"
    }
}
