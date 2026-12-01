package com.mandarin2cantonese.ime.core

import android.content.Context

/** 用 SharedPreferences 代替 Windows 版注册表中的 Mode/Variant/PinyinMode 等设置。 */
object Settings {
    private const val PREF = "m2c_ime_settings"
    const val KEY_MODE = "input_mode"
    const val KEY_LANGUAGE = "language_mode"
    const val KEY_VARIANT = "variant"
    const val KEY_CANDIDATES = "candidate_count"

    fun get(context: Context, key: String, default: String): String =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(key, default) ?: default

    fun put(context: Context, key: String, value: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }

    fun inputMode(context: Context): InputMode =
        InputMode.entries.firstOrNull { it.id == get(context, KEY_MODE, InputMode.QWERTY_FULL.id) } ?: InputMode.QWERTY_FULL

    fun languageMode(context: Context): LanguageMode =
        LanguageMode.entries.firstOrNull { it.value.toString() == get(context, KEY_LANGUAGE, "0") } ?: LanguageMode.MANDARIN

    fun variant(context: Context): ChineseVariant =
        ChineseVariant.entries.firstOrNull { it.name == get(context, KEY_VARIANT, ChineseVariant.SIMPLIFIED.name) }
            ?: ChineseVariant.SIMPLIFIED

    fun candidateCount(context: Context): Int =
        get(context, KEY_CANDIDATES, "20").toIntOrNull()?.coerceIn(5, 40) ?: 20
}
