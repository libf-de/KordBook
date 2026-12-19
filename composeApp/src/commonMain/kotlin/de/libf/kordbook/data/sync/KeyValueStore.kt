package de.libf.kordbook.data.sync

/** Small persistent settings store, implemented per platform and registered in the platform Koin module. */
interface KeyValueStore {
    fun get(key: String): String?
    fun set(key: String, value: String?)
}

/** Fallback without persistence, e.g. in tests. */
class InMemoryKeyValueStore : KeyValueStore {
    private val values = mutableMapOf<String, String>()
    override fun get(key: String) = values[key]
    override fun set(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}
