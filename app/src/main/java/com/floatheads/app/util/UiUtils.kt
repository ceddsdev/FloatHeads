package com.floatheads.app.util

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import kotlin.math.roundToInt

object UiUtils {

    fun dpToPx(context: Context, dp: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        ).roundToInt()

    fun dpToPx(context: Context, dp: Int): Int = dpToPx(context, dp.toFloat())

    fun parseColorSafe(hex: String, fallback: Int = Color.parseColor("#0084FF")): Int =
        runCatching { Color.parseColor(hex.trim()) }.getOrDefault(fallback)

    fun createCircleDrawable(
        colorInt: Int,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthPx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(colorInt)
        if (strokeWidthPx > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    fun createRoundedDrawable(
        colorInt: Int,
        cornerRadiusPx: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthPx: Int = 0
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = cornerRadiusPx
        setColor(colorInt)
        if (strokeWidthPx > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        // Treat plain search phrases (containing spaces or lacking a dot) as Google searches.
        if (trimmed.contains(' ') || !trimmed.contains('.')) {
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            return "https://www.google.com/search?q=$encoded"
        }
        return "https://$trimmed"
    }

    fun isValidHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return runCatching {
            val uri = java.net.URI(candidate)
            (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    fun shortHost(url: String): String {
        if (url.isBlank()) return ""
        return runCatching {
            val host = java.net.URI(url).host ?: return@runCatching url
            host.removePrefix("www.").removePrefix("m.")
        }.getOrDefault(url)
    }
}
