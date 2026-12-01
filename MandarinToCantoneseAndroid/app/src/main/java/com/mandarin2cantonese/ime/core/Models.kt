package com.mandarin2cantonese.ime.core

/** 输入模式：四种模式对应 Windows 版的全拼/双拼，以及新增的九宫格与笔画。 */
enum class InputMode(val id: String, val label: String) {
    QWERTY_FULL("qwerty_full", "全拼"),
    QWERTY_SHUANG("qwerty_shuang", "双拼"),
    NINE_GRID_FULL("nine_grid", "九宫格"),
    STROKE("stroke", "笔画")
}

/** 词库模式：Windows 版没有字词转换算法，粤语输出靠粤语词库优先级实现。 */
enum class LanguageMode(val value: Int, val label: String) {
    MANDARIN(0, "普通话"),
    CANTONESE(1, "粤语")
}

enum class ChineseVariant(val label: String) { SIMPLIFIED("简体"), TRADITIONAL("繁体") }

data class Candidate(
    val text: String,
    val code: String,
    val weight: Int = 0,
    val source: Source = Source.PINYIN,
    val id: Long = 0,
    val wordTraditional: String = "",
    val matchRank: Int = 0,
    val matchedLen: Int = 0,
    val viaInitials: Boolean = false,
    val fullWordMatch: Boolean = false,
    val consumeInputLen: Int = 0,
    val stroke: Boolean = false,
    val isUser: Boolean = false
) {
    enum class Source { PINYIN, STROKE }

    /** 繁体模式下实际显示/上屏的字形。 */
    fun display(variant: ChineseVariant): String =
        if (variant == ChineseVariant.TRADITIONAL && wordTraditional.isNotEmpty()) wordTraditional else text
}

data class InputState(
    val raw: String = "",
    val decoded: String = "",
    val candidates: List<Candidate> = emptyList()
) {
    val isComposing: Boolean get() = raw.isNotEmpty()
}

/** 与 Windows 版 DictEntry 对齐的词条。 */
data class DictEntry(
    val id: Long = 0,
    val word: String = "",
    val wordTrad: String = "",
    val pinyin: String = "",
    val initials: String = "",
    val sylLens: String = "",
    val weight: Int = 0,
    val source: Int = 0,
    var pinModes: Int = 0,
    val libPriority: Int = 0,
    val nasalOnly: Boolean = false,
    val validPinyin: Boolean = true
)

/** 查询结果附带的匹配信息。 */
data class MatchedEntry(
    val entry: DictEntry,
    var viaInitials: Boolean = false,
    var fullWordMatch: Boolean = false,
    var matchRank: Int = 0,
    var matchedLen: Int = 0,
    var consumeInputLen: Int = 0
)
