package com.akshaymk100.tvremote.model

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.edit
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class SavedTV(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** The last known IP address. The router can change it, so [serviceName] is tried as well. */
    val host: String,
    /** The name the TV announces on the network, or null if the address was typed in. */
    val serviceName: String?,
)

data class AppShortcut(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** An Android package name, or a link that the app opens. */
    val target: String,
) {
    companion object {
        val defaults
            get() = listOf(
                AppShortcut(name = "Netflix", target = "com.netflix.ninja"),
                AppShortcut(name = "YouTube", target = "com.google.android.youtube.tv"),
                AppShortcut(name = "Prime Video", target = "com.amazon.amazonvideo.livingroom"),
                AppShortcut(name = "JioHotstar", target = "in.startv.hotstar"),
            )
    }
}

/** Everything the app remembers between launches, apart from this phone's key. */
class AppSettings(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val tvsState = mutableStateOf(
        load("tvs") { SavedTV(it.getString("id"), it.getString("name"), it.getString("host"), it.text("serviceName")) }
            ?: emptyList(),
    )
    private val shortcutsState = mutableStateOf(
        load("shortcuts") { AppShortcut(it.getString("id"), it.getString("name"), it.getString("target")) }
            ?: AppShortcut.defaults,
    )
    private val selectedIDState = mutableStateOf(preferences.getString("selectedTV", null))
    private val usesHapticsState = mutableStateOf(preferences.getBoolean("haptics", true))
    private val showsArrowsState = mutableStateOf(preferences.getBoolean("showsArrowPad", false))
    private val hasUsedTouchPadState = mutableStateOf(preferences.getBoolean("hasUsedTouchPad", false))

    var tvs: List<SavedTV>
        get() = tvsState.value
        set(value) {
            tvsState.value = value
            save("tvs", value) {
                put("id", it.id).put("name", it.name).put("host", it.host).putOpt("serviceName", it.serviceName)
            }
        }

    var shortcuts: List<AppShortcut>
        get() = shortcutsState.value
        set(value) {
            shortcutsState.value = value
            save("shortcuts", value) { put("id", it.id).put("name", it.name).put("target", it.target) }
        }

    var selectedID: String?
        get() = selectedIDState.value
        set(value) {
            selectedIDState.value = value
            preferences.edit { putString("selectedTV", value) }
        }

    var usesHaptics: Boolean
        get() = usesHapticsState.value
        set(value) {
            usesHapticsState.value = value
            preferences.edit { putBoolean("haptics", value) }
        }

    var showsArrows: Boolean
        get() = showsArrowsState.value
        set(value) {
            showsArrowsState.value = value
            preferences.edit { putBoolean("showsArrowPad", value) }
        }

    var hasUsedTouchPad: Boolean
        get() = hasUsedTouchPadState.value
        set(value) {
            if (hasUsedTouchPadState.value == value) return
            hasUsedTouchPadState.value = value
            preferences.edit { putBoolean("hasUsedTouchPad", value) }
        }

    val selectedTV: SavedTV? get() = tvs.find { it.id == selectedID } ?: tvs.firstOrNull()

    fun update(tv: SavedTV) {
        tvs = tvs.map { if (it.id == tv.id) tv else it }
    }

    fun update(shortcut: AppShortcut) {
        shortcuts = shortcuts.map { if (it.id == shortcut.id) shortcut else it }
    }

    /** Adds a TV, or updates it if it was paired before. */
    fun add(name: String, host: String, serviceName: String?): SavedTV {
        val known = tvs.find { it.host == host || (serviceName != null && it.serviceName == serviceName) }
        if (known != null) {
            return known.copy(host = host, serviceName = serviceName ?: known.serviceName).also(::update)
        }
        return SavedTV(name = name, host = host, serviceName = serviceName).also { tvs = tvs + it }
    }

    private fun <T> load(key: String, read: (JSONObject) -> T): List<T>? = try {
        preferences.getString(key, null)?.let(::JSONArray)?.let { array ->
            List(array.length()) { read(array.getJSONObject(it)) }
        }
    } catch (_: JSONException) {
        null
    }

    private fun <T> save(key: String, items: List<T>, write: JSONObject.(T) -> Unit) {
        val array = JSONArray()
        for (item in items) array.put(JSONObject().apply { write(item) })
        preferences.edit { putString(key, array.toString()) }
    }

    private fun JSONObject.text(key: String): String? = if (has(key)) getString(key) else null
}
