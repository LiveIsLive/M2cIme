package com.mandarin2cantonese.ime.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * 词库访问层。Windows 版与 Android 版共用同一份词条数据：
 * tools/import_dictionaries.py 把 Windows 的 SQLite 词库和笔画码表编译成
 * assets/m2c_dict.db，首次启动时复制到应用私有目录，用户词与置顶记录也写在此库。
 * 查询算法与 Windows Dictionary.cpp 的 QueryOnce/GetCandidates 一一对应。
 */
class DictionaryRepository(private val context: Context) {

    companion object {
        private const val ASSET_NAME = "m2c_dict.db"
        private const val DB_VERSION_KEY = "dict_version"
        private const val PREF_NAME = "m2c_dict_prefs"
        private const val USER_LIBRARY = "用户自定义词库"
        private val T9_MAP = mapOf(
            'a' to '2', 'b' to '2', 'c' to '2',
            'd' to '3', 'e' to '3', 'f' to '3',
            'g' to '4', 'h' to '4', 'i' to '4',
            'j' to '5', 'k' to '5', 'l' to '5',
            'm' to '6', 'n' to '6', 'o' to '6',
            'p' to '7', 'q' to '7', 'r' to '7', 's' to '7',
            't' to '8', 'u' to '8', 'v' to '8',
            'w' to '9', 'x' to '9', 'y' to '9', 'z' to '9'
        )
    }

    private val dbFile = File(context.filesDir, ASSET_NAME)
    val db: SQLiteDatabase

    private val entries = ArrayList<DictEntry>()
    private val entriesByFirstLetter = HashMap<Char, ArrayList<DictEntry>>()
    private val strokeByFirstDigit = HashMap<Char, ArrayList<Pair<String, String>>>() // code -> char
    private val userEntryIds = HashSet<Long>()
    private var userLibraryId: Long = 0

    init {
        copyAssetIfNeeded()
        db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        migrateColumns()
        loadEntries()
        loadStroke()
    }

    private fun copyAssetIfNeeded() {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val installed = prefs.getInt(DB_VERSION_KEY, -1)
        val assetVersion = context.assets.open("dict_version.txt").use {
            it.readBytes().toString(Charsets.UTF_8).trim().toIntOrNull() ?: 1
        }
        if (installed == assetVersion && dbFile.exists()) return
        context.assets.open(ASSET_NAME).use { input ->
            FileOutputStream(dbFile).use { output -> input.copyTo(output) }
        }
        prefs.edit().putInt(DB_VERSION_KEY, assetVersion).apply()
    }

    private fun migrateColumns() {
        if (!columnExists("entries", "pin_modes")) db.execSQL("ALTER TABLE entries ADD COLUMN pin_modes INTEGER NOT NULL DEFAULT 0")
        if (!columnExists("entries", "word_trad")) db.execSQL("ALTER TABLE entries ADD COLUMN word_trad TEXT NOT NULL DEFAULT ''")
        if (!columnExists("entries", "library_id")) db.execSQL("ALTER TABLE entries ADD COLUMN library_id INTEGER")
        ensureT9Index()
    }

    private fun ensureT9Index() {
        if (tableExists("t9_index")) {
            db.rawQuery("SELECT 1 FROM t9_index LIMIT 1", null).use { if (it.moveToNext()) return }
        }
        db.execSQL("DROP TABLE IF EXISTS t9_index")
        db.execSQL("CREATE TABLE t9_index (digits TEXT NOT NULL, code TEXT NOT NULL)")
        val seen = HashSet<String>()
        val rows = ArrayList<Pair<String, String>>()
        db.rawQuery("SELECT DISTINCT pinyin FROM entries WHERE pinyin <> ''", null).use { c ->
            while (c.moveToNext()) {
                val code = c.getString(0) ?: continue
                val digits = buildString(code.length) {
                    for (ch in code) if (ch.isLetter()) append(T9_MAP[ch.lowercaseChar()] ?: continue)
                }
                if (digits.isEmpty()) continue
                val key = "$digits\u0000$code"
                if (seen.add(key)) rows += digits to code
            }
        }
        db.beginTransaction()
        try {
            val stmt = db.compileStatement("INSERT INTO t9_index(digits, code) VALUES(?,?)")
            for ((digits, code) in rows) {
                stmt.clearBindings()
                stmt.bindString(1, digits)
                stmt.bindString(2, code)
                stmt.executeInsert()
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS t9_index_digits_idx ON t9_index(digits)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun columnExists(table: String, column: String): Boolean {
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val index = c.getColumnIndex("name")
            while (c.moveToNext()) if (c.getString(index) == column) return true
        }
        return false
    }

    private fun loadEntries() {
        entries.clear()
        entriesByFirstLetter.clear()
        userEntryIds.clear()
        db.rawQuery("SELECT id FROM libraries WHERE name = ? ORDER BY id LIMIT 1", arrayOf(USER_LIBRARY)).use { c ->
            userLibraryId = if (c.moveToNext()) c.getLong(0) else 0L
        }
        try {
            db.rawQuery(
                "SELECT e.id, e.word, e.word_trad, e.pinyin, e.initials, e.syl_lens, e.weight, e.source," +
                    " e.nasal_only, e.valid_pinyin, COALESCE(e.pin_modes,0)," +
                    " COALESCE(l.sort_order,0), COALESCE(l.type,e.source), COALESCE(e.library_id,0)" +
                    " FROM entries e LEFT JOIN libraries l ON e.library_id = l.id ORDER BY e.id",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val source = if (c.getInt(12) == 1) 1 else 0
                    val pinyin = c.getString(3)
                    val entry = DictEntry(
                        id = c.getLong(0),
                        word = c.getString(1),
                        wordTrad = c.getString(2) ?: "",
                        pinyin = pinyin,
                        initials = c.getString(4),
                        sylLens = String(c.getBlob(5) ?: ByteArray(0), Charsets.ISO_8859_1),
                        weight = c.getInt(6),
                        source = source,
                        pinModes = c.getInt(10),
                        libPriority = c.getInt(11),
                        nasalOnly = c.getInt(8) != 0,
                        // 旧词库的 valid_pinyin 由早期正向最大匹配算出，
                        // 会把 yinguo / bani 等误判为 0；用当前切分器补算。
                        validPinyin = c.getInt(9) != 0 || DictionaryAlgorithms.isValidPinyinSequence(pinyin)
                    )
                    if (entry.word.isEmpty() || entry.pinyin.isEmpty()) continue
                    if (userLibraryId != 0L && c.getLong(13) == userLibraryId) userEntryIds += entry.id
                    entries += entry
                    entry.pinyin[0].let { entriesByFirstLetter.getOrPut(it) { ArrayList() }.add(entry) }
                }
            }
        } catch (_: Exception) {
            // 旧版词库缺少 word_trad 时退回简单列集。
            db.rawQuery(
                "SELECT id, word, pinyin, initials, syl_lens, weight, source, nasal_only, valid_pinyin, COALESCE(pin_modes,0) FROM entries ORDER BY id",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val pinyin = c.getString(2)
                    val entry = DictEntry(
                        id = c.getLong(0), word = c.getString(1), wordTrad = c.getString(1),
                        pinyin = pinyin, initials = c.getString(3),
                        sylLens = String(c.getBlob(4) ?: ByteArray(0), Charsets.ISO_8859_1),
                        weight = c.getInt(5), source = c.getInt(6), pinModes = c.getInt(9),
                        nasalOnly = c.getInt(7) != 0,
                        validPinyin = c.getInt(8) != 0 || DictionaryAlgorithms.isValidPinyinSequence(pinyin)
                    )
                    entries += entry
                    entry.pinyin[0].let { entriesByFirstLetter.getOrPut(it) { ArrayList() }.add(entry) }
                }
            }
        }
    }

    private fun loadStroke() {
        strokeByFirstDigit.clear()
        if (!tableExists("stroke_char")) return
        db.rawQuery("SELECT code, ch, weight FROM stroke_char ORDER BY weight DESC, LENGTH(code), code", null).use { c ->
            while (c.moveToNext()) {
                val code = c.getString(0)
                if (code.isEmpty()) continue
                val pair = code to c.getString(1)
                strokeByFirstDigit.getOrPut(code[0]) { ArrayList() }.add(pair)
            }
        }
    }

    private fun tableExists(name: String): Boolean {
        db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { return it.moveToNext() }
    }

    // ===== 拼音查询：移植 QueryOnce / GetCandidates =====

    fun getCandidates(pinyin: String, languageMode: Int, initialsQuery: String = pinyin, limit: Int = 60): List<Candidate> {
        val query = pinyin.lowercase()
        if (query.isEmpty()) return emptyList()
        val initialQuery = initialsQuery.lowercase().ifEmpty { query }
        var result = queryOnce(query, languageMode, initialQuery)
        if (DictionaryAlgorithms.countInputInitials(initialQuery) < 2) return toCandidates(result, limit)

        val hasWordGroup = result.any { it.entry.word.length >= 2 }
        if (hasWordGroup) {
            if (!DictionaryAlgorithms.isValidPinyinSequence(initialQuery)) {
                val seen = HashSet<Pair<String, Int>>()
                result.forEach { seen += it.entry.word to it.entry.source }
                val first = initialQuery.take(1)
                for (e in queryOnce(first, languageMode, first)) {
                    if (e.entry.word.length != 1) continue
                    if (!seen.add(e.entry.word to e.entry.source)) continue
                    result += e
                }
            }
            return toCandidates(result, limit)
        }

        val input = initialQuery
        val all = ArrayList<MatchedEntry>()
        val candidates = entries.filter { it.pinyin[0] == input[0] || it.initials.startsWith(input.take(1)) }
        for (entry in candidates) {
            val covered = DictionaryAlgorithms.ruleConsume(entry, input)
            if (covered == 0) continue
            if (entry.word.length >= 2 && covered < 2) continue
            all += MatchedEntry(entry).apply {
                viaInitials = true
                fullWordMatch = true
                matchedLen = covered
                consumeInputLen = covered
            }
        }
        val inputInitials = DictionaryAlgorithms.countInputInitials(if (initialQuery.isEmpty()) query else initialQuery)
        val modeBit = if (languageMode == 1) 2 else 1
        all.sortWith(
            compareByDescending<MatchedEntry> { it.entry.word.length }
                .thenByDescending { (it.entry.pinModes and modeBit) != 0 && it.entry.word.length <= inputInitials }
                .thenByDescending { it.matchedLen }
                .thenByDescending { DictionaryAlgorithms.sourceTier(it.entry.source, languageMode) }
                .thenBy { if (it.entry.source == 0) it.entry.libPriority else 0 }
                .thenByDescending { it.entry.weight }
        )
        val seen = HashSet<Pair<String, Int>>()
        result = all.filter { seen.add(it.entry.word to it.entry.source) }.toMutableList()
        return toCandidates(result, limit)
    }

    private fun queryOnce(pinyin: String, mode: Int, initialsQuery: String): MutableList<MatchedEntry> {
        val result = ArrayList<MatchedEntry>()
        if (pinyin.isEmpty()) return result
        val plen = pinyin.length
        val qlen = initialsQuery.length
        val pool = entriesByFirstLetter[pinyin[0]].orEmpty() + entriesByFirstLetter[initialsQuery[0]].orEmpty().filter { it !in entriesByFirstLetter[pinyin[0]].orEmpty() }
        for (e in pool) {
            val entryCompact = DictionaryAlgorithms.compactPinyin(e.pinyin)
            val queryCompact = DictionaryAlgorithms.compactPinyin(pinyin)
            val elen = entryCompact.length
            val plenC = queryCompact.length
            val pinyinMatch = if (elen >= plenC) entryCompact.startsWith(queryCompact) else queryCompact.startsWith(entryCompact)
            if (pinyinMatch && elen < plenC && e.nasalOnly) continue

            var initialsFull = false
            var initialsPrefix = false
            if (!pinyinMatch && qlen > 0) {
                if (e.sylLens.isNotEmpty()) {
                    when (DictionaryAlgorithms.matchInitials(e.pinyin, e.sylLens, initialsQuery)) {
                        DictionaryAlgorithms.InitialsMatch.FULL -> initialsFull = true
                        DictionaryAlgorithms.InitialsMatch.PREFIX -> initialsPrefix = true
                        else -> Unit
                    }
                } else if (e.initials.length >= qlen && e.initials.startsWith(initialsQuery)) {
                    initialsFull = e.initials.length == qlen
                    initialsPrefix = !initialsFull
                }
            }
            val initialsMatch = initialsFull || initialsPrefix

            var mixedFull = false
            var mixedPartial = false
            if (plen >= 2 && e.sylLens.length >= 2 && e.pinyin[0] == pinyin[0]) {
                when (DictionaryAlgorithms.matchMixed(e.pinyin, e.sylLens, initialsQuery)) {
                    DictionaryAlgorithms.MixedMatch.FULL -> mixedFull = true
                    DictionaryAlgorithms.MixedMatch.PARTIAL -> mixedPartial = true
                    else -> Unit
                }
            }
            if (!pinyinMatch && !initialsMatch && !mixedFull && !mixedPartial) continue

            val rank = when {
                pinyinMatch -> when {
                    elen == plenC -> if (e.validPinyin) 0 else 5
                    e.nasalOnly || !e.validPinyin -> 5
                    mixedFull || DictionaryAlgorithms.coveredSyllableCount(e.sylLens, plenC) >= 2 -> 1
                    e.word.length == 1 -> 2
                    else -> 3
                }
                initialsFull || mixedFull -> 1
                initialsPrefix -> 4
                else -> 3
            }
            val matchedLen = when {
                mixedFull -> plenC
                pinyinMatch -> DictionaryAlgorithms.min(plenC, elen)
                initialsFull -> DictionaryAlgorithms.ruleConsume(e, initialsQuery)
                else -> 0
            }
            result += MatchedEntry(e).apply {
                viaInitials = initialsMatch || mixedFull || mixedPartial
                fullWordMatch = mixedFull || initialsFull || (pinyinMatch && elen <= plenC)
                matchRank = rank
                this.matchedLen = matchedLen
            }
        }

        val inputInitials = DictionaryAlgorithms.countInputInitials(initialsQuery.ifEmpty { pinyin })
        val modeBit = if (mode == 1) 2 else 1
        result.sortWith(
            compareByDescending<MatchedEntry> { it.entry.word.length }
                .thenByDescending { (it.entry.pinModes and modeBit) != 0 && it.entry.word.length <= inputInitials }
                .thenBy { it.matchRank }
                .thenByDescending { it.matchedLen }
                .thenByDescending { DictionaryAlgorithms.sourceTier(it.entry.source, mode) }
                .thenBy { if (it.entry.source == 0) it.entry.libPriority else 0 }
                .thenByDescending { it.entry.weight }
                .thenBy { it.entry.pinyin.length }
        )
        return if (inputInitials < 2) {
            result.filter { it.entry.word.length <= inputInitials }.toMutableList()
        } else {
            result.filter { it.fullWordMatch || DictionaryAlgorithms.compactPinyin(it.entry.pinyin).length <= plenC || it.entry.word.length <= inputInitials }.toMutableList()
        }
    }

    private fun toCandidates(result: Collection<MatchedEntry>, limit: Int): List<Candidate> =
        result.take(limit).map { m ->
            Candidate(
                text = m.entry.word,
                code = m.entry.pinyin,
                weight = m.entry.weight,
                source = Candidate.Source.PINYIN,
                id = m.entry.id,
                wordTraditional = m.entry.wordTrad,
                matchRank = m.matchRank,
                matchedLen = m.matchedLen,
                viaInitials = m.viaInitials,
                fullWordMatch = m.fullWordMatch,
                consumeInputLen = m.consumeInputLen,
                isUser = m.entry.id in userEntryIds
            )
        }

    // ===== 笔画查询：与拼音共用同一个数据库 =====

    fun queryStroke(code: String, limit: Int = 60): List<Candidate> {
        if (code.isEmpty()) return emptyList()
        val matched = ArrayList<Pair<String, String>>()
        matched += strokeByFirstDigit[code[0]].orEmpty().filter { it.first == code }
        if (matched.size < limit) {
            matched += strokeByFirstDigit[code[0]].orEmpty().filter { it.first.startsWith(code) && it.first != code }
        }
        val seen = HashSet<String>()
        return matched.filter { seen.add(it.second) }.take(limit).mapIndexed { index, pair ->
            Candidate(
                text = pair.second,
                code = pair.first,
                weight = matched.size - index,
                source = Candidate.Source.STROKE,
                stroke = true
            )
        }
    }

    /** 九宫格数字串 -> 可能的全拼编码（导入时预建索引）。 */
    fun resolveT9(digits: String, maxCodes: Int = 60): List<String> {
        if (digits.isEmpty()) return emptyList()
        val codes = LinkedHashSet<String>()
        db.rawQuery(
            "SELECT DISTINCT code FROM t9_index WHERE digits = ? ORDER BY LENGTH(code), code LIMIT ?",
            arrayOf(digits, maxCodes.toString())
        ).use { c -> while (c.moveToNext()) codes += c.getString(0) }
        if (codes.isEmpty()) {
            db.rawQuery(
                "SELECT DISTINCT code FROM t9_index WHERE digits LIKE ? ESCAPE '\\' ORDER BY LENGTH(digits), LENGTH(code), code LIMIT ?",
                arrayOf(escapeLike(digits) + "%", maxCodes.toString())
            ).use { c -> while (c.moveToNext()) codes += c.getString(0) }
        }
        return codes.toList()
    }

    fun allPinyinSyllables(): List<String> = entries.map { it.pinyin }.distinct().sorted()

    // ===== 用户词与单次选词学习 =====

    fun addUserWord(word: String, pinyin: String): Boolean {
        val compact = DictionaryAlgorithms.compactPinyin(pinyin)
        if (entries.any { DictionaryAlgorithms.compactPinyin(it.pinyin) == compact && it.word == word }) return false
        if (userLibraryId == 0L) {
            val maxOrder = db.rawQuery("SELECT COALESCE(MAX(sort_order),0) FROM libraries WHERE type=0", null).use { c ->
                if (c.moveToNext()) c.getInt(0) else 0
            }
            db.execSQL("INSERT INTO libraries(name,type,sort_order) VALUES(?,0,?)", arrayOf(USER_LIBRARY, (maxOrder + 1).toString()))
            db.rawQuery("SELECT id FROM libraries WHERE name=? ORDER BY id DESC LIMIT 1", arrayOf(USER_LIBRARY)).use { c ->
                if (c.moveToNext()) userLibraryId = c.getLong(0)
            }
        }
        val syllables = PinyinSegmenter.segment(pinyin)
        val initials = syllables.joinToString("") { DictionaryAlgorithms.initialOfSyllable(it) }
        val sylLens = ByteArray(syllables.size) { syllables[it].length.toByte() }
        val pinyinToStore = if (syllables.size > 1) DictionaryAlgorithms.joinSyllablesSpaced(syllables) else pinyin
        val nasal = DictionaryAlgorithms.isNasalOnlyPinyin(pinyin)
        val valid = DictionaryAlgorithms.isValidPinyinSequence(pinyin)
        db.execSQL(
            "INSERT INTO entries(word,word_trad,pinyin,initials,syl_lens,weight,source,nasal_only,valid_pinyin,library_id,pin_modes)" +
                " VALUES(?,?,?,?,?,1000000,0,?,?,?,0)",
            arrayOf(word, word, pinyinToStore, initials, sylLens, if (nasal) 1 else 0, if (valid) 1 else 0, userLibraryId.toString())
        )
        loadEntries()
        return true
    }

    fun promoteSingleChoice(entryId: Long, queryPinyin: String, languageMode: Int) {
        val bit = if (languageMode == 1) 2 else 1
        val compact = DictionaryAlgorithms.compactPinyin(queryPinyin)
        db.execSQL("UPDATE entries SET pin_modes = pin_modes & ? WHERE REPLACE(pinyin,' ','') = ?", arrayOf((bit.inv()).toString(), compact))
        val maxWeight = db.rawQuery("SELECT COALESCE(MAX(weight),0) FROM entries", null).use { c ->
            if (c.moveToNext()) c.getInt(0) else 0
        }
        db.execSQL(
            "UPDATE entries SET pin_modes = pin_modes | ?, weight = ? WHERE id = ?",
            arrayOf(bit.toString(), max(maxWeight + 1, 1000001).toString(), entryId.toString())
        )
        loadEntries()
    }

    fun deleteUserWord(id: Long) {
        db.execSQL("DELETE FROM entries WHERE id=? AND library_id=?", arrayOf(id.toString(), userLibraryId.toString()))
        loadEntries()
    }

    fun entryCount(): Int = entries.size

    private fun escapeLike(value: String): String = value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
