package com.mandarin2cantonese.ime.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.mandarin2cantonese.ime.core.Candidate
import com.mandarin2cantonese.ime.core.InputMode

/** 自绘键盘面板：候选栏 + 按键区，全部用布局代码实现，避免依赖第三方键盘库。 */
class KeyboardPanel(context: Context) : LinearLayout(context) {

    var onKey: (String) -> Unit = {}
    var onCandidate: (Candidate) -> Unit = {}
    var onModeCycle: () -> Unit = {}
    var onSettings: () -> Unit = {}

    private val preview = TextView(context).apply {
        textSize = 16f
        setTextColor(Color.parseColor("#4A4A4A"))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        layoutParams = LayoutParams(0, dp(40), 1f)
        setPadding(dp(10), 0, dp(4), 0)
        gravity = Gravity.CENTER_VERTICAL
    }
    private val candidateRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val candidateScroller = HorizontalScrollView(context).apply {
        addView(candidateRow, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        layoutParams = LayoutParams(0, dp(44), 1f)
    }
    private val keyArea = LinearLayout(context).apply { orientation = VERTICAL }
    private var mode = InputMode.QWERTY_FULL
    private var showingSymbols = false

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#E8EAED"))
        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F8F9FA"))
            addView(preview)
            addView(candidateScroller)
        }
        addView(top, LayoutParams(MATCH_PARENT, dp(44)))
        addView(keyArea, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun render(mode: InputMode, candidates: List<Candidate>, raw: String) {
        this.mode = mode
        preview.text = when (mode) {
            InputMode.STROKE -> "$raw  ${raw.map { STROKE_NAMES[it] ?: "" }.joinToString("")}"
            else -> raw
        }
        candidateRow.removeAllViews()
        for ((index, candidate) in candidates.take(40).withIndex()) {
            val label = if (index < 9) "${index + 1}. ${candidate.text}" else candidate.text
            val view = TextView(context).apply {
                text = label
                textSize = 19f
                setTextColor(if (candidate.isUser) Color.parseColor("#D32F2F") else Color.parseColor("#222222"))
                setPadding(dp(12), 0, dp(12), 0)
                gravity = Gravity.CENTER
                isSingleLine = true
                setOnClickListener { onCandidate(candidate) }
            }
            candidateRow.addView(view, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        if (candidates.isEmpty()) {
            candidateRow.addView(TextView(context).apply {
                text = "输入拼音 / 笔画…"
                textSize = 15f
                setTextColor(Color.parseColor("#9AA0A6"))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(10), 0)
            }, LayoutParams(WRAP_CONTENT, MATCH_PARENT))
        }
        candidateScroller.post { candidateScroller.scrollTo(0, 0) }
        renderKeys()
    }

    private fun renderKeys() {
        keyArea.removeAllViews()
        when (mode) {
            InputMode.QWERTY_FULL, InputMode.QWERTY_SHUANG -> {
                if (showingSymbols) {
                    addKeyRow(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"))
                    addKeyRow(listOf("!", "@", "#", "¥", "%", "&", "*", "(", ")", "="))
                    addKeyRow(listOf("，", "。", "？", "！", "：", "；", "“", "”", "、"))
                } else {
                    addKeyRow("qwertyuiop".map { it.toString() })
                    addKeyRow("asdfghjkl".map { it.toString() })
                    addKeyRow("zxcvbnm".map { it.toString() })
                }
                addFunctionRow()
            }
            InputMode.NINE_GRID_FULL -> {
                addKeyRow(listOf("1，。", "2abc", "3def"), tall = true)
                addKeyRow(listOf("4ghi", "5jkl", "6mno"), tall = true)
                addKeyRow(listOf("7pqrs", "8tuv", "9wxyz"), tall = true)
                addKeyRow(listOf("模式", "0空格", "退格"), tall = true)
                addKeyRow(listOf("设置", "回车"), tall = false)
            }
            InputMode.STROKE -> {
                addKeyRow(listOf("一", "丨", "丿", "丶", "乙"), tall = true)
                addKeyRow(listOf("模式", "空格", "退格", "回车", "设置"), tall = true)
            }
        }
    }

    private fun addFunctionRow() {
        addKeyRow(
            listOf(
                if (showingSymbols) "字母" else "符",
                "模式", "空格", "退格", "回车", "设置"
            )
        )
    }

    private fun addKeyRow(values: List<String>, tall: Boolean = false) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        for (value in values) {
            val label = when (value) {
                "退格" -> "⌫"
                "回车" -> "↵"
                "空格" -> "空格"
                "模式" -> mode.label
                "符", "字母" -> value
                else -> if (mode == InputMode.NINE_GRID_FULL && value.length > 1 && value[0].isDigit()) value else value.uppercase()
            }
            val button = Button(context).apply {
                text = label
                textSize = if (label.length > 3) 13f else 18f
                typeface = Typeface.DEFAULT
                setTextColor(Color.parseColor("#202124"))
                setBackgroundColor(Color.parseColor("#FFFFFF"))
                isAllCaps = false
                minHeight = 0
                minimumHeight = 0
                setPadding(2, dp(6), 2, dp(6))
                setOnClickListener { handleKey(value) }
            }
            row.addView(button, LayoutParams(0, dp(if (tall) 58 else 52), 1f).apply {
                setMargins(dp(2), dp(3), dp(2), dp(3))
            })
        }
        keyArea.addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun handleKey(value: String) {
        when (value) {
            "退格" -> onKey("BACKSPACE")
            "回车" -> onKey("ENTER")
            "空格" -> onKey(" ")
            "模式" -> onModeCycle()
            "设置" -> onSettings()
            "符" -> { showingSymbols = true; renderKeys() }
            "字母" -> { showingSymbols = false; renderKeys() }
            "0空格" -> onKey(" ")
            else -> {
                val mapped = if (mode == InputMode.STROKE) STROKE_DIGITS[value] ?: value
                else if (value.length > 1 && value[0].isDigit()) value.take(1)
                else value
                onKey(mapped)
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    companion object {
        private val STROKE_NAMES = mapOf('1' to "横", '2' to "竖", '3' to "撇", '4' to "点", '5' to "折")
        private val STROKE_DIGITS = mapOf("一" to "1", "丨" to "2", "丿" to "3", "丶" to "4", "乙" to "5")
    }
}
