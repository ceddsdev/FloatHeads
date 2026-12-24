package com.floatheads.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class BubbleType {
    WEB,
    NOTES,
    CALCULATOR
}

enum class BubbleSize(val diameterDp: Int, val label: String) {
    SMALL(52, "Small"),
    MEDIUM(60, "Medium"),
    LARGE(70, "Large");

    companion object {
        fun fromName(name: String?): BubbleSize =
            entries.firstOrNull { it.name == name } ?: MEDIUM
    }
}

data class BubbleItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val type: BubbleType,
    val url: String = "",
    val badgeText: String = "",
    val colorHex: String = "#0084FF",
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = false
) {
    fun displayBadge(): String {
        if (badgeText.isNotBlank()) return badgeText.take(2)
        return title.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "A" }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("type", type.name)
        put("url", url)
        put("badgeText", badgeText)
        put("colorHex", colorHex)
        put("enabled", enabled)
        put("isBuiltIn", isBuiltIn)
    }

    companion object {
        fun fromJson(obj: JSONObject): BubbleItem {
            val typeName = obj.optString("type", BubbleType.WEB.name)
            val parsedType = BubbleType.entries.firstOrNull { it.name == typeName } ?: BubbleType.WEB
            return BubbleItem(
                id = obj.optString("id", UUID.randomUUID().toString()),
                title = obj.optString("title", "Shortcut"),
                type = parsedType,
                url = obj.optString("url", ""),
                badgeText = obj.optString("badgeText", ""),
                colorHex = obj.optString("colorHex", "#0084FF"),
                enabled = obj.optBoolean("enabled", true),
                isBuiltIn = obj.optBoolean("isBuiltIn", false)
            )
        }

        fun serializeList(items: List<BubbleItem>): String {
            val arr = JSONArray()
            items.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun deserializeList(raw: String): List<BubbleItem> {
            val arr = JSONArray(raw)
            val out = mutableListOf<BubbleItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(fromJson(obj))
            }
            return out
        }
    }
}

data class BubbleSettings(
    val bubbleSize: BubbleSize = BubbleSize.MEDIUM,
    val idleAlphaPercent: Int = 85,
    val autoDimIdle: Boolean = true,
    val desktopMode: Boolean = false,
    val startMinimized: Boolean = false,
    val lastActiveBubbleId: String = "preset_messenger",
    val lastBubbleX: Int = Int.MIN_VALUE,
    val lastBubbleY: Int = 260,
    val lastPanelExpandedHeightDp: Int = 520
)

object PresetShortcuts {
    val accentPalette = listOf(
        "#0084FF", // Messenger Blue
        "#7C4DFF", // Electric Violet
        "#EA4335", // Gmail Red
        "#25D366", // WhatsApp Green
        "#10A37F", // Emerald
        "#FF6D00", // Amber Orange
        "#E91E63", // Rose Pink
        "#00B8D4", // Cyan
        "#37474F"  // Slate
    )

    fun defaults(): List<BubbleItem> = listOf(
        BubbleItem(
            id = "preset_messenger",
            title = "Messenger",
            type = BubbleType.WEB,
            url = "https://www.messenger.com",
            badgeText = "M",
            colorHex = "#0084FF",
            enabled = true,
            isBuiltIn = true
        ),
        BubbleItem(
            id = "preset_gmail",
            title = "Gmail",
            type = BubbleType.WEB,
            url = "https://mail.google.com",
            badgeText = "G",
            colorHex = "#EA4335",
            enabled = true,
            isBuiltIn = true
        ),
        BubbleItem(
            id = "preset_notes",
            title = "Quick Notes",
            type = BubbleType.NOTES,
            badgeText = "N",
            colorHex = "#FF6D00",
            enabled = true,
            isBuiltIn = true
        ),
        BubbleItem(
            id = "preset_calc",
            title = "Calculator",
            type = BubbleType.CALCULATOR,
            badgeText = "=",
            colorHex = "#37474F",
            enabled = true,
            isBuiltIn = true
        ),
        BubbleItem(
            id = "preset_whatsapp",
            title = "WhatsApp",
            type = BubbleType.WEB,
            url = "https://web.whatsapp.com",
            badgeText = "W",
            colorHex = "#25D366",
            enabled = true,
            isBuiltIn = false
        ),
        BubbleItem(
            id = "preset_google",
            title = "Google",
            type = BubbleType.WEB,
            url = "https://www.google.com",
            badgeText = "Q",
            colorHex = "#7C4DFF",
            enabled = true,
            isBuiltIn = false
        ),
        BubbleItem(
            id = "preset_youtube",
            title = "YouTube",
            type = BubbleType.WEB,
            url = "https://m.youtube.com",
            badgeText = "YT",
            colorHex = "#E91E63",
            enabled = false,
            isBuiltIn = false
        )
    )
}
