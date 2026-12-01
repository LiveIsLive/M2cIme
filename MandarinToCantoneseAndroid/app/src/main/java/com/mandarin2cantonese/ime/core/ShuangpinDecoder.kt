package com.mandarin2cantonese.ime.core

/** 微软/搜狗双拼解码，移植自 Windows IMEEngine.cpp 的 ShuangpinDecode 系列函数。 */
object ShuangpinDecoder {

    private val INITIALS = mapOf(
        'b' to "b", 'p' to "p", 'm' to "m", 'f' to "f", 'd' to "d", 't' to "t",
        'n' to "n", 'l' to "l", 'g' to "g", 'k' to "k", 'h' to "h", 'j' to "j",
        'q' to "q", 'x' to "x", 'z' to "z", 'c' to "c", 's' to "s", 'r' to "r",
        'y' to "y", 'w' to "w", 'v' to "zh", 'i' to "ch", 'u' to "sh"
    )

    private val FINALS = mapOf(
        'a' to listOf("a"), 'b' to listOf("ou"), 'c' to listOf("iao"),
        'd' to listOf("iang", "uang"), 'e' to listOf("e"), 'f' to listOf("en"),
        'g' to listOf("eng"), 'h' to listOf("ang"), 'i' to listOf("i"), 'j' to listOf("an"),
        'k' to listOf("ao"), 'l' to listOf("ai"), 'm' to listOf("ian"), 'n' to listOf("in"),
        'o' to listOf("o", "uo"), 'p' to listOf("un"), 'q' to listOf("iu"),
        'r' to listOf("uan", "er"), 's' to listOf("iong", "ong"), 't' to listOf("ue"),
        'u' to listOf("u"), 'v' to listOf("ue", "ui"), 'w' to listOf("ua", "ia"),
        'x' to listOf("ie"), 'y' to listOf("uai", "v"), 'z' to listOf("ei"), ';' to listOf("ing")
    )

    private fun isKey(c: Char): Boolean = c.isAsciiLetter() || c == ';'

    private fun combine(initial: String, final: String): String =
        if (final == "v") {
            if (initial in setOf("j", "q", "x", "y")) initial + "u" else initial + "v"
        } else initial + final

    fun decodePair(k1: Char, k2: Char): String {
        val finals = FINALS[k2].orEmpty()
        if (k1 == 'o') return finals.firstOrNull { PinyinSegmenter.isValidSyllable(it) } ?: finals.firstOrNull().orEmpty()
        val initial = INITIALS[k1].orEmpty()
        for (final in finals) {
            val candidate = combine(initial, final)
            if (PinyinSegmenter.isValidSyllable(candidate)) return candidate
        }
        return if (finals.isEmpty()) initial else combine(initial, finals.first())
    }

    /** 双拼原始按键串 -> 完整拼音串；非拼音键跳过，末尾孤键按声母处理。 */
    fun decode(raw: String): String {
        val result = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (!isKey(c)) { i++; continue }
            if (i + 1 >= raw.length || !isKey(raw[i + 1])) {
                result.append(INITIALS[c].orEmpty())
                i++
                continue
            }
            result.append(decodePair(c, raw[i + 1]))
            i += 2
        }
        return result.toString()
    }

    private data class Seg(val rawKeys: Int, val decodedLen: Int)

    private fun segments(raw: String): List<Seg> {
        val segs = ArrayList<Seg>()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (!isKey(c)) { i++; continue }
            if (i + 1 >= raw.length || !isKey(raw[i + 1])) {
                segs += Seg(1, INITIALS[c].orEmpty().length)
                i++
                continue
            }
            segs += Seg(2, decodePair(c, raw[i + 1]).length)
            i += 2
        }
        return segs
    }

    /** 消耗 decodedConsume 个拼音字母对应删除的原始按键数（落在音节中间时整段删除）。 */
    fun rawKeysForDecodedLen(raw: String, decodedConsume: Int): Int {
        var decAcc = 0
        var rawAcc = 0
        for (seg in segments(raw)) {
            if (decAcc >= decodedConsume) break
            if (decAcc + seg.decodedLen <= decodedConsume) {
                decAcc += seg.decodedLen
                rawAcc += seg.rawKeys
            } else {
                rawAcc += seg.rawKeys
                break
            }
        }
        return rawAcc
    }

    /** 从组合串头部删除 nKeys 个双拼按键（中间的标点随按键一起删掉）。 */
    fun consumeKeys(raw: String, nKeys: Int): String {
        var consumed = 0
        var keysSeen = 0
        for (c in raw) {
            if (keysSeen >= nKeys) break
            consumed++
            if (isKey(c)) keysSeen++
        }
        return raw.substring(consumed.coerceAtMost(raw.length))
    }
}
