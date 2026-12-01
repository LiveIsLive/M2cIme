package com.mandarin2cantonese.ime

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.mandarin2cantonese.ime.core.ChineseVariant
import com.mandarin2cantonese.ime.core.InputMode
import com.mandarin2cantonese.ime.core.LanguageMode
import com.mandarin2cantonese.ime.core.Settings as ImeSettings

class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings_title)
        val root = ScrollView(this)
        val content = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        root.addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        content.addView(sectionTitle("输入模式"))
        val modes = radioGroup(
            InputMode.entries.map { it.id to "${it.label}（${modeHint(it)}）" },
            ImeSettings.inputMode(this).id
        ) { id, _ -> ImeSettings.put(this, ImeSettings.KEY_MODE, id) }
        content.addView(modes)

        content.addView(sectionTitle("输出语言（与 Windows 版一致，通过词库优先级切换）"))
        content.addView(radioGroup(
            LanguageMode.entries.map { it.value.toString() to it.label },
            ImeSettings.languageMode(this).value.toString()
        ) { id, _ -> ImeSettings.put(this, ImeSettings.KEY_LANGUAGE, id) })

        content.addView(sectionTitle("字形"))
        content.addView(radioGroup(
            ChineseVariant.entries.map { it.name to it.label },
            ImeSettings.variant(this).name
        ) { id, _ -> ImeSettings.put(this, ImeSettings.KEY_VARIANT, id) })

        content.addView(sectionTitle("候选数量"))
        content.addView(radioGroup(
            listOf("10" to "10 个", "20" to "20 个", "30" to "30 个", "40" to "40 个"),
            ImeSettings.candidateCount(this).toString()
        ) { id, _ -> ImeSettings.put(this, ImeSettings.KEY_CANDIDATES, id) })

        content.addView(TextView(this).apply {
            text = "笔画输入：1=横 2=竖 3=撇 4=点 5=折。笔画码与拼音共用同一个 SQLite 词库。" +
                "双拼采用微软/搜狗键位（zh=v、ch=i、sh=u，零声母用 o）。"
            textSize = 14f
            setTextColor(Color.parseColor("#5F6368"))
            setPadding(0, dp(16), 0, dp(8))
        })

        content.addView(Button(this).apply {
            text = "前往系统输入法设置（启用/切换输入法）"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })

        setContentView(root)
    }

    private fun modeHint(mode: InputMode): String = when (mode) {
        InputMode.QWERTY_FULL -> "26 键全拼"
        InputMode.QWERTY_SHUANG -> "26 键双拼"
        InputMode.NINE_GRID_FULL -> "2-9 数字键全拼"
        InputMode.STROKE -> "1-5 笔形键"
    }

    private fun sectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 17f
        setTextColor(Color.parseColor("#1A73E8"))
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun radioGroup(
        items: List<Pair<String, String>>,
        selectedId: String,
        onSelect: (String, String) -> Unit
    ): RadioGroup = RadioGroup(this).apply {
        orientation = RadioGroup.VERTICAL
        for ((id, label) in items) {
            addView(RadioButton(this@SettingsActivity).apply {
                this.id = View.generateViewId()
                text = label
                textSize = 16f
                isChecked = id == selectedId
                setTag(id)
            }, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        setOnCheckedChangeListener { group, checkedId ->
            val button = group.findViewById<RadioButton>(checkedId) ?: return@setOnCheckedChangeListener
            onSelect(button.tag as String, button.text.toString())
        }
        gravity = Gravity.START
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
