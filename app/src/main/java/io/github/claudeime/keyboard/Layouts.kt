package io.github.claudeime.keyboard

import android.graphics.RectF

object Code {
    const val CHAR = 0
    const val SHIFT = -1
    const val SYMBOLS = -2
    const val LETTERS = -3
    const val ENTER = -4
    const val DELETE = -5
    const val LANG = -6
    const val MODE12 = -7
    const val LEFT = -8
    const val RIGHT = -9
    const val DAKUTEN = -10
    const val UNDO = -11
    const val EMOJI = -12
    const val SYM_PAGE = -13
    const val CASE = -14
    const val SPACE = 32
}

enum class Icon { NONE, DELETE, SHIFT, SHIFT_ON, SHIFT_LOCK, ENTER, SEARCH, SEND, NEXT, DONE, GLOBE, EMOJI, LEFT, RIGHT, UNDO, SPACE }

class Key(
    val code: Int,
    var label: String,
    val text: String? = null,
    val flick: List<String>? = null,      // center, left, up, right, down
    val toggle: String? = null,           // multi-tap cycle (12-key)
    val longPress: List<String>? = null,  // long-press popup options
    val hint: String? = null,             // small corner hint
    val weight: Float = 1f,
    var icon: Icon = Icon.NONE,
    val func: Boolean = false,
    val accent: Boolean = false,
    val repeatable: Boolean = false,
    val shifted: String? = null,           // character produced with shift (scripts without case)
) {
    val rect = RectF()
    val isChar get() = code == Code.CHAR
    fun toggleList(): List<String> = toggle?.map { it.toString() } ?: emptyList()
}

class Keyboard(val id: Layout, val rows: List<List<Key>>, val flickStyle: Boolean = false,
               val caseShift: Boolean = false, val locale: java.util.Locale = java.util.Locale.ROOT, val langCode: String = "") {
    val keys get() = rows.flatten()
}

enum class Layout { JA_12, EN_12, NUM_12, JA_QWERTY, EN_QWERTY, SYM1, SYM2, PHONE, ALPHA }

object Layouts {
    private fun f(label: String, flick: String, toggle: String = flick) =
        Key(Code.CHAR, label, flick = flick.map { it.toString() }.let { l -> List(5) { l.getOrElse(it) { "" } } }, toggle = toggle)

    private fun fk(code: Int, label: String, icon: Icon = Icon.NONE, weight: Float = 1f, accent: Boolean = false, repeat: Boolean = false, long: List<String>? = null) =
        Key(code, label, weight = weight, icon = icon, func = true, accent = accent, repeatable = repeat, longPress = long)

    fun ja12(extraLangs: List<String> = emptyList()): Keyboard = Keyboard(Layout.JA_12, listOf(
        listOf(fk(Code.UNDO, "", Icon.UNDO), f("あ", "あいうえお", "あいうえおぁぃぅぇぉ"), f("か", "かきくけこ"), f("さ", "さしすせそ"), fk(Code.DELETE, "", Icon.DELETE, repeat = true)),
        listOf(fk(Code.LEFT, "", Icon.LEFT, repeat = true), f("た", "たちつてと", "たちつてとっ"), f("な", "なにぬねの"), f("は", "はひふへほ"), fk(Code.RIGHT, "", Icon.RIGHT, repeat = true)),
        listOf(fk(Code.LANG, "", Icon.GLOBE, long = extraLangs.ifEmpty { null }), f("ま", "まみむめも"), Key(Code.CHAR, "や", flick = listOf("や", "（", "ゆ", "）", "よ"), toggle = "やゆよゃゅょ"), f("ら", "らりるれろ"), fk(Code.SPACE, "空白", Icon.SPACE)),
        listOf(fk(Code.MODE12, "あa1", long = listOf("QWERTY", "English", "12キー")),
            Key(Code.DAKUTEN, "゛゜小", flick = listOf("", "小", "゛", "゜", ""), func = false),
            Key(Code.CHAR, "わ", flick = listOf("わ", "を", "ん", "ー", "〜"), toggle = "わをんゎー"),
            Key(Code.CHAR, "、。?!", flick = listOf("、", "。", "？", "！", "…"), toggle = "、。？！…"),
            fk(Code.ENTER, "", Icon.ENTER, accent = true)),
    ), flickStyle = true)

    fun en12(extraLangs: List<String> = emptyList()): Keyboard = Keyboard(Layout.EN_12, listOf(
        listOf(fk(Code.UNDO, "", Icon.UNDO), f("@#/&_", "@#/&_", "@#/&_1"), f("ABC", "abc2", "abc"), f("DEF", "def3", "def"), fk(Code.DELETE, "", Icon.DELETE, repeat = true)),
        listOf(fk(Code.LEFT, "", Icon.LEFT, repeat = true), f("GHI", "ghi4", "ghi"), f("JKL", "jkl5", "jkl"), f("MNO", "mno6", "mno"), fk(Code.RIGHT, "", Icon.RIGHT, repeat = true)),
        listOf(fk(Code.LANG, "", Icon.GLOBE, long = extraLangs.ifEmpty { null }), f("PQRS", "pqrs7", "pqrs"), f("TUV", "tuv8", "tuv"), f("WXYZ", "wxyz9", "wxyz"), fk(Code.SPACE, "space", Icon.SPACE)),
        listOf(fk(Code.MODE12, "あa1", long = listOf("QWERTY", "English", "12キー")), Key(Code.CASE, "a/A"), f("'\"()", "'\"()0", "'\"()"), f(".,?!", ".,?!-", ".,?!"), fk(Code.ENTER, "", Icon.ENTER, accent = true)),
    ), flickStyle = true)

    fun num12(extraLangs: List<String> = emptyList()): Keyboard = Keyboard(Layout.NUM_12, listOf(
        listOf(fk(Code.UNDO, "", Icon.UNDO), f("1", "1☆♪→"), f("2", "2¥$€"), f("3", "3%°#"), fk(Code.DELETE, "", Icon.DELETE, repeat = true)),
        listOf(fk(Code.LEFT, "", Icon.LEFT, repeat = true), f("4", "4○*・"), f("5", "5+×÷"), f("6", "6<=>"), fk(Code.RIGHT, "", Icon.RIGHT, repeat = true)),
        listOf(fk(Code.LANG, "", Icon.GLOBE, long = extraLangs.ifEmpty { null }), f("7", "7「」:"), f("8", "8〒々〆"), f("9", "9^|\\"), fk(Code.SPACE, "空白", Icon.SPACE)),
        listOf(fk(Code.MODE12, "あa1", long = listOf("QWERTY", "English", "12キー")), f("()[]", "()[]"), f("0", "0〜…"), f(".,-/", ".,-/:"), fk(Code.ENTER, "", Icon.ENTER, accent = true)),
    ), flickStyle = true)

    private val qwertyLong = mapOf(
        'q' to "1", 'w' to "2", 'e' to "3èéêëē", 'r' to "4", 't' to "5", 'y' to "6ý", 'u' to "7ùúûüū", 'i' to "8ìíîïī", 'o' to "9òóôöõøœ", 'p' to "0",
        'a' to "@àáâäãåæ", 's' to "#ßś", 'd' to "$", 'f' to "_", 'g' to "&", 'h' to "-", 'j' to "+", 'k' to "(", 'l' to ")",
        'z' to "*", 'x' to "\"", 'c' to "'çć", 'v' to ":", 'b' to ";", 'n' to "!ñń", 'm' to "?"
    )

    private fun letter(c: Char): Key {
        val lp = qwertyLong[c]
        return Key(Code.CHAR, c.toString(), text = c.toString(), longPress = lp?.map { it.toString() }, hint = lp?.first()?.toString())
    }

    fun qwerty(japanese: Boolean, numberRow: Boolean, langs: List<String> = emptyList()): Keyboard {
        val rows = ArrayList<List<Key>>()
        if (numberRow) rows.add("1234567890".map { Key(Code.CHAR, it.toString(), text = it.toString()) })
        rows.add("qwertyuiop".map { letter(it) })
        if (japanese) {
            rows.add("asdfghjkl".map { letter(it) } + Key(Code.CHAR, "ー", text = "ー", longPress = listOf("〜", "-", "‐")))
        } else {
            rows.add(listOf(Key(-100, "", weight = 0.5f, func = true)) + "asdfghjkl".map { letter(it) } + Key(-100, "", weight = 0.5f, func = true))
        }
        rows.add(listOf(fk(Code.SHIFT, "", Icon.SHIFT, 1.5f)) + "zxcvbnm".map { letter(it) } + fk(Code.DELETE, "", Icon.DELETE, 1.5f, repeat = true))
        rows.add(listOf(
            fk(Code.SYMBOLS, "?123", weight = 1.5f),
            fk(Code.LANG, "", Icon.GLOBE, long = langs.ifEmpty { null }),
            if (japanese) Key(Code.CHAR, "、", text = "、", longPress = listOf(",", "，", "・"))
            else Key(Code.CHAR, ",", text = ",", longPress = listOf(";", ":", "'", "\"")),
            fk(Code.SPACE, if (japanese) "日本語" else "English", Icon.SPACE, 4f),
            if (japanese) Key(Code.CHAR, "。", text = "。", longPress = listOf("．", ".", "？", "！", "…"))
            else Key(Code.CHAR, ".", text = ".", longPress = listOf("?", "!", "…", "-", "/", "@")),
            fk(Code.ENTER, "", Icon.ENTER, 1.5f, accent = true),
        ))
        // drop the placeholder spacers' code so they are inert
        return Keyboard(if (japanese) Layout.JA_QWERTY else Layout.EN_QWERTY, rows, caseShift = !japanese, locale = java.util.Locale.ENGLISH, langCode = if (japanese) "ja" else "en")
    }

    private fun sym(s: String) = s.split(' ').map { Key(Code.CHAR, it, text = it) }

    fun symbols1(japanese: Boolean): Keyboard = Keyboard(Layout.SYM1, listOf(
        sym("1 2 3 4 5 6 7 8 9 0"),
        if (japanese) sym("@ # ¥ _ & - + ( ) /") else sym("@ # $ _ & - + ( ) /"),
        listOf(fk(Code.SYM_PAGE, "=\\<", weight = 1.5f)) + sym("* \" ' : ; ! ?") + fk(Code.DELETE, "", Icon.DELETE, 1.5f, repeat = true),
        listOf(fk(Code.LETTERS, if (japanese) "あいう" else "ABC", weight = 1.5f), fk(Code.EMOJI, "", Icon.EMOJI),
            Key(Code.CHAR, if (japanese) "、" else ",", text = if (japanese) "、" else ","), fk(Code.SPACE, "", Icon.SPACE, 4f),
            Key(Code.CHAR, if (japanese) "。" else ".", text = if (japanese) "。" else "."), fk(Code.ENTER, "", Icon.ENTER, 1.5f, accent = true)),
    ))

    fun symbols2(japanese: Boolean): Keyboard = Keyboard(Layout.SYM2, listOf(
        sym("~ ` | • √ π ÷ × ¶ ∆"),
        sym("£ € $ ¢ ^ ° = { } \\"),
        listOf(fk(Code.SYM_PAGE, "?123", weight = 1.5f)) + sym("% © ® ™ ✓ [ ]") + fk(Code.DELETE, "", Icon.DELETE, 1.5f, repeat = true),
        listOf(fk(Code.LETTERS, if (japanese) "あいう" else "ABC", weight = 1.5f), fk(Code.EMOJI, "", Icon.EMOJI),
            Key(Code.CHAR, "<", text = "<"), fk(Code.SPACE, "", Icon.SPACE, 4f), Key(Code.CHAR, ">", text = ">"),
            fk(Code.ENTER, "", Icon.ENTER, 1.5f, accent = true)),
    ))

    /** QWERTY-style keyboard for any [KbLang]; [langs] is the globe key's long-press list. */
    fun alpha(lang: KbLang, numberRow: Boolean, langs: List<String> = emptyList()): Keyboard {
        val rows = ArrayList<List<Key>>()
        if (numberRow) rows.add("1234567890".map { Key(Code.CHAR, it.toString(), text = it.toString()) })
        val letterRows = lang.rows
        val width = letterRows.maxOf { it.length }.toFloat()
        fun spacer(w: Float) = Key(-100, "", weight = w, func = true)
        fun charKey(c: Char, shifted: Char?): Key {
            val lp = lang.optionsFor(c)
            return Key(Code.CHAR, c.toString(), text = c.toString(), longPress = lp,
                hint = lp?.firstOrNull()?.takeIf { it.length == 1 && it[0].isDigit() },
                shifted = shifted?.takeIf { it != c }?.toString())
        }
        for ((ri, r) in letterRows.withIndex()) {
            val sr = lang.shiftRows?.getOrNull(ri)
            val keys = r.mapIndexed { i, c -> charKey(c, sr?.getOrNull(i)) }
            if (ri < letterRows.size - 1) {
                val pad = (width - r.length) / 2f
                rows.add(if (pad > 0f) listOf(spacer(pad)) + keys + spacer(pad) else keys)
            } else {
                val side = ((width - r.length) / 2f).coerceAtLeast(1f)
                val left = if (lang.hasShift) fk(Code.SHIFT, "", Icon.SHIFT, side) else spacer(side)
                rows.add(listOf(left) + keys + fk(Code.DELETE, "", Icon.DELETE, side, repeat = true))
            }
        }
        rows.add(listOf(
            fk(Code.SYMBOLS, "?123", weight = 1.5f),
            fk(Code.LANG, "", Icon.GLOBE, long = langs.ifEmpty { null }),
            Key(Code.CHAR, lang.comma, text = lang.comma, longPress = lang.commaLong),
            fk(Code.SPACE, lang.native, Icon.SPACE, 4f),
            Key(Code.CHAR, lang.period, text = lang.period, longPress = lang.periodLong),
            fk(Code.ENTER, "", Icon.ENTER, 1.5f, accent = true),
        ))
        return Keyboard(Layout.ALPHA, rows, caseShift = lang.cased, locale = lang.locale, langCode = lang.code)
    }

    fun phone(): Keyboard = Keyboard(Layout.PHONE, listOf(
        listOf(Key(Code.CHAR, "1", text = "1"), Key(Code.CHAR, "2", text = "2"), Key(Code.CHAR, "3", text = "3"), Key(Code.CHAR, "-", text = "-", longPress = listOf("(", ")", "/"))),
        listOf(Key(Code.CHAR, "4", text = "4"), Key(Code.CHAR, "5", text = "5"), Key(Code.CHAR, "6", text = "6"), Key(Code.CHAR, ".", text = ".", longPress = listOf(",", ":", ";"))),
        listOf(Key(Code.CHAR, "7", text = "7"), Key(Code.CHAR, "8", text = "8"), Key(Code.CHAR, "9", text = "9"), fk(Code.DELETE, "", Icon.DELETE, repeat = true)),
        listOf(Key(Code.CHAR, "*", text = "*", longPress = listOf("#", "+")), Key(Code.CHAR, "0", text = "0", longPress = listOf("+")), Key(Code.CHAR, "#", text = "#"), fk(Code.ENTER, "", Icon.ENTER, accent = true)),
    ))
}
