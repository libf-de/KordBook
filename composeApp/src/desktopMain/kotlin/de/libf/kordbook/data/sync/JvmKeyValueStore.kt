package de.libf.kordbook.data.sync

import java.util.prefs.Preferences

class JvmKeyValueStore : KeyValueStore {
    private val prefs = Preferences.userRoot().node("de/libf/kordbook")

    override fun get(key: String): String? = prefs.get(key, null)

    override fun set(key: String, value: String?) {
        if (value == null) prefs.remove(key) else prefs.put(key, value)
        prefs.flush()
    }
}
