package io.github.claudeime

import io.github.claudeime.engine.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

class FakeLearn : LearnSource {
    val learned = HashMap<String, MutableList<Learned>>()
    val bigrams = HashMap<String, MutableList<Bigram>>()
    override fun learnedFor(reading: String) = learned[reading]?.sortedByDescending { it.last } ?: emptyList()
    override fun learnedWithPrefix(prefix: String, limit: Int) =
        learned.filterKeys { it.startsWith(prefix) }.values.flatten().sortedByDescending { it.last }.take(limit)
    override fun userWords(reading: String) = emptyList<String>()
    override fun userWordsWithPrefix(prefix: String, limit: Int) = emptyList<Pair<String, String>>()
    override fun nextWords(prev: String, limit: Int) = bigrams[prev]?.take(limit) ?: emptyList()
    private var clock = 1L
    override fun learn(reading: String, surface: String, lid: Int, rid: Int) {
        val l = learned.getOrPut(reading) { ArrayList() }
        val ex = l.find { it.surface == surface }
        if (ex != null) { ex.count++; ex.last = clock++ } else l.add(Learned(reading, surface, lid, rid, 1, clock++))
    }
    override fun learnBigram(prev: String, next: String, reading: String) {
        bigrams.getOrPut(prev) { ArrayList() }.add(Bigram(prev, next, reading, 1, clock++))
    }
}

class EngineTest {
    companion object {
        lateinit var conv: Converter
        lateinit var learn: FakeLearn
        lateinit var en: EnglishEngine
        private fun map(name: String): ByteBuffer {
            val f = File("src/main/assets/$name")
            return RandomAccessFile(f, "r").channel.map(FileChannel.MapMode.READ_ONLY, 0, f.length())
        }

        @BeforeClass @JvmStatic fun setup() {
            learn = FakeLearn()
            conv = Converter(SystemDictionary(map("sys.dic")), Connector(map("conn.bin")),
                PosTable(File("src/main/assets/pos.bin").readBytes()), learn)
            conv.loanwords = Loanwords(File("src/main/assets/loan.txt").readLines())
            en = EnglishEngine(File("src/main/assets/en.txt").readLines()) { emptyMap() }
        }
    }

    private fun best(s: String) = conv.convertBest(s).surface

    @Test fun katakanaWordsOfferEnglish() {
        for ((input, word) in listOf("こんぴゅーたー" to "computer", "こんぴゅーた" to "computer", "すけじゅーる" to "schedule", "いんたーねっと" to "internet")) {
            val predicted = conv.predict(input, null).map { it.surface }
            assertTrue("$input predicted $predicted", predicted.indexOf(word) in 0..3)
            assertTrue("$input converted", conv.convert(input).first().candidates.indexOfFirst { it.surface == word } in 0..4)
        }
        // while the word is still being typed
        val partial = conv.predict("すけじゅ", null).map { it.surface }
        assertTrue("partial $partial", "schedule" in partial)
    }

    @Test fun conversionQuality() {
        val cases = listOf(
            "わたしはがくせいです" to "私は学生です",
            "きょうはいいてんきですね" to "今日はいい天気ですね",
            "にほんごにゅうりょく" to "日本語入力",
            "とうきょうにすんでいます" to "東京に住んでいます",
            "あしたかいぎがあります" to "明日会議があります",
            "よろしくおねがいします" to "よろしくお願いします",
            "ありがとうございます" to "ありがとうございます",
            "でんしゃがおくれています" to "電車が遅れています",
            "ほんをよみました" to "本を読みました",
            "2025ねん" to "2025年",
        )
        var ok = 0
        for ((input, expect) in cases) {
            val t0 = System.nanoTime()
            val got = best(input)
            val ms = (System.nanoTime() - t0) / 1e6
            val segs = conv.convert(input)
            println("%-22s → %-18s %s  (%.1f ms)  segs=%s".format(input, got, if (got == expect) "✓" else "✗ expected $expect", ms,
                segs.joinToString(" | ") { s -> s.reading + ":" + s.candidates.take(4).joinToString(",") { it.surface } }))
            if (got == expect) ok++
        }
        println("conversion: $ok / ${cases.size}")
        assertTrue("too many conversion misses", ok >= cases.size - 3)
    }

    @Test fun predictionAndLearning() {
        val p = conv.predict("かい", null)
        println("predict(かい) = " + p.take(12).joinToString(", ") { it.surface })
        assertTrue(p.any { it.surface == "会議" || it.surface == "会社" })
        val p2 = conv.predict("ありがと", null)
        println("predict(ありがと) = " + p2.take(8).joinToString(", ") { it.surface })
        assertTrue(p2.any { it.surface.startsWith("ありがとう") })

        val before = conv.convert("きしゃ").first().current.surface
        println("きしゃ before learning: $before")
        val seg = conv.convert("きしゃ").first()
        val target = seg.candidates.first { it.surface != before && it.surface in listOf("汽車", "貴社", "帰社", "喜捨") }
        conv.commitLearn(target, null)
        val after = conv.convert("きしゃ").first().current.surface
        println("きしゃ after learning ${target.surface}: $after")
        assertEquals(target.surface, after)
        // learning a word must also win inside a longer sentence
        val sent = best("きしゃがきた")
        println("きしゃがきた → $sent")
        assertTrue(sent.startsWith(target.surface))
    }

    @Test fun nextWordAndResize() {
        val segs = conv.convert("わたしはがくせいです")
        val last = segs.first().current
        val nw = conv.nextWord(last.surface, last.rid)
        println("next after ${last.surface}: " + nw.joinToString(", ") { it.surface })
        assertTrue(nw.isNotEmpty())
        val resized = conv.resize(segs, 0, -1)!!
        println("resize -1: " + resized.joinToString(" | ") { it.reading + ":" + it.current.surface })
        assertEquals(segs[0].reading.length - 1, resized[0].reading.length)
        assertEquals("わたしはがくせいです", resized.joinToString("") { it.reading })
        val yoro = conv.convert("よろしくおねがいします").flatMap { it.candidates }.map { it.surface }
        println("よろしくおねがいします candidates: " + yoro.take(8))
        assertTrue(yoro.contains("よろしくお願いします"))
    }

    @Test fun romaji() {
        fun r(s: String) = Romaji.convert(s, final = true).let { it.first + it.second }
        val cases = mapOf("konnichiha" to "こんにちは", "konna" to "こんな", "konnna" to "こんな", "kitte" to "きって",
            "shinbun" to "しんぶん", "kanji" to "かんじ", "nn" to "ん", "tyotto" to "ちょっと", "fa" to "ふぁ", "xtu" to "っ",
            "sennsei" to "せんせい", "minna" to "みんな", "ryokou" to "りょこう", "dhi" to "でぃ", "n" to "ん")
        for ((k, v) in cases) { println("$k → ${r(k)}"); assertEquals(k, v, r(k)) }
        // incremental: pending tail stays latin
        assertEquals("か" to "n", Romaji.convert("kan"))
        assertEquals("" to "nn", Romaji.convert("nn"))
    }

    @Test fun kana() {
        assertEquals('が', Kana.cycleModifier('か'))
        assertEquals('ば', Kana.cycleModifier('は'))
        assertEquals('ぱ', Kana.cycleModifier('ば'))
        assertEquals('っ', Kana.cycleModifier('つ'))
        assertEquals('づ', Kana.toDakuten('つ'))
        assertEquals('ぷ', Kana.toHandakuten('ふ'))
        assertEquals('ゃ', Kana.toSmall('や'))
        assertEquals("ｶﾞｷﾞ", Kana.toHalfKatakana("がぎ"))
    }

    @Test fun english() {
        println("autocorrect teh → ${en.autoCorrect("teh")}, recieve → ${en.autoCorrect("recieve")}, helo → ${en.autoCorrect("helo")}, im → ${en.autoCorrect("im")}")
        assertEquals("the", en.autoCorrect("teh"))
        assertEquals("receive", en.autoCorrect("recieve"))
        assertEquals(null, en.autoCorrect("hello"))
        println("complete 'beau' → ${en.completions("beau", 5)}")
        assertTrue(en.completions("beau", 5).contains("beautiful"))
        assertEquals("Hello", en.matchCase("Helo", "hello"))
    }

    @Test fun hangul() {
        assertEquals("한글", Hangul.compose("ㅎㅏㄴㄱㅡㄹ"))
        assertEquals("안녕하세요", Hangul.compose("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"))
        assertEquals("갑사", Hangul.compose("ㄱㅏㅂㅅㅏ"))      // ㅄ final splits when a vowel follows
        assertEquals("값", Hangul.compose("ㄱㅏㅂㅅ"))
        assertEquals("가바", Hangul.compose("ㄱㅏㅂㅏ"))
        assertEquals("돼", Hangul.compose("ㄷㅗㅐ"))
        assertEquals("와", Hangul.compose("ㅇㅗㅏ"))
        assertEquals("의사", Hangul.compose("ㅇㅡㅣㅅㅏ"))
        assertEquals("ㅋㅋ", Hangul.compose("ㅋㅋ"))
        assertEquals("빠", Hangul.compose("ㅃㅏ"))
        assertEquals("ㅏ", Hangul.compose("ㅏ"))
        assertEquals("닭", Hangul.compose("ㄷㅏㄹㄱ"))
    }

    @Test fun telex() {
        assertEquals("việt", Telex.convert("vieetj"))
        assertEquals("Việt", Telex.convert("Vieetj"))
        assertEquals("tiếng", Telex.convert("tieengs"))
        assertEquals("người", Telex.convert("nguowif"))
        assertEquals("được", Telex.convert("dduwowcj"))
        assertEquals("chào", Telex.convert("chaof"))
        assertEquals("quá", Telex.convert("quas"))
        assertEquals("gì", Telex.convert("gif"))
        assertEquals("hoà", Telex.convert("hoaf"))
        assertEquals("đi", Telex.convert("ddi"))
        assertEquals("tư", Telex.convert("tw"))
        assertEquals("as", Telex.convert("ass"))
        assertEquals("aa", Telex.convert("aaa"))
        assertEquals("Nam", Telex.convert("Nam"))
        assertEquals("xin", Telex.convert("xin"))
        assertEquals("chao", Telex.convert("chaofz"))
    }

    @Test fun pinyin() {
        val dict = PinyinDict(map("zh.dic"))
        val learnZh = FakeLearn()
        val py = Pinyin(dict, learnZh)
        fun top(raw: String) = py.candidates(raw).first().surface
        fun all(raw: String) = py.candidates(raw).map { it.surface }
        assertEquals("ni'hao", py.display("nihao"))
        assertEquals("xian", py.display("xian"))
        assertEquals("xi'an", py.display("xi'an"))
        val t0 = System.nanoTime()
        val cases = linkedMapOf(
            "nihao" to "你好", "zhongguo" to "中国", "xiexie" to "谢谢", "women" to "我们", "jintian" to "今天",
            "woshixuesheng" to "我是学生", "zhongguoren" to "中国人", "dianhua" to "电话", "pengyou" to "朋友",
            "woaini" to "我爱你", "yinhang" to "银行", "beijing" to "北京", "xihuan" to "喜欢",
            "wojintianhengaoxing" to "我今天很高兴", "womenyiqiquchifan" to "我们一起去吃饭", "zheshishenme" to "这是什么",
        )
        var ok = 0
        for ((raw, want) in cases) {
            val c = all(raw)
            println("pinyin $raw → ${c.take(6)}")
            if (c.first() == want) ok++
            assertTrue("$raw: $want in candidates", c.take(5).contains(want))
        }
        println("pinyin top-1: $ok/${cases.size}, ${(System.nanoTime() - t0) / 1_000_000 / cases.size} ms/query")
        assertTrue(ok >= cases.size - 2)
        assertTrue(all("zgr").take(10).contains("中国人"))         // initials only
        assertTrue(all("nih").take(10).contains("你好"))           // unfinished last syllable
        assertTrue(all("xi'an").take(10).contains("西安"))
        assertTrue(all("lv").take(10).contains("绿"))              // ü is typed as v
        // a shorter candidate consumes only its syllables
        val ni = py.candidates("nihao").first { it.surface == "你" }
        assertEquals("ni", ni.reading)
        // learning moves a word to the front
        learnZh.learn("ni'hao", "拟好", 0, 0)
        assertEquals("拟好", top("nihao"))
        // traditional output
        val trad = ZhTraditional(File("src/main/assets/zh_t.txt").readLines().asSequence())
        assertEquals("中國人", trad.convert("中国人"))
        assertEquals("頭髮", trad.convert("头发"))
        assertEquals("發展", trad.convert("发展"))
    }

    @Test fun languageData() {
        for (l in io.github.claudeime.keyboard.Languages.keyboards) {
            l.shiftRows?.let { sr ->
                assertEquals("${l.code} shift rows", l.rows.size, sr.size)
                for (i in l.rows.indices) assertEquals("${l.code} row $i", l.rows[i].length, sr[i].length)
            }
            for (r in l.rows) assertEquals("${l.code} duplicate keys in $r", r.length, r.toSet().size)
        }
        val codes = io.github.claudeime.keyboard.Languages.keyboards.map { it.code }
        assertEquals(codes.size, codes.toSet().size)
        val tl = io.github.claudeime.keyboard.TranslateLangs.all.map { it.code }
        assertEquals(tl.size, tl.toSet().size)
        assertTrue(tl.size >= 100)
        // every keyboard language can also be translated
        for (c in codes) assertTrue("$c translatable", io.github.claudeime.keyboard.TranslateLangs.byCode(c) != null)
        println("keyboards=${codes.size + 2} translate=${tl.size}")
    }
}
