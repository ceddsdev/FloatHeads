package com.floatheads.app

import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleType
import com.floatheads.app.data.PresetShortcuts
import com.floatheads.app.overlay.CalculatorEngine
import com.floatheads.app.util.UiUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleLogicTest {

    @Test
    fun bubbleListRoundTripsThroughJson() {
        val original = PresetShortcuts.defaults()
        val encoded = BubbleItem.serializeList(original)
        val decoded = BubbleItem.deserializeList(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun badgeFallbackUsesInitials() {
        val single = BubbleItem(title = "Reddit", type = BubbleType.WEB)
        val multi = BubbleItem(title = "Quick Notes", type = BubbleType.NOTES)
        val explicit = BubbleItem(title = "YouTube", type = BubbleType.WEB, badgeText = "YT")
        assertEquals("R", single.displayBadge())
        assertEquals("QN", multi.displayBadge())
        assertEquals("YT", explicit.displayBadge())
    }

    @Test
    fun urlNormalizationAndValidation() {
        assertEquals("https://mail.google.com", UiUtils.normalizeUrl("mail.google.com"))
        assertEquals("https://example.com", UiUtils.normalizeUrl("https://example.com"))
        assertEquals(
            "https://www.google.com/search?q=hello+world",
            UiUtils.normalizeUrl("hello world")
        )
        assertTrue(UiUtils.isValidHttpUrl("chatgpt.com"))
        assertTrue(UiUtils.isValidHttpUrl("https://www.messenger.com"))
        assertFalse(UiUtils.isValidHttpUrl(""))
        assertFalse(UiUtils.isValidHttpUrl("ftp://example.com"))
    }

    @Test
    fun calculatorHandlesArithmeticAndDivideByZero() {
        val calc = CalculatorEngine()
        calc.pressDigit("1")
        calc.pressDigit("2")
        calc.pressOperator('+')
        calc.pressDigit("3")
        calc.pressDigit("0")
        calc.pressEquals()
        assertEquals("42", calc.displayValue())

        calc.pressOperator('÷')
        calc.pressDigit("0")
        calc.pressEquals()
        assertEquals("Error", calc.displayValue())

        calc.pressDigit("5")
        calc.pressPercent()
        assertEquals("0.05", calc.displayValue())
    }
}
