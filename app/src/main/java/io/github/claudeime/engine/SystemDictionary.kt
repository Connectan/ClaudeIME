package io.github.claudeime.engine

import android.content.Context
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

private fun mapAsset(ctx: Context, name: String): ByteBuffer {
    val fd = ctx.assets.openFd(name)
    FileInputStream(fd.fileDescriptor).use { fis ->
        return fis.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
    }
}

/** Read-only, memory-mapped Mozc-derived dictionary (see tools/DictBuilder.java for the layout). */
class SystemDictionary(private val buf: ByteBuffer) {
    constructor(ctx: Context) : this(mapAsset(ctx, "sys.dic"))
    val readingCount: Int
    val entryCount: Int
    val maxReadingLen: Int
    private val rOffBase: Int
    private val rLenBase: Int
    private val eStartBase: Int
    private val entryBase: Int
    private val poolBase: Int

    init {
        require(buf.getInt(0) == 0x43494D31) { "bad dictionary" }
        readingCount = buf.getInt(4)
        entryCount = buf.getInt(8)
        maxReadingLen = buf.getInt(16)
        rOffBase = 20
        rLenBase = rOffBase + 4 * readingCount
        eStartBase = rLenBase + 2 * readingCount + (if (readingCount and 1 == 1) 2 else 0)
        entryBase = eStartBase + 4 * (readingCount + 1)
        poolBase = entryBase + 12 * entryCount
    }

    private fun rOff(ri: Int) = buf.getInt(rOffBase + 4 * ri)
    fun readingLen(ri: Int) = buf.getShort(rLenBase + 2 * ri).toInt()
    private fun poolChar(i: Int) = buf.getChar(poolBase + 2 * i)

    fun reading(ri: Int): String {
        val o = rOff(ri); val n = readingLen(ri)
        val ca = CharArray(n) { poolChar(o + it) }
        return String(ca)
    }

    /** Compares reading[ri] with key[start, end). */
    private fun compare(ri: Int, key: CharSequence, start: Int, end: Int): Int {
        val o = rOff(ri); val n = readingLen(ri); val m = end - start
        val l = minOf(n, m)
        for (k in 0 until l) {
            val a = poolChar(o + k); val b = key[start + k]
            if (a != b) return a.compareTo(b)
        }
        return n - m
    }

    fun find(key: CharSequence, start: Int = 0, end: Int = key.length): Int {
        var lo = 0; var hi = readingCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val c = compare(mid, key, start, end)
            if (c == 0) return mid
            if (c < 0) lo = mid + 1 else hi = mid - 1
        }
        return -1
    }

    /** First reading index >= key[start,end). */
    fun lowerBound(key: CharSequence, start: Int = 0, end: Int = key.length): Int {
        var lo = 0; var hi = readingCount
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compare(mid, key, start, end) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun startsWith(ri: Int, key: CharSequence, start: Int = 0, end: Int = key.length): Boolean {
        if (ri >= readingCount) return false
        val n = readingLen(ri); val m = end - start
        if (n < m) return false
        val o = rOff(ri)
        for (k in 0 until m) if (poolChar(o + k) != key[start + k]) return false
        return true
    }

    /** True if some reading starts with key[start,end). */
    fun hasPrefix(key: CharSequence, start: Int, end: Int): Boolean = startsWith(lowerBound(key, start, end), key, start, end)

    fun entryStart(ri: Int) = buf.getInt(eStartBase + 4 * ri)
    fun entryEnd(ri: Int) = buf.getInt(eStartBase + 4 * (ri + 1))

    fun surface(ei: Int, reading: String): String {
        val p = entryBase + 12 * ei
        val so = buf.getInt(p)
        return when (so) {
            -1 -> reading
            -2 -> Kana.toKatakana(reading)
            else -> {
                val n = buf.getShort(p + 4).toInt()
                String(CharArray(n) { poolChar(so + it) })
            }
        }
    }

    fun isKanaSurface(ei: Int) = buf.getInt(entryBase + 12 * ei) == -1
    fun lid(ei: Int) = buf.getShort(entryBase + 12 * ei + 6).toInt()
    fun rid(ei: Int) = buf.getShort(entryBase + 12 * ei + 8).toInt()
    fun cost(ei: Int) = buf.getShort(entryBase + 12 * ei + 10).toInt()
}

class Connector(private val buf: ByteBuffer) {
    constructor(ctx: Context) : this(mapAsset(ctx, "conn.bin"))
    val size = buf.getInt(0)
    fun cost(rid: Int, lid: Int): Int {
        if (rid < 0 || lid < 0 || rid >= size || lid >= size) return 3000
        return buf.getShort(4 + 2 * (rid * size + lid)).toInt()
    }
}

class PosTable(bytes: ByteArray) {
    constructor(ctx: Context) : this(ctx.assets.open("pos.bin").use { it.readBytes() })
    val flags: ByteArray
    val nounId: Int
    val numberId: Int

    init {
        val b = ByteBuffer.wrap(bytes)
        val n = b.getInt()
        nounId = b.getShort().toInt()
        numberId = b.getShort().toInt()
        flags = ByteArray(n)
        b.get(flags)
    }

    private fun f(id: Int) = if (id in flags.indices) flags[id].toInt() else 4
    fun isFunctional(id: Int) = f(id) and 1 != 0
    fun isPrefix(id: Int) = f(id) and 2 != 0
    fun isContent(id: Int) = f(id) and 4 != 0
    fun isNumber(id: Int) = f(id) and 16 != 0
    fun isNoun(id: Int) = f(id) and 32 != 0
    fun isInflected(id: Int) = f(id) and 128 != 0
}
