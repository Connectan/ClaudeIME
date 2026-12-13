package io.github.claudeime.engine

object Kana {
    fun isHiragana(c: Char) = c in 'ぁ'..'ゖ' || c == 'ー'
    fun isKatakana(c: Char) = c in 'ァ'..'ヺ'

    fun toKatakana(s: CharSequence): String {
        val b = StringBuilder(s.length)
        for (c in s) b.append(if (c in 'ぁ'..'ゖ') c + 0x60 else c)
        return b.toString()
    }

    fun toHiragana(s: CharSequence): String {
        val b = StringBuilder(s.length)
        for (c in s) b.append(if (c in 'ァ'..'ヶ') c - 0x60 else c)
        return b.toString()
    }

    private val halfKana = mapOf(
        'ア' to "ｱ", 'イ' to "ｲ", 'ウ' to "ｳ", 'エ' to "ｴ", 'オ' to "ｵ", 'カ' to "ｶ", 'キ' to "ｷ", 'ク' to "ｸ", 'ケ' to "ｹ", 'コ' to "ｺ",
        'サ' to "ｻ", 'シ' to "ｼ", 'ス' to "ｽ", 'セ' to "ｾ", 'ソ' to "ｿ", 'タ' to "ﾀ", 'チ' to "ﾁ", 'ツ' to "ﾂ", 'テ' to "ﾃ", 'ト' to "ﾄ",
        'ナ' to "ﾅ", 'ニ' to "ﾆ", 'ヌ' to "ﾇ", 'ネ' to "ﾈ", 'ノ' to "ﾉ", 'ハ' to "ﾊ", 'ヒ' to "ﾋ", 'フ' to "ﾌ", 'ヘ' to "ﾍ", 'ホ' to "ﾎ",
        'マ' to "ﾏ", 'ミ' to "ﾐ", 'ム' to "ﾑ", 'メ' to "ﾒ", 'モ' to "ﾓ", 'ヤ' to "ﾔ", 'ユ' to "ﾕ", 'ヨ' to "ﾖ",
        'ラ' to "ﾗ", 'リ' to "ﾘ", 'ル' to "ﾙ", 'レ' to "ﾚ", 'ロ' to "ﾛ", 'ワ' to "ﾜ", 'ヲ' to "ｦ", 'ン' to "ﾝ",
        'ァ' to "ｧ", 'ィ' to "ｨ", 'ゥ' to "ｩ", 'ェ' to "ｪ", 'ォ' to "ｫ", 'ャ' to "ｬ", 'ュ' to "ｭ", 'ョ' to "ｮ", 'ッ' to "ｯ",
        'ガ' to "ｶﾞ", 'ギ' to "ｷﾞ", 'グ' to "ｸﾞ", 'ゲ' to "ｹﾞ", 'ゴ' to "ｺﾞ", 'ザ' to "ｻﾞ", 'ジ' to "ｼﾞ", 'ズ' to "ｽﾞ", 'ゼ' to "ｾﾞ", 'ゾ' to "ｿﾞ",
        'ダ' to "ﾀﾞ", 'ヂ' to "ﾁﾞ", 'ヅ' to "ﾂﾞ", 'デ' to "ﾃﾞ", 'ド' to "ﾄﾞ", 'バ' to "ﾊﾞ", 'ビ' to "ﾋﾞ", 'ブ' to "ﾌﾞ", 'ベ' to "ﾍﾞ", 'ボ' to "ﾎﾞ",
        'パ' to "ﾊﾟ", 'ピ' to "ﾋﾟ", 'プ' to "ﾌﾟ", 'ペ' to "ﾍﾟ", 'ポ' to "ﾎﾟ", 'ヴ' to "ｳﾞ", 'ー' to "ｰ", '。' to "｡", '、' to "､",
        '「' to "｢", '」' to "｣", '・' to "･"
    )

    fun toHalfKatakana(s: CharSequence): String {
        val k = toKatakana(s)
        val b = StringBuilder()
        for (c in k) b.append(halfKana[c] ?: c.toString())
        return b.toString()
    }

    fun toFullWidthAscii(s: CharSequence): String {
        val b = StringBuilder()
        for (c in s) b.append(
            when (c) {
                ' ' -> '　'
                in '!'..'~' -> c + 0xFEE0
                else -> c
            }
        )
        return b.toString()
    }

    fun toHalfWidthAscii(s: CharSequence): String {
        val b = StringBuilder()
        for (c in s) b.append(
            when (c) {
                '　' -> ' '
                in '！'..'～' -> c - 0xFEE0
                else -> c
            }
        )
        return b.toString()
    }

    // ---- 12-key "゛゜小" handling ----
    private val cycles = listOf(
        "かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
        "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ",
        "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "やゃ", "ゆゅ", "よょ", "わゎ",
        "カガ", "キギ", "クグ", "ケゲ", "コゴ", "サザ", "シジ", "スズ", "セゼ", "ソゾ",
        "タダ", "チヂ", "ツッヅ", "テデ", "トド", "ハバパ", "ヒビピ", "フブプ", "ヘベペ", "ホボポ",
        "アァ", "イィ", "ウゥヴ", "エェ", "オォ", "ヤャ", "ユュ", "ヨョ", "ワヮ"
    )
    private val cycleMap: Map<Char, String> = HashMap<Char, String>().apply {
        for (c in cycles) for (ch in c) put(ch, c)
    }

    /** Cycles 小/゛/゜ variants: か→が→か, は→ば→ぱ→は, つ→っ→づ→つ. Returns null if not applicable. */
    fun cycleModifier(c: Char): Char? {
        val cy = cycleMap[c] ?: return null
        val i = cy.indexOf(c)
        return cy[(i + 1) % cy.length]
    }

    fun toDakuten(c: Char): Char? {
        val cy = cycleMap[c] ?: return null
        val voiced = when {
            cy[0] in "つツうウ" -> cy[2]
            cy[0] in "あいえおやゆよわアイエオヤユヨワ" -> return null
            else -> cy[1]
        }
        return if (c == voiced) cy[0] else voiced
    }

    fun toHandakuten(c: Char): Char? {
        val cy = cycleMap[c] ?: return null
        return if (cy.length == 3 && cy[0] in "はひふへほハヒフヘホ") (if (c == cy[2]) cy[0] else cy[2]) else null
    }

    fun toSmall(c: Char): Char? {
        val cy = cycleMap[c] ?: return null
        if (cy[0] in "あいうえおやゆよわアイウエオヤユヨワつツ") {
            return if (c == cy[1]) cy[0] else cy[1]
        }
        return null
    }
}
