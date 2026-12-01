package com.mandarin2cantonese.ime.core

/**
 * 输入引擎：四种模式共用同一个 SQLite 词库。
 * 普通话/粤语的差异与 Windows 版一致：同一拼音下按词库来源调整候选顺序。
 */
class InputEngine(private val dictionary: DictionaryRepository) {

    var mode: InputMode = InputMode.QWERTY_FULL
    var languageMode: LanguageMode = LanguageMode.MANDARIN
    var maxCandidates: Int = 30

    fun update(raw: String): InputState {
        if (raw.isEmpty()) return InputState()
        return when (mode) {
            InputMode.QWERTY_FULL -> {
                val pure = raw.filter { it.isAsciiLetter() }.lowercase()
                if (pure.isEmpty()) InputState(raw) else InputState(raw, pure, dictionary.getCandidates(pure, languageMode.value, pure, maxCandidates))
            }
            InputMode.QWERTY_SHUANG -> {
                val decoded = ShuangpinDecoder.decode(raw)
                if (decoded.isEmpty()) InputState(raw) else InputState(raw, decoded, dictionary.getCandidates(decoded, languageMode.value, decoded, maxCandidates))
            }
            InputMode.NINE_GRID_FULL -> {
                val digits = raw.filter { it.isDigit() }
                if (digits.isEmpty()) InputState(raw) else {
                    val codes = dictionary.resolveT9(digits)
                    val result = LinkedHashMap<String, Candidate>()
                    for (code in codes) {
                        for (candidate in dictionary.getCandidates(code, languageMode.value, code, maxCandidates)) {
                            result.putIfAbsent(candidate.text, candidate)
                        }
                    }
                    val ranked = result.values.sortedWith(
                        compareByDescending<Candidate> { it.weight }
                            .thenByDescending { it.code == digits }
                            .thenBy { it.code.length }
                    ).take(maxCandidates)
                    InputState(raw, digits, ranked)
                }
            }
            InputMode.STROKE -> {
                val code = raw.filter { it in '1'..'5' }
                InputState(raw, code, dictionary.queryStroke(code, maxCandidates))
            }
        }
    }

    /** 选词后剩余的组合串，规则与 Windows CommitCandidate 一致。 */
    fun remainingAfterCommit(raw: String, state: InputState, candidate: Candidate): String {
        if (mode == InputMode.STROKE) {
            var remaining = raw
            repeat(candidate.code.length) {
                val index = remaining.indexOfFirst { it in '1'..'5' }
                if (index >= 0) remaining = remaining.removeRange(index, index + 1)
            }
            return remaining
        }
        if (mode == InputMode.NINE_GRID_FULL) {
            var remaining = raw
            repeat(minOf(candidate.code.length, state.decoded.length)) {
                val index = remaining.indexOfFirst { it.isDigit() }
                if (index >= 0) remaining = remaining.removeRange(index, index + 1)
            }
            return remaining
        }
        val decodedConsume = when {
            candidate.consumeInputLen > 0 -> candidate.consumeInputLen
            candidate.viaInitials -> state.decoded.length
            else -> commonPrefixLength(candidate.code, state.decoded)
        }
        return if (mode == InputMode.QWERTY_SHUANG) {
            ShuangpinDecoder.consumeKeys(raw, ShuangpinDecoder.rawKeysForDecodedLen(raw, decodedConsume))
        } else {
            var remaining = raw
            var consumed = 0
            val limit = if (candidate.viaInitials) Int.MAX_VALUE else decodedConsume
            val builder = StringBuilder()
            for (c in raw) {
                if (c.isAsciiLetter() && consumed < limit) { consumed++; continue }
                builder.append(c)
            }
            remaining = builder.toString()
            remaining
        }
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return i
    }
}
