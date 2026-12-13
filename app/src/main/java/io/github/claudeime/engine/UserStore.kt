package io.github.claudeime.engine

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.TreeMap
import java.util.concurrent.Executors

data class Learned(val reading: String, val surface: String, var lid: Int, var rid: Int, var count: Int, var last: Long)
data class Bigram(val prev: String, val next: String, val reading: String, var count: Int, var last: Long)
data class ClipItem(val id: Long, val text: String, var pinned: Boolean, val time: Long)

/** What the converter needs from the learning store (lets the engine run without Android SQLite in tests). */
interface LearnSource {
    fun learnedFor(reading: String): List<Learned>
    fun learnedWithPrefix(prefix: String, limit: Int): List<Learned>
    fun userWords(reading: String): List<String>
    fun userWordsWithPrefix(prefix: String, limit: Int): List<Pair<String, String>>
    fun nextWords(prev: String, limit: Int): List<Bigram>
    fun learn(reading: String, surface: String, lid: Int, rid: Int)
    fun learnBigram(prev: String, next: String, reading: String)
}

/**
 * Everything the keyboard learns lives here, on the device only:
 * conversion history (学習変換), next-word bigrams (予測), the user dictionary,
 * learned English words and the clipboard history.
 */
class UserStore private constructor(ctx: Context) :
    SQLiteOpenHelper(ctx.applicationContext, "claudeime.db", null, 1), LearnSource {

    companion object {
        @Volatile private var inst: UserStore? = null
        fun get(ctx: Context): UserStore = inst ?: synchronized(this) { inst ?: UserStore(ctx).also { inst = it } }

        private fun isDigitChar(c: Char) = c in '0'..'9' || c in '０'..'９'

        /**
         * True for anything that looks like a code, PIN, card or phone number: such text is never learned,
         * predicted or kept in the clipboard history. (Numbers are not worth learning anyway.)
         */
        fun isSensitive(s: String): Boolean {
            val t = s.trim()
            if (t.isEmpty()) return false
            val digits = t.count { isDigitChar(it) }
            if (digits >= 4) return true                                                   // OTPs, PINs, card / phone numbers
            if (digits > 0 && t.all { isDigitChar(it) || it in " -‐－ 　.," }) return true  // short numbers (CVV …)
            // mixed letter+digit tokens such as "A7K9Q2" (recovery / verification codes)
            if (digits >= 2 && t.length in 5..40 && t.all { (it.code < 128 && it.isLetterOrDigit()) || it == '-' } &&
                t.any { it in 'a'..'z' || it in 'A'..'Z' }) return true
            // password-shaped: one ASCII token mixing at least three of lower / upper / digit / symbol ("Passw0rd!", "aB3$xyz")
            val core = t.trimEnd('.', '!', '?', ',')
            if (core.length in 6..64 && core.all { it.code in 33..126 }) {
                val classes = listOf(core.any { it.isLowerCase() }, core.any { it.isUpperCase() }, core.any { it.isDigit() },
                    core.any { !it.isLetterOrDigit() }).count { it }
                if (classes >= 3) return true
            }
            return false
        }

        private val codeWords = Regex("(?i)(認証|確認|検証|ワンタイム|セキュリティ|暗証|パスコード|パスワード|verification|one[- ]?time|passcode|password|security code|\\bOTP\\b|\\bPIN\\b|\\bcode\\b|コード|验证码|驗證碼|인증)")

        /** Clipboard text that must not be stored in the history (codes, or messages that carry one). */
        fun isSensitiveClip(s: String): Boolean {
            val t = s.trim()
            if (isSensitive(t) && t.length <= 40) return true
            return codeWords.containsMatchIn(t) && t.count { isDigitChar(it) } >= 4
        }
    }

    private val io = Executors.newSingleThreadExecutor()
    private val lock = Any()

    // reading -> learned candidates (TreeMap for prefix scans)
    private val learned = TreeMap<String, MutableList<Learned>>()
    private val bigrams = HashMap<String, MutableList<Bigram>>()
    private val userDict = TreeMap<String, MutableList<String>>()
    val enWords = java.util.concurrent.ConcurrentHashMap<String, Int>()
    @Volatile var loaded = false
        private set

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE learn(reading TEXT, surface TEXT, lid INT, rid INT, count INT, last INT, PRIMARY KEY(reading, surface))")
        db.execSQL("CREATE TABLE bigram(prev TEXT, next TEXT, reading TEXT, count INT, last INT, PRIMARY KEY(prev, next))")
        db.execSQL("CREATE TABLE userdict(reading TEXT, surface TEXT, PRIMARY KEY(reading, surface))")
        db.execSQL("CREATE TABLE enword(word TEXT PRIMARY KEY, count INT, last INT)")
        db.execSQL("CREATE TABLE clip(id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT, pinned INT, time INT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun loadAsync(done: (() -> Unit)? = null) {
        io.execute {
            try {
                val db = readableDatabase
                synchronized(lock) {
                    learned.clear(); bigrams.clear(); userDict.clear(); enWords.clear()
                    db.rawQuery("SELECT reading, surface, lid, rid, count, last FROM learn", null).use { c ->
                        while (c.moveToNext()) {
                            val l = Learned(c.getString(0), c.getString(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getLong(5))
                            learned.getOrPut(l.reading) { ArrayList(2) }.add(l)
                        }
                    }
                    db.rawQuery("SELECT prev, next, reading, count, last FROM bigram", null).use { c ->
                        while (c.moveToNext()) {
                            val b = Bigram(c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getLong(4))
                            bigrams.getOrPut(b.prev) { ArrayList(2) }.add(b)
                        }
                    }
                    db.rawQuery("SELECT reading, surface FROM userdict", null).use { c ->
                        while (c.moveToNext()) userDict.getOrPut(c.getString(0)) { ArrayList(1) }.add(c.getString(1))
                    }
                    db.rawQuery("SELECT word, count FROM enword", null).use { c ->
                        while (c.moveToNext()) enWords[c.getString(0)] = c.getInt(1)
                    }
                }
                purgeSensitive()
                loaded = true
            } catch (_: Exception) {
            }
            done?.invoke()
        }
    }

    // ---------------- learning conversion ----------------
    override fun learnedFor(reading: String): List<Learned> = synchronized(lock) {
        learned[reading]?.sortedByDescending { it.last }?.toList() ?: emptyList()
    }

    override fun learnedWithPrefix(prefix: String, limit: Int): List<Learned> = synchronized(lock) {
        val out = ArrayList<Learned>()
        val sub = learned.subMap(prefix, true, prefix + '￿', false)
        for (list in sub.values) out.addAll(list)
        out.sortByDescending { it.last + it.count * 3_600_000L }
        out.take(limit)
    }

    /** Removes codes / numbers that older versions learned. */
    private fun purgeSensitive() {
        val badLearn = ArrayList<Pair<String, String>>()
        val badBigram = ArrayList<Pair<String, String>>()
        val badEn = ArrayList<String>()
        val badClip = ArrayList<Long>()
        synchronized(lock) {
            for ((r, list) in learned) for (l in list) if (isSensitive(l.surface) || isSensitive(stripPrefix(r))) badLearn.add(r to l.surface)
            for ((r, s) in badLearn) { learned[r]?.removeAll { it.surface == s }; if (learned[r]?.isEmpty() == true) learned.remove(r) }
            for ((p, list) in bigrams) for (b in list) if (isSensitive(p) || isSensitive(b.next)) badBigram.add(p to b.next)
            for ((p, n) in badBigram) { bigrams[p]?.removeAll { it.next == n }; if (bigrams[p]?.isEmpty() == true) bigrams.remove(p) }
            for (w in enWords.keys) if (isSensitive(w)) badEn.add(w)
            for (w in badEn) enWords.remove(w)
        }
        val db = writableDatabase
        db.rawQuery("SELECT id, text FROM clip", null).use { c -> while (c.moveToNext()) if (isSensitiveClip(c.getString(1))) badClip.add(c.getLong(0)) }
        if (badLearn.isEmpty() && badBigram.isEmpty() && badEn.isEmpty() && badClip.isEmpty()) return
        db.beginTransaction()
        try {
            for ((r, s) in badLearn) db.delete("learn", "reading=? AND surface=?", arrayOf(r, s))
            for ((p, n) in badBigram) db.delete("bigram", "prev=? AND next=?", arrayOf(p, n))
            for (w in badEn) db.delete("enword", "word=?", arrayOf(w))
            for (id in badClip) db.delete("clip", "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun stripPrefix(r: String) = r.substringAfter(':')

    override fun learn(reading: String, surface: String, lid: Int, rid: Int) {
        if (reading.isEmpty() || surface.isEmpty() || reading.length > 40) return
        if (isSensitive(surface) || isSensitive(stripPrefix(reading))) return
        val now = System.currentTimeMillis()
        val l: Learned
        synchronized(lock) {
            val list = learned.getOrPut(reading) { ArrayList(2) }
            val ex = list.find { it.surface == surface }
            if (ex != null) { ex.count++; ex.last = now; ex.lid = lid; ex.rid = rid; l = ex.copy() }
            else { l = Learned(reading, surface, lid, rid, 1, now); list.add(l) }
        }
        io.execute {
            writableDatabase.insertWithOnConflict("learn", null, ContentValues().apply {
                put("reading", l.reading); put("surface", l.surface); put("lid", l.lid); put("rid", l.rid)
                put("count", l.count); put("last", l.last)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun forget(reading: String, surface: String) {
        synchronized(lock) { learned[reading]?.removeAll { it.surface == surface } }
        io.execute { writableDatabase.delete("learn", "reading=? AND surface=?", arrayOf(reading, surface)) }
    }

    override fun learnBigram(prev: String, next: String, reading: String) {
        if (prev.isEmpty() || next.isEmpty() || prev.length > 30 || next.length > 30) return
        if (isSensitive(prev) || isSensitive(next)) return
        val now = System.currentTimeMillis()
        val b: Bigram
        synchronized(lock) {
            val list = bigrams.getOrPut(prev) { ArrayList(2) }
            val ex = list.find { it.next == next }
            if (ex != null) { ex.count++; ex.last = now; b = ex.copy() } else { b = Bigram(prev, next, reading, 1, now); list.add(b) }
        }
        io.execute {
            writableDatabase.insertWithOnConflict("bigram", null, ContentValues().apply {
                put("prev", b.prev); put("next", b.next); put("reading", b.reading); put("count", b.count); put("last", b.last)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    override fun nextWords(prev: String, limit: Int): List<Bigram> = synchronized(lock) {
        (bigrams[prev] ?: return emptyList()).sortedByDescending { it.count * 10_000_000L + it.last / 1000 }.take(limit)
    }

    fun clearLearning() {
        synchronized(lock) { learned.clear(); bigrams.clear(); enWords.clear() }
        io.execute {
            writableDatabase.delete("learn", null, null)
            writableDatabase.delete("bigram", null, null)
            writableDatabase.delete("enword", null, null)
        }
    }

    // ---------------- user dictionary ----------------
    override fun userWords(reading: String): List<String> = synchronized(lock) { userDict[reading]?.toList() ?: emptyList() }

    override fun userWordsWithPrefix(prefix: String, limit: Int): List<Pair<String, String>> = synchronized(lock) {
        val out = ArrayList<Pair<String, String>>()
        for ((r, list) in userDict.subMap(prefix, true, prefix + '￿', false)) {
            for (s in list) { out.add(r to s); if (out.size >= limit) return out }
        }
        out
    }

    fun allUserWords(): List<Pair<String, String>> = synchronized(lock) {
        userDict.flatMap { (r, l) -> l.map { r to it } }
    }

    fun hasUserReading(reading: String) = synchronized(lock) { userDict.containsKey(reading) }

    fun addUserWord(reading: String, surface: String) {
        synchronized(lock) {
            val l = userDict.getOrPut(reading) { ArrayList(1) }
            if (surface !in l) l.add(surface)
        }
        io.execute {
            writableDatabase.insertWithOnConflict("userdict", null, ContentValues().apply {
                put("reading", reading); put("surface", surface)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun removeUserWord(reading: String, surface: String) {
        synchronized(lock) {
            userDict[reading]?.remove(surface)
            if (userDict[reading]?.isEmpty() == true) userDict.remove(reading)
        }
        io.execute { writableDatabase.delete("userdict", "reading=? AND surface=?", arrayOf(reading, surface)) }
    }

    // ---------------- English ----------------
    fun learnEnglish(word: String) {
        if (word.length < 2 || word.length > 30 || isSensitive(word)) return
        val c: Int
        synchronized(lock) { c = (enWords[word] ?: 0) + 1; enWords[word] = c }
        io.execute {
            writableDatabase.insertWithOnConflict("enword", null, ContentValues().apply {
                put("word", word); put("count", c); put("last", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    // ---------------- clipboard ----------------
    fun addClip(text: String, maxItems: Int = 60) {
        if (text.isBlank() || text.length > 20000 || isSensitiveClip(text)) return
        io.execute {
            val db = writableDatabase
            db.delete("clip", "text=? AND pinned=0", arrayOf(text))
            db.insert("clip", null, ContentValues().apply {
                put("text", text); put("pinned", 0); put("time", System.currentTimeMillis())
            })
            db.execSQL("DELETE FROM clip WHERE pinned=0 AND id NOT IN (SELECT id FROM clip WHERE pinned=0 ORDER BY time DESC LIMIT $maxItems)")
        }
    }

    fun clips(): List<ClipItem> {
        val out = ArrayList<ClipItem>()
        try {
            readableDatabase.rawQuery("SELECT id, text, pinned, time FROM clip ORDER BY pinned DESC, time DESC", null).use { c ->
                while (c.moveToNext()) out.add(ClipItem(c.getLong(0), c.getString(1), c.getInt(2) != 0, c.getLong(3)))
            }
        } catch (_: Exception) {}
        return out
    }

    fun setPinned(id: Long, pinned: Boolean) {
        io.execute { writableDatabase.execSQL("UPDATE clip SET pinned=? WHERE id=?", arrayOf<Any>(if (pinned) 1 else 0, id)) }
    }

    fun deleteClip(id: Long) { io.execute { writableDatabase.delete("clip", "id=?", arrayOf(id.toString())) } }
    fun clearClips() { io.execute { writableDatabase.delete("clip", "pinned=0", null) } }
    fun runOnIo(r: Runnable) = io.execute(r)
}
