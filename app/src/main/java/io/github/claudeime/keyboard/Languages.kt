package io.github.claudeime.keyboard

import java.util.Locale

enum class Compose { NONE, HANGUL, TELEX, PINYIN }

/**
 * A keyboard language other than the built-in Japanese / English ones.
 * [rows] are the letter rows, one key per character; [shiftRows] (same shape) gives the shifted
 * characters for scripts without letter case (Korean, Thai, Hindi).
 */
class KbLang(
    val code: String,
    val native: String,
    val ja: String,
    val rows: List<String>,
    val shiftRows: List<String>? = null,
    val longPress: Map<Char, String> = emptyMap(),       // one option per character
    val longPressMulti: Map<Char, List<String>> = emptyMap(),  // options longer than one character
    val cased: Boolean = true,
    val compose: Compose = Compose.NONE,
    val comma: String = ",",
    val period: String = ".",
    val commaLong: List<String> = listOf(";", ":", "'", "\""),
    val periodLong: List<String> = listOf("?", "!", "…", "-", "/", "@"),
) {
    val locale: Locale = Locale.forLanguageTag(code)
    val hasShift get() = cased || shiftRows != null

    fun optionsFor(c: Char): List<String>? {
        val l = (longPress[c]?.map { it.toString() } ?: emptyList()) + (longPressMulti[c] ?: emptyList())
        return l.ifEmpty { null }
    }
}

object Languages {
    private const val QWERTY1 = "qwertyuiop"
    private const val QWERTY2 = "asdfghjkl"
    private const val QWERTY3 = "zxcvbnm"

    private val latinCommon = mapOf(
        'q' to "1", 'w' to "2", 'e' to "3", 'r' to "4", 't' to "5", 'y' to "6", 'u' to "7", 'i' to "8", 'o' to "9", 'p' to "0"
    )
    private fun latin(extra: Map<Char, String>): Map<Char, String> {
        val m = HashMap(latinCommon)
        for ((k, v) in extra) m[k] = (m[k] ?: "") + v
        return m
    }

    /** Keyboard languages offered in settings (Japanese "ja" and English "en" are built in). */
    val keyboards: List<KbLang> = listOf(
        KbLang("es", "Español", "スペイン語", listOf(QWERTY1, QWERTY2 + "ñ", QWERTY3),
            longPress = latin(mapOf('a' to "áàäâ", 'e' to "éèëê", 'i' to "íìïî", 'o' to "óòöô", 'u' to "úüùû", 'n' to "ñ", 'c' to "ç")),
            periodLong = listOf("?", "!", "¿", "¡", "…", "-", "@")),
        KbLang("fr", "Français", "フランス語", listOf("azertyuiop", "qsdfghjklm", "wxcvbn"),
            longPress = latin(mapOf('a' to "àâæáä", 'e' to "éèêëē", 'i' to "îïì", 'o' to "ôœöò", 'u' to "ùûüú", 'c' to "ç", 'y' to "ÿ")),
            commaLong = listOf(";", ":", "'", "«", "»")),
        KbLang("de", "Deutsch", "ドイツ語", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"),
            longPress = latin(mapOf('a' to "äàá", 'o' to "öóò", 'u' to "üúù", 's' to "ß", 'e' to "éè")),
            commaLong = listOf(";", ":", "'", "„", "“")),
        KbLang("pt", "Português", "ポルトガル語", listOf(QWERTY1, QWERTY2 + "ç", QWERTY3),
            longPress = latin(mapOf('a' to "ãáàâä", 'e' to "éêèë", 'i' to "íìîï", 'o' to "õóôòö", 'u' to "úüùû", 'c' to "ç"))),
        KbLang("it", "Italiano", "イタリア語", listOf(QWERTY1, QWERTY2, QWERTY3),
            longPress = latin(mapOf('a' to "àáâ", 'e' to "èéê", 'i' to "ìíî", 'o' to "òóô", 'u' to "ùúû"))),
        KbLang("nl", "Nederlands", "オランダ語", listOf(QWERTY1, QWERTY2, QWERTY3),
            longPress = latin(mapOf('a' to "áäà", 'e' to "éëèê", 'i' to "ïíì", 'o' to "óöò", 'u' to "üúù", 'y' to "ĳ"))),
        KbLang("sv", "Svenska", "スウェーデン語", listOf(QWERTY1 + "å", QWERTY2 + "öä", QWERTY3),
            longPress = latin(mapOf('a' to "åäáà", 'o' to "öó", 'e' to "éè", 'u' to "ü"))),
        KbLang("nb", "Norsk", "ノルウェー語", listOf(QWERTY1 + "å", QWERTY2 + "øæ", QWERTY3),
            longPress = latin(mapOf('a' to "åæäá", 'o' to "øöó", 'e' to "éè"))),
        KbLang("da", "Dansk", "デンマーク語", listOf(QWERTY1 + "å", QWERTY2 + "æø", QWERTY3),
            longPress = latin(mapOf('a' to "åæáä", 'o' to "øöó", 'e' to "é"))),
        KbLang("fi", "Suomi", "フィンランド語", listOf(QWERTY1 + "å", QWERTY2 + "öä", QWERTY3),
            longPress = latin(mapOf('a' to "äåá", 'o' to "öó", 's' to "š", 'z' to "ž"))),
        KbLang("pl", "Polski", "ポーランド語", listOf(QWERTY1, QWERTY2, QWERTY3),
            longPress = latin(mapOf('a' to "ą", 'c' to "ć", 'e' to "ę", 'l' to "ł", 'n' to "ń", 'o' to "ó", 's' to "ś", 'z' to "żź"))),
        KbLang("cs", "Čeština", "チェコ語", listOf("qwertzuiop", QWERTY2, "yxcvbnm"),
            longPress = latin(mapOf('a' to "á", 'c' to "č", 'd' to "ď", 'e' to "éě", 'i' to "í", 'n' to "ň", 'o' to "ó", 'r' to "ř", 's' to "š", 't' to "ť", 'u' to "úů", 'y' to "ý", 'z' to "ž"))),
        KbLang("tr", "Türkçe", "トルコ語", listOf("qwertyuıopğü", QWERTY2 + "şi", QWERTY3 + "öç"),
            longPress = latin(mapOf('i' to "ıî", 'g' to "ğ", 'u' to "üû", 's' to "ş", 'o' to "ö", 'c' to "ç", 'a' to "â"))),
        KbLang("vi", "Tiếng Việt", "ベトナム語 (Telex)", listOf(QWERTY1, QWERTY2, QWERTY3), compose = Compose.TELEX,
            longPress = latin(mapOf('d' to "đ", 'a' to "ăâ", 'e' to "ê", 'o' to "ôơ", 'u' to "ư"))),
        KbLang("id", "Indonesia", "インドネシア語", listOf(QWERTY1, QWERTY2, QWERTY3), longPress = latinCommon),
        KbLang("ru", "Русский", "ロシア語", listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"),
            longPress = mapOf('е' to "ё", 'ь' to "ъ")),
        KbLang("uk", "Українська", "ウクライナ語", listOf("йцукенгшщзхї", "фівапролджє", "ячсмитьбю"),
            longPress = mapOf('г' to "ґ", 'ь' to "'")),
        KbLang("el", "Ελληνικά", "ギリシャ語", listOf("ςερτυθιοπ", "ασδφγηξκλ", "ζχψωβνμ"),
            longPress = mapOf('ε' to "έ", 'υ' to "ύϋΰ", 'ι' to "ίϊΐ", 'ο' to "ό", 'α' to "ά", 'η' to "ή", 'ω' to "ώ", 'σ' to "ς"),
            periodLong = listOf(";", "!", "…", "-", "/", "@")),
        KbLang("zh-Hans", "中文(简体)", "中国語 簡体字（ピンイン）", listOf(QWERTY1, QWERTY2, QWERTY3), compose = Compose.PINYIN,
            longPress = latinCommon, comma = "，", period = "。",
            commaLong = listOf("'", "、", "；", "：", "“", "”"), periodLong = listOf("？", "！", "…", "·", "《", "》")),
        KbLang("zh-Hant", "中文(繁體)", "中国語 繁体字（ピンイン）", listOf(QWERTY1, QWERTY2, QWERTY3), compose = Compose.PINYIN,
            longPress = latinCommon, comma = "，", period = "。",
            commaLong = listOf("'", "、", "；", "：", "「", "」"), periodLong = listOf("？", "！", "…", "·", "《", "》")),
        KbLang("ko", "한국어", "韓国語", listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"),
            shiftRows = listOf("ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"),
            cased = false, compose = Compose.HANGUL),
        KbLang("ar", "العربية", "アラビア語", listOf("ضصثقفغعهخحج", "شسيبلاتنمكط", "ذءؤرىةوزظد"),
            longPress = mapOf('ا' to "أإآء", 'ي' to "ئى", 'و' to "ؤ", 'ه' to "ة", 'ك' to "گ"), longPressMulti = mapOf('ل' to listOf("لا")),
            cased = false, comma = "،", period = ".", commaLong = listOf("؛", ":", "'", "\""), periodLong = listOf("؟", "!", "…", "-", "/", "@")),
        KbLang("he", "עברית", "ヘブライ語", listOf("קראטוןםפ", "שדגכעיחלךף", "זסבהנמצתץ"),
            cased = false),
        KbLang("th", "ไทย", "タイ語", listOf("ๅ/-ภถุึคตจขช", "ๆไำพะัีรนยบลฃ", "ฟหกดเ้่าสวง", "ผปแอิืทมใฝ"),
            shiftRows = listOf("+๑๒๓๔ู฿๕๖๗๘๙", "๐\"ฎฑธํ๊ณฯญฐ,ฅ", "ฤฆฏโฌ็๋ษศซ.", "()ฉฮฺ์?ฒฬฦ"),
            cased = false),
        KbLang("hi", "हिन्दी", "ヒンディー語", listOf("ौैाीूबहगदजड", "ोे्िुपरकतचट", "ॆंमनवलसय"),
            shiftRows = listOf("औऐआईऊभङघधझढ", "ओएअइउफऱखथछठ", "ऎँणञऴळशष"),
            longPress = mapOf('र' to "ऋृ", 'ं' to "ःँ", 'न' to "ण"),
            longPressMulti = mapOf('क' to listOf("क्ष"), 'ज' to listOf("ज्ञ"), 'त' to listOf("त्र"), 'स' to listOf("श्र")),
            cased = false, period = "।", periodLong = listOf(".", "?", "!", "॥", "-", "/")),
    )

    fun byCode(code: String): KbLang? = keyboards.firstOrNull { it.code == code }

    /** Native name of any keyboard language code including the built-in ones. */
    fun nativeName(code: String) = when (code) { "ja" -> "日本語"; "en" -> "English"; else -> byCode(code)?.native ?: code }
}

/** Languages Claude can translate between (code, Japanese name, English name for the prompt). */
object TranslateLangs {
    class Lang(val code: String, val ja: String, val en: String)

    val all: List<Lang> = listOf(
        "ja" to "日本語|Japanese", "en" to "英語|English", "zh-Hans" to "中国語（簡体字）|Simplified Chinese",
        "zh-Hant" to "中国語（繁体字）|Traditional Chinese", "ko" to "韓国語|Korean", "es" to "スペイン語|Spanish",
        "fr" to "フランス語|French", "de" to "ドイツ語|German", "it" to "イタリア語|Italian", "pt" to "ポルトガル語|Portuguese",
        "pt-BR" to "ポルトガル語（ブラジル）|Brazilian Portuguese", "ru" to "ロシア語|Russian", "ar" to "アラビア語|Arabic",
        "hi" to "ヒンディー語|Hindi", "bn" to "ベンガル語|Bengali", "id" to "インドネシア語|Indonesian", "ms" to "マレー語|Malay",
        "th" to "タイ語|Thai", "vi" to "ベトナム語|Vietnamese", "tl" to "タガログ語|Tagalog (Filipino)", "tr" to "トルコ語|Turkish",
        "nl" to "オランダ語|Dutch", "sv" to "スウェーデン語|Swedish", "nb" to "ノルウェー語|Norwegian", "da" to "デンマーク語|Danish",
        "fi" to "フィンランド語|Finnish", "pl" to "ポーランド語|Polish", "cs" to "チェコ語|Czech", "sk" to "スロバキア語|Slovak",
        "uk" to "ウクライナ語|Ukrainian", "el" to "ギリシャ語|Greek", "he" to "ヘブライ語|Hebrew", "fa" to "ペルシャ語|Persian",
        "ur" to "ウルドゥー語|Urdu", "hu" to "ハンガリー語|Hungarian", "ro" to "ルーマニア語|Romanian", "bg" to "ブルガリア語|Bulgarian",
        "hr" to "クロアチア語|Croatian", "sr" to "セルビア語|Serbian", "sl" to "スロベニア語|Slovenian", "lt" to "リトアニア語|Lithuanian",
        "lv" to "ラトビア語|Latvian", "et" to "エストニア語|Estonian", "is" to "アイスランド語|Icelandic", "ga" to "アイルランド語|Irish",
        "cy" to "ウェールズ語|Welsh", "ca" to "カタルーニャ語|Catalan", "eu" to "バスク語|Basque", "gl" to "ガリシア語|Galician",
        "sq" to "アルバニア語|Albanian", "mk" to "マケドニア語|Macedonian", "bs" to "ボスニア語|Bosnian", "be" to "ベラルーシ語|Belarusian",
        "ka" to "ジョージア語|Georgian", "hy" to "アルメニア語|Armenian", "az" to "アゼルバイジャン語|Azerbaijani", "kk" to "カザフ語|Kazakh",
        "uz" to "ウズベク語|Uzbek", "ky" to "キルギス語|Kyrgyz", "tg" to "タジク語|Tajik", "tk" to "トルクメン語|Turkmen",
        "mn" to "モンゴル語|Mongolian", "ne" to "ネパール語|Nepali", "si" to "シンハラ語|Sinhala", "ta" to "タミル語|Tamil",
        "te" to "テルグ語|Telugu", "kn" to "カンナダ語|Kannada", "ml" to "マラヤーラム語|Malayalam", "mr" to "マラーティー語|Marathi",
        "gu" to "グジャラート語|Gujarati", "pa" to "パンジャーブ語|Punjabi", "or" to "オディア語|Odia", "as" to "アッサム語|Assamese",
        "my" to "ミャンマー語|Burmese", "km" to "クメール語|Khmer", "lo" to "ラオ語|Lao", "ps" to "パシュトー語|Pashto",
        "ku" to "クルド語|Kurdish", "sw" to "スワヒリ語|Swahili", "am" to "アムハラ語|Amharic", "ha" to "ハウサ語|Hausa",
        "yo" to "ヨルバ語|Yoruba", "ig" to "イボ語|Igbo", "zu" to "ズールー語|Zulu", "xh" to "コサ語|Xhosa", "af" to "アフリカーンス語|Afrikaans",
        "so" to "ソマリ語|Somali", "rw" to "キニヤルワンダ語|Kinyarwanda", "mg" to "マダガスカル語|Malagasy", "eo" to "エスペラント|Esperanto",
        "la" to "ラテン語|Latin", "jv" to "ジャワ語|Javanese", "su" to "スンダ語|Sundanese", "ceb" to "セブアノ語|Cebuano",
        "haw" to "ハワイ語|Hawaiian", "mi" to "マオリ語|Maori", "sm" to "サモア語|Samoan", "ht" to "ハイチ語|Haitian Creole",
        "lb" to "ルクセンブルク語|Luxembourgish", "mt" to "マルタ語|Maltese", "fy" to "フリジア語|Frisian", "gd" to "スコットランド・ゲール語|Scottish Gaelic",
        "yi" to "イディッシュ語|Yiddish", "ug" to "ウイグル語|Uyghur", "bo" to "チベット語|Tibetan", "sd" to "シンド語|Sindhi",
        "ny" to "チェワ語|Chichewa", "sn" to "ショナ語|Shona", "st" to "ソト語|Sesotho", "co" to "コルシカ語|Corsican",
        "yue" to "広東語|Cantonese", "ain" to "アイヌ語|Ainu", "ryu" to "沖縄語|Okinawan",
    ).map { (code, names) -> val (j, e) = names.split('|'); Lang(code, j, e) }

    fun byCode(code: String): Lang? = all.firstOrNull { it.code == code }
}
