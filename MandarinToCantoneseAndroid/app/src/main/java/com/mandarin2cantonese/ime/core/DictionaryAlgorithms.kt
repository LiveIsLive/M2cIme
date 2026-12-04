package com.mandarin2cantonese.ime.core

/** Dictionary.cpp 中纯算法部分的一对一移植（简拼、混拼、规则覆盖、输入声母数）。 */
internal object DictionaryAlgorithms {

    private const val INITIAL_LETTERS = "bpmfdtnlgkhjqxzcsryw"

    fun initialOfSyllable(syllable: String): String =
        if (syllable.length >= 2 && syllable.substring(0, 2) in setOf("zh", "ch", "sh"))
            syllable.substring(0, 2)
        else syllable.take(1)

    fun isNasalOnlyPinyin(pinyin: String): Boolean = when {
        pinyin.length == 1 -> pinyin == "n" || pinyin == "m"
        pinyin.startsWith("hng") -> true
        else -> pinyin.startsWith("ng") || pinyin.startsWith("hm")
    }

    fun isValidPinyinSequence(pinyin: String): Boolean {
        var remainder = ""
        val syllables = PinyinSegmenter.segment(pinyin) { remainder = it }
        return syllables.isNotEmpty() && remainder.isEmpty()
    }

    fun coveredSyllableCount(sylLens: String, queryLen: Int): Int {
        var covered = 0
        var off = 0
        for (ch in sylLens) {
            if (off >= queryLen) break
            covered++
            off += ch.code
        }
        return covered
    }

    fun countInputInitials(query: String): Int {
        var remainder = ""
        val syllables = PinyinSegmenter.segment(query) { remainder = it }
        var count = syllables.size
        for (c in remainder) if (c in INITIAL_LETTERS) count++
        return if (count > 0) count else query.length
    }

    fun isInitialLetter(c: Char): Boolean = c in INITIAL_LETTERS

    fun initialLenAt(pinyin: String, off: Int, len: Int): Int =
        if (len >= 2 && off + 1 < pinyin.length && pinyin[off] in "zcs" && pinyin[off + 1] == 'h') 2 else 1

    fun compactPinyin(pinyin: String): String = if (' ' in pinyin) pinyin.replace(" ", "") else pinyin

    fun joinSyllablesSpaced(syllables: List<String>): String = syllables.joinToString(" ")

    fun ruleConsume(entry: DictEntry, input: String): Int {
        if (entry.sylLens.isEmpty() || input.isEmpty() || input.length > 127) return 0
        var cur = BooleanArray(input.length + 1).also { it[0] = true }
        var off = 0
        for (i in entry.sylLens.indices) {
            if (i > 0 && off < entry.pinyin.length && entry.pinyin[off] == ' ') off++
            val len = entry.sylLens[i].code
            if (len == 0 || off + len > entry.pinyin.length) return 0
            val next = BooleanArray(input.length + 1)
            var any = false
            for (pos in input.indices) {
                if (!cur[pos]) continue
                if (pos + len <= input.length && input.regionMatches(pos, entry.pinyin, off, len)) next[pos + len] = true
                val c = input[pos]
                if (c == entry.pinyin[off] && (isInitialLetter(c) || !isInitialLetter(entry.pinyin[off]))) next[pos + 1] = true
                if (pos + 1 < input.length) {
                    val c0 = input[pos]
                    val c1 = input[pos + 1]
                    val nextIsInitial = (pos + 2 == input.length) || isInitialLetter(input[pos + 2])
                    if (nextIsInitial && c0 in "zcs" && c1 == 'h' && off + 1 < entry.pinyin.length &&
                        entry.pinyin[off] == c0 && entry.pinyin[off + 1] == 'h'
                    ) next[pos + 2] = true
                }
            }
            if (!next.any { it }) return 0
            cur = next
            off += len
        }
        for (p in input.length downTo 1) if (cur[p]) return p
        return 0
    }

    enum class InitialsMatch { NONE, PREFIX, FULL }

    fun matchInitials(pinyin: String, sylLens: String, query: String): InitialsMatch {
        if (query.isEmpty() || sylLens.isEmpty()) return InitialsMatch.NONE
        var qpos = 0
        var off = 0
        for (i in sylLens.indices) {
            if (i > 0 && off < pinyin.length && pinyin[off] == ' ') off++
            val len = sylLens[i].code
            if (len == 0 || off + len > pinyin.length) return InitialsMatch.NONE
            if (qpos == query.length) return if (off > 0) InitialsMatch.PREFIX else InitialsMatch.NONE
            val initialLen = initialLenAt(pinyin, off, len)
            when {
                initialLen > 1 && qpos + initialLen <= query.length &&
                    query.regionMatches(qpos, pinyin, off, initialLen) -> qpos += initialLen
                query[qpos] == pinyin[off] -> qpos++
                else -> return InitialsMatch.NONE
            }
            off += len
        }
        return if (qpos == query.length) InitialsMatch.FULL else InitialsMatch.NONE
    }

    enum class MixedMatch { NONE, PARTIAL, FULL }

    fun matchMixed(pinyin: String, sylLens: String, query: String): MixedMatch {
        fun rec(idx: Int, off: Int, qpos: Int): MixedMatch {
            if (qpos == query.length) {
                if (idx == sylLens.length) return MixedMatch.FULL
                return if (idx > 0) MixedMatch.PARTIAL else MixedMatch.NONE
            }
            if (idx == sylLens.length) return MixedMatch.NONE
            var o = off
            if (idx > 0 && o < pinyin.length && pinyin[o] == ' ') o++
            val len = sylLens[idx].code
            val initialLen = initialLenAt(pinyin, o, len)
            if (qpos + len <= query.length && query.regionMatches(qpos, pinyin, o, len)) {
                val r = rec(idx + 1, o + len, qpos + len)
                if (r != MixedMatch.NONE) return r
            }
            if (qpos + initialLen <= query.length && query.regionMatches(qpos, pinyin, o, initialLen)) {
                val r = rec(idx + 1, o + len, qpos + initialLen)
                if (r != MixedMatch.NONE) return r
            }
            if (initialLen > 1 && qpos < query.length && query[qpos] == pinyin[o]) {
                val r = rec(idx + 1, o + len, qpos + 1)
                if (r != MixedMatch.NONE) return r
            }
            val rest = query.length - qpos
            if (idx > 0 && rest < len && pinyin.regionMatches(o, query, qpos, rest)) return MixedMatch.PARTIAL
            return MixedMatch.NONE
        }
        return rec(0, 0, 0)
    }

    fun min(a: Int, b: Int): Int = kotlin.math.min(a, b)
}
