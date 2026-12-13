package io.github.claudeime

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

class Prefs(ctx: Context) {
    val sp: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(ctx)

    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun s(k: String, d: String) = sp.getString(k, d) ?: d
    private fun i(k: String, d: Int) = try { sp.getInt(k, d) } catch (_: ClassCastException) { s(k, d.toString()).toIntOrNull() ?: d }

    val theme get() = s("theme", "auto")
    val keyBorders get() = b("key_borders", true)
    val keyHeight get() = i("key_height", 100)
    val numberRow get() = b("number_row", false)
    val jaLayout get() = s("ja_layout", "12key")
    val flickOnly get() = b("flick_only", false)
    val toggleTimeout get() = i("toggle_timeout", 0)
    val flickSensitivity get() = i("flick_sensitivity", 22)
    val flickHints get() = b("flick_hints", true)
    val vibrate get() = b("vibrate", true)
    val vibrateMs get() = i("vibrate_ms", 12)
    val sound get() = b("sound", false)
    val keyPopup get() = b("key_popup", true)
    val learning get() = b("learning", true)
    val prediction get() = b("prediction", true)
    val emojiSuggest get() = b("emoji_suggest", true)
    val glide get() = b("glide", true)
    val glideTrail get() = b("glide_trail", true)
    val autocorrect get() = b("autocorrect", true)
    val autocap get() = b("autocap", true)
    val doubleSpace get() = b("double_space", true)
    val clipboard get() = b("clipboard_history", true)
    val fullWidthSpace get() = b("fullwidth_space", false)
    val spaceCursor get() = b("space_cursor", true)
    val deleteSwipe get() = b("delete_swipe", true)
    val voice get() = b("voice", true)
    val apiKey get() = s("claude_api_key", "").trim()
    val model get() = s("claude_model", "claude-opus-5-5")
    /** Keyboard background: "" (none), "image" or "video"; the file is a private copy in filesDir/bg. */
    /** "auto" (local AI when its model is installed, else Claude), "claude" or "local". */
    /** Glyph names of the top buttons, left to right; empty = default order. */
    /** Top buttons the user switched off. */
    var toolbarHidden: Set<String>
        get() = s("toolbar_hidden", "").split(',').filter { it.isNotEmpty() }.toSet()
        set(v) { sp.edit().putString("toolbar_hidden", v.joinToString(",")).apply() }

    var toolbarOrder: List<String>
        get() = s("toolbar_order", "").split(',').filter { it.isNotEmpty() }
        set(v) { sp.edit().putString("toolbar_order", v.joinToString(",")).apply() }
    val aiEngine get() = s("ai_engine", "local")
    val bgType get() = s("bg_type", "")
    val bgFile get() = s("bg_file", "")
    val bgVersion get() = try { sp.getLong("bg_version", 0L) } catch (_: ClassCastException) { 0L }
    val bgBrightness get() = i("bg_brightness", 70)
    val bgKeyOpacity get() = i("bg_key_opacity", 75)
    /** Keyboard languages the globe key cycles through ("ja", "en" + codes from Languages.keyboards). */
    val languages: Set<String> get() = sp.getStringSet("languages", null) ?: setOf("ja", "en")
    val translateModel get() = s("translate_model", "claude-haiku-5-5")
    val translateDelay get() = i("translate_delay", 600)
    var translateSource: String
        get() = s("translate_source", "auto")
        set(v) = sp.edit().putString("translate_source", v).apply()
    var translateTarget: String
        get() = s("translate_target", "en")
        set(v) = sp.edit().putString("translate_target", v).apply()
    var recentTranslateLangs: List<String>
        get() = s("recent_translate_langs", "").split(',').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("recent_translate_langs", v.distinct().take(8).joinToString(",")).apply()
    var oneHand: Int
        get() = i("one_hand_state", 0)
        set(v) = sp.edit().putInt("one_hand_state", v).apply()
    var recentEmoji: List<String>
        get() = s("recent_emoji", "").split('\u0001').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("recent_emoji", v.take(40).joinToString("\u0001")).apply()
    var lastLayout: String
        get() = s("last_layout", "")
        set(v) = sp.edit().putString("last_layout", v).apply()
}
