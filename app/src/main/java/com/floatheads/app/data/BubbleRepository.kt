package com.floatheads.app.data

import android.content.Context
import android.content.SharedPreferences

class BubbleRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getShortcuts(): List<BubbleItem> {
        val raw = prefs.getString(KEY_SHORTCUTS, null) ?: return PresetShortcuts.defaults().also {
            saveShortcuts(it)
        }
        return runCatching { BubbleItem.deserializeList(raw) }
            .getOrElse {
                PresetShortcuts.defaults().also { saveShortcuts(it) }
            }
    }

    fun getEnabledShortcuts(): List<BubbleItem> = getShortcuts().filter { it.enabled }

    fun saveShortcuts(items: List<BubbleItem>) {
        prefs.edit().putString(KEY_SHORTCUTS, BubbleItem.serializeList(items)).apply()
    }

    fun upsertShortcut(item: BubbleItem) {
        val current = getShortcuts().toMutableList()
        val index = current.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            current[index] = item
        } else {
            current.add(item)
        }
        saveShortcuts(current)
    }

    fun deleteShortcut(id: String) {
        val updated = getShortcuts().filterNot { it.id == id }
        saveShortcuts(updated)
    }

    fun toggleShortcut(id: String, enabled: Boolean) {
        val updated = getShortcuts().map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveShortcuts(updated)
    }

    fun getSettings(): BubbleSettings {
        return BubbleSettings(
            bubbleSize = BubbleSize.fromName(prefs.getString(KEY_SIZE, BubbleSize.MEDIUM.name)),
            idleAlphaPercent = prefs.getInt(KEY_IDLE_ALPHA, 85).coerceIn(35, 100),
            autoDimIdle = prefs.getBoolean(KEY_AUTO_DIM, true),
            desktopMode = prefs.getBoolean(KEY_DESKTOP_MODE, false),
            startMinimized = prefs.getBoolean(KEY_START_MINIMIZED, false),
            lastActiveBubbleId = prefs.getString(KEY_LAST_ACTIVE_ID, "preset_messenger") ?: "preset_messenger",
            lastBubbleX = prefs.getInt(KEY_LAST_X, Int.MIN_VALUE),
            lastBubbleY = prefs.getInt(KEY_LAST_Y, 260),
            lastPanelExpandedHeightDp = prefs.getInt(KEY_PANEL_HEIGHT_DP, 520)
        )
    }

    fun saveSettings(settings: BubbleSettings) {
        prefs.edit()
            .putString(KEY_SIZE, settings.bubbleSize.name)
            .putInt(KEY_IDLE_ALPHA, settings.idleAlphaPercent.coerceIn(35, 100))
            .putBoolean(KEY_AUTO_DIM, settings.autoDimIdle)
            .putBoolean(KEY_DESKTOP_MODE, settings.desktopMode)
            .putBoolean(KEY_START_MINIMIZED, settings.startMinimized)
            .putString(KEY_LAST_ACTIVE_ID, settings.lastActiveBubbleId)
            .putInt(KEY_LAST_X, settings.lastBubbleX)
            .putInt(KEY_LAST_Y, settings.lastBubbleY)
            .putInt(KEY_PANEL_HEIGHT_DP, settings.lastPanelExpandedHeightDp)
            .apply()
    }

    fun saveBubblePosition(x: Int, y: Int) {
        prefs.edit()
            .putInt(KEY_LAST_X, x)
            .putInt(KEY_LAST_Y, y)
            .apply()
    }

    fun saveLastActiveBubbleId(id: String) {
        prefs.edit().putString(KEY_LAST_ACTIVE_ID, id).apply()
    }

    fun getQuickNote(): String = prefs.getString(KEY_QUICK_NOTE, "") ?: ""

    fun saveQuickNote(note: String) {
        prefs.edit().putString(KEY_QUICK_NOTE, note).apply()
    }

    companion object {
        private const val PREFS_NAME = "float_heads_prefs"
        private const val KEY_SHORTCUTS = "shortcuts_json"
        private const val KEY_SIZE = "bubble_size"
        private const val KEY_IDLE_ALPHA = "idle_alpha_percent"
        private const val KEY_AUTO_DIM = "auto_dim_idle"
        private const val KEY_DESKTOP_MODE = "desktop_mode"
        private const val KEY_START_MINIMIZED = "start_minimized"
        private const val KEY_LAST_ACTIVE_ID = "last_active_bubble_id"
        private const val KEY_LAST_X = "last_bubble_x"
        private const val KEY_LAST_Y = "last_bubble_y"
        private const val KEY_PANEL_HEIGHT_DP = "panel_expanded_height_dp"
        private const val KEY_QUICK_NOTE = "quick_note_text"
    }
}
