package io.github.claudeime.engine

import android.content.Context

class Emoji(val char: String, val name: String, val variants: List<String>, val keywords: List<String>)
class EmojiGroup(val name: String, val label: String, val icon: String, val items: List<Emoji>)

/** Emoji catalogue (Unicode emoji-test) with CLDR Japanese keywords for search & suggestions. */
class EmojiData(ctx: Context) {
    val groups: List<EmojiGroup>
    private val keywordIndex = HashMap<String, MutableList<String>>()
    private val all = ArrayList<Emoji>()

    private val labels = mapOf(
        "Smileys & Emotion" to ("スマイリー" to "😀"), "People & Body" to ("人物" to "👋"),
        "Animals & Nature" to ("動物と自然" to "🐻"), "Food & Drink" to ("食べ物" to "🍔"),
        "Travel & Places" to ("旅行と場所" to "🚗"), "Activities" to ("アクティビティ" to "⚽"),
        "Objects" to ("物" to "💡"), "Symbols" to ("記号" to "💕"), "Flags" to ("旗" to "🏁"),
    )

    init {
        val gs = ArrayList<EmojiGroup>()
        var name: String? = null
        var items = ArrayList<Emoji>()
        fun flush() {
            val n = name ?: return
            val (label, icon) = labels[n] ?: (n to (items.firstOrNull()?.char ?: "?"))
            gs.add(EmojiGroup(n, label, icon, items))
        }
        ctx.assets.open("emoji.txt").bufferedReader().useLines { lines ->
            for (l in lines) {
                if (l.startsWith("#")) { flush(); name = l.substring(1); items = ArrayList(); continue }
                val f = l.split('\t')
                if (f.size < 2) continue
                val variants = f.getOrNull(2)?.split(' ')?.filter { it.isNotEmpty() } ?: emptyList()
                val kws = f.getOrNull(3)?.split('|')?.filter { it.isNotEmpty() } ?: emptyList()
                val e = Emoji(f[0], f[1], variants, kws)
                items.add(e); all.add(e)
                for (k in kws) {
                    keywordIndex.getOrPut(k) { ArrayList(2) }.add(e.char)
                    val h = Kana.toHiragana(k)
                    if (h != k) keywordIndex.getOrPut(h) { ArrayList(2) }.add(e.char)
                }
            }
        }
        flush()
        groups = gs
    }

    /** Exact keyword match used for conversion-candidate suggestions (e.g. 猫 / ねこ → 🐱). */
    fun forWord(word: String): List<String> {
        if (word.isEmpty()) return emptyList()
        return keywordIndex[word] ?: keywordIndex[Kana.toHiragana(word)] ?: emptyList()
    }

    fun search(queries: List<String>, limit: Int = 80): List<String> {
        val out = LinkedHashSet<String>()
        for (q in queries) {
            if (q.isEmpty()) continue
            forWord(q).forEach { out.add(it) }
        }
        for (q in queries) {
            if (q.isEmpty()) continue
            val hq = Kana.toHiragana(q); val lq = q.lowercase()
            for (e in all) {
                if (out.size >= limit) break
                if (e.name.contains(lq) || e.keywords.any { it.contains(q) || Kana.toHiragana(it).contains(hq) }) out.add(e.char)
            }
        }
        return out.take(limit)
    }

    fun variantsOf(c: String): List<String> = all.find { it.char == c }?.variants ?: emptyList()
}

object Kaomoji {
    val list = listOf(
        "(^^)", "(^_^)", "(*^^*)", "(´・ω・`)", "(・∀・)", "(￣▽￣)", "(≧▽≦)", "(*´▽`*)", "(｀・ω・´)", "(´；ω；`)",
        "(T_T)", "(;_;)", "(>_<)", "(^o^)", "(^-^)", "(*_*)", "(°_°)", "(・_・;)", "(^_^;)", "(-_-;)",
        "(￣ー￣)", "(´∀｀)", "＼(^o^)／", "ヽ(・∀・)ﾉ", "(ﾉ´∀｀*)", "(*ﾟ▽ﾟ*)", "(｡･ω･｡)", "(๑•̀ㅂ•́)و✧", "(*´꒳`*)", "(｡>﹏<｡)",
        "m(_ _)m", "orz", "(´-ω-`)", "(￣^￣)ゞ", "(・ω<)", "(｡ŏ﹏ŏ)", "Σ(ﾟДﾟ)", "(ﾟДﾟ)", "(；ﾟДﾟ)", "(╯°□°)╯︵ ┻━┻",
        "┬─┬ノ( º _ ºノ)", "¯\\_(ツ)_/¯", "(｀Д´)", "(# ﾟДﾟ)", "(=^・^=)", "(=ↀωↀ=)", "U・ᴥ・U", "ʕ•ᴥ•ʔ", "(・ε・)", "( ˘ω˘ )ｽﾔｧ",
        "(っ˘ω˘ς )", "(*'▽')", "(*´ω｀*)", "(o^^o)", "(*^-^*)", "( ´ ▽ ` )ﾉ", "(^_-)-☆", "(*≧∀≦*)", "٩(ˊᗜˋ*)و", "(ง •̀_•́)ง",
        "♪(´ε｀ )", "( ﾟ∀ﾟ)o彡ﾟ", "(⌒▽⌒)", "(￣ω￣)", "(・∀・)ｲｲ!!", "(´ε｀ )", "(＠_＠)", "(・o・)", "(￣□￣;)", "(ﾟ∀ﾟ)",
        "(´・_・`)", "(*ﾉω・*)ﾃﾍ", "(；´Д｀)", "(〃∇〃)", "(人´∀｀)", "(*´з`)", "(｡-_-｡)", "(・ัω・ั)", "(´ー`)", "(ΦωΦ)",
    )
}

object SymbolSets {
    val sets = listOf(
        "一般" to "、。，．・：；？！゛゜´｀¨＾￣＿ヽヾゝゞ〃仝々〆〇ー―‐／＼～∥｜…‥‘’“”（）〔〕［］｛｝〈〉《》「」『』【】＋－±×÷＝≠＜＞≦≧∞∴♂♀°′″℃￥＄￠￡％＃＆＊＠§☆★○●◎◇◆□■△▲▽▼※〒→←↑↓〓",
        "括弧" to "（）［］｛｝〈〉《》「」『』【】〔〕〘〙〚〛«»‹›",
        "矢印" to "→←↑↓↔↕⇒⇔⇐⇑⇓↗↘↙↖➡⬅⬆⬇↩↪⤴⤵",
        "数学" to "＋－±×÷＝≠≒≡＜＞≦≧∞∴∵∈∋⊆⊇⊂⊃∪∩∧∨¬⇒⇔∀∃∠⊥⌒∂∇√∽∝∫∬∑∏πΣΩαβγδθλμ",
        "単位" to "℃℉％‰㎜㎝㎞㎎㎏㏄㎡㍉㌔㌢㍍㌘㌧㌃㌶㍑㍗㌍㌦㌣㌫㍊㌻№℡™©®",
        "丸数字" to "①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩⅰⅱⅲⅳⅴⅵⅶⅷⅸⅹ",
        "記号" to "♪♫♬♩☀☁☂☃★☆♠♣♥♦♤♧♡♢✓✔✗✘☑☐✉☎☏⚠♨〠〶々〻〽",
    )
}
