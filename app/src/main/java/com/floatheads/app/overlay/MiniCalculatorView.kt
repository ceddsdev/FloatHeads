package com.floatheads.app.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.floatheads.app.util.UiUtils
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Pure Kotlin arithmetic engine kept separate from Android views so it can be unit tested.
 */
class CalculatorEngine {
    private var currentInput: String = "0"
    private var storedValue: BigDecimal? = null
    private var pendingOp: Char? = null
    private var resetOnNextDigit: Boolean = false
    private var expressionPreview: String = ""
    private var errorState: Boolean = false

    fun displayValue(): String = currentInput
    fun previewValue(): String = expressionPreview

    fun pressDigit(d: String) {
        if (errorState) clear()
        if (resetOnNextDigit) {
            currentInput = if (d == ".") "0." else d
            resetOnNextDigit = false
            return
        }
        if (d == ".") {
            if (!currentInput.contains(".")) currentInput += "."
            return
        }
        currentInput = if (currentInput == "0") d else currentInput + d
        if (currentInput.length > 14) currentInput = currentInput.take(14)
    }

    fun pressOperator(op: Char) {
        if (errorState) clear()
        val parsed = currentInput.toBigDecimalOrNull() ?: BigDecimal.ZERO
        if (storedValue != null && pendingOp != null && !resetOnNextDigit) {
            val computed = compute(storedValue!!, parsed, pendingOp!!)
            if (computed == null) {
                setError()
                return
            }
            storedValue = computed
            currentInput = format(computed)
        } else {
            storedValue = parsed
        }
        pendingOp = op
        resetOnNextDigit = true
        expressionPreview = "${format(storedValue!!)} $op"
    }

    fun pressEquals() {
        if (errorState) {
            clear()
            return
        }
        val left = storedValue ?: return
        val op = pendingOp ?: return
        val right = currentInput.toBigDecimalOrNull() ?: BigDecimal.ZERO
        expressionPreview = "${format(left)} $op ${format(right)} ="
        val result = compute(left, right, op)
        if (result == null) {
            setError()
            return
        }
        currentInput = format(result)
        storedValue = null
        pendingOp = null
        resetOnNextDigit = true
    }

    fun pressPercent() {
        if (errorState) return
        val value = currentInput.toBigDecimalOrNull() ?: return
        currentInput = format(value.divide(BigDecimal(100), 10, RoundingMode.HALF_UP))
    }

    fun pressToggleSign() {
        if (errorState || currentInput == "0") return
        currentInput = if (currentInput.startsWith("-")) currentInput.drop(1) else "-$currentInput"
    }

    fun pressBackspace() {
        if (errorState || resetOnNextDigit) {
            currentInput = "0"
            errorState = false
            resetOnNextDigit = false
            return
        }
        currentInput = if (currentInput.length <= 1 || (currentInput.length == 2 && currentInput.startsWith("-"))) {
            "0"
        } else {
            currentInput.dropLast(1)
        }
    }

    fun clear() {
        currentInput = "0"
        storedValue = null
        pendingOp = null
        resetOnNextDigit = false
        expressionPreview = ""
        errorState = false
    }

    private fun setError() {
        currentInput = "Error"
        storedValue = null
        pendingOp = null
        expressionPreview = ""
        errorState = true
    }

    private fun compute(a: BigDecimal, b: BigDecimal, op: Char): BigDecimal? = when (op) {
        '+' -> a.add(b)
        '-' -> a.subtract(b)
        '×' -> a.multiply(b)
        '÷' -> if (b.compareTo(BigDecimal.ZERO) == 0) null else a.divide(b, 10, RoundingMode.HALF_UP)
        else -> b
    }

    private fun format(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        val plain = if (stripped.scale() < 0) stripped.setScale(0).toPlainString() else stripped.toPlainString()
        return if (plain.length > 14) stripped.round(java.math.MathContext(10)).toString() else plain
    }
}

class MiniCalculatorView(context: Context) : LinearLayout(context) {

    private val engine = CalculatorEngine()
    private val previewView: TextView
    private val displayView: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#111318"))
        val pad = UiUtils.dpToPx(context, 12)
        setPadding(pad, pad, pad, pad)

        previewView = TextView(context).apply {
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#9BA3B5"))
            gravity = Gravity.END
            maxLines = 1
        }
        addView(previewView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        displayView = TextView(context).apply {
            text = "0"
            textSize = 36f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            gravity = Gravity.END
            maxLines = 1
            setPadding(0, UiUtils.dpToPx(context, 4), 0, UiUtils.dpToPx(context, 14))
        }
        addView(displayView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val buttons = listOf(
            "C", "⌫", "%", "÷",
            "7", "8", "9", "×",
            "4", "5", "6", "-",
            "1", "2", "3", "+",
            "±", "0", ".", "="
        )

        val grid = GridLayout(context).apply {
            rowCount = 5
            columnCount = 4
        }

        val gap = UiUtils.dpToPx(context, 6)
        buttons.forEachIndexed { index, label ->
            val bgColor = when (label) {
                "÷", "×", "-", "+" -> Color.parseColor("#2A5BFF")
                "=" -> Color.parseColor("#0084FF")
                "C", "⌫", "%" -> Color.parseColor("#2C3240")
                else -> Color.parseColor("#1D212B")
            }
            val btn = Button(context).apply {
                text = label
                textSize = 18f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = UiUtils.createRoundedDrawable(
                    colorInt = bgColor,
                    cornerRadiusPx = UiUtils.dpToPx(context, 14).toFloat()
                )
                setOnClickListener { handleKey(label) }
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(0, 0, 0, 0)
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(index / 4, 1f),
                GridLayout.spec(index % 4, 1f)
            ).apply {
                width = 0
                height = UiUtils.dpToPx(context, 50)
                setMargins(gap / 2, gap / 2, gap / 2, gap / 2)
            }
            grid.addView(btn, params)
        }

        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun handleKey(label: String) {
        when (label) {
            "C" -> engine.clear()
            "⌫" -> engine.pressBackspace()
            "%" -> engine.pressPercent()
            "±" -> engine.pressToggleSign()
            "=" -> engine.pressEquals()
            "+", "-", "×", "÷" -> engine.pressOperator(label.first())
            else -> engine.pressDigit(label)
        }
        previewView.text = engine.previewValue()
        displayView.text = engine.displayValue()
    }

    fun resetIfNeeded(): View = this
}
