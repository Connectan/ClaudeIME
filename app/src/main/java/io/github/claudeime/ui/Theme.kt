package io.github.claudeime.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color

/** Claude-inspired palettes: warm ivory, slate dark, terracotta clay, and oat. */
data class Palette(
    val name: String,
    val bg: Int,
    val key: Int,
    val keyPressed: Int,
    val func: Int,
    val funcPressed: Int,
    val text: Int,
    val subText: Int,
    val accent: Int,
    val accentPressed: Int,
    val onAccent: Int,
    val border: Int,
    val shadow: Int,
    val candText: Int,
    val candHighlight: Int,
    val candHighlightText: Int,
    val popup: Int,
    val popupText: Int,
    val divider: Int,
    val composingBg: Int,
    val dark: Boolean,
) {
    var keyBorders: Boolean = true
}

/**
 * The same palette laid over a photo / video background: the strips become a light scrim and the keys
 * translucent ([keyOpacity] 0..1), so the picture shows through while labels stay readable.
 */
fun Palette.overMedia(keyOpacity: Float): Palette {
    fun a(c: Int, f: Float) = Color.argb((Color.alpha(c) * f.coerceIn(0f, 1f)).toInt(), Color.red(c), Color.green(c), Color.blue(c))
    val k = keyOpacity.coerceIn(0.2f, 1f)
    return copy(
        bg = a(bg, 0.35f), key = a(key, k), keyPressed = a(keyPressed, minOf(1f, k + 0.15f)),
        func = a(func, k), funcPressed = a(funcPressed, minOf(1f, k + 0.15f)), border = a(border, k), shadow = a(shadow, k),
    ).also { it.keyBorders = keyBorders }
}

object Themes {
    private fun c(s: String) = Color.parseColor(s)

    val ivory = Palette(
        "ivory", bg = c("#EFECE3"), key = c("#FFFFFF"), keyPressed = c("#E8E4D8"), func = c("#E3DFD3"), funcPressed = c("#D3CEBF"),
        text = c("#141413"), subText = c("#73726C"), accent = c("#D97757"), accentPressed = c("#C6613F"), onAccent = c("#FFFFFF"),
        border = c("#DAD6C8"), shadow = c("#1F000000"), candText = c("#262624"), candHighlight = c("#F6E1D7"), candHighlightText = c("#8A3A1E"),
        popup = c("#FFFFFF"), popupText = c("#141413"), divider = c("#DAD6C8"), composingBg = c("#F6E1D7"), dark = false,
    )
    val slate = Palette(
        "slate", bg = c("#1F1E1D"), key = c("#353432"), keyPressed = c("#4A4946"), func = c("#2A2927"), funcPressed = c("#3E3D3A"),
        text = c("#FAF9F5"), subText = c("#A6A39A"), accent = c("#D97757"), accentPressed = c("#E58D6F"), onAccent = c("#FFFFFF"),
        border = c("#45443F"), shadow = c("#40000000"), candText = c("#F0EEE6"), candHighlight = c("#4A2B1F"), candHighlightText = c("#F3B49B"),
        popup = c("#3E3D3A"), popupText = c("#FAF9F5"), divider = c("#3A3936"), composingBg = c("#4A2B1F"), dark = true,
    )
    val clay = Palette(
        "clay", bg = c("#C96442"), key = c("#FAF6F0"), keyPressed = c("#EADFD2"), func = c("#E9D9C9"), funcPressed = c("#D9C5B1"),
        text = c("#2B1A12"), subText = c("#8C6A58"), accent = c("#2E2D2B"), accentPressed = c("#45443F"), onAccent = c("#FAF9F5"),
        border = c("#B5583A"), shadow = c("#30000000"), candText = c("#FFF7F0"), candHighlight = c("#E58D6F"), candHighlightText = c("#FFFFFF"),
        popup = c("#FAF6F0"), popupText = c("#2B1A12"), divider = c("#E08B6D"), composingBg = c("#F6E1D7"), dark = false,
    )
    val oat = Palette(
        "oat", bg = c("#E3DACC"), key = c("#F5F0E6"), keyPressed = c("#E0D6C4"), func = c("#D3C8B4"), funcPressed = c("#C4B79F"),
        text = c("#3D3D3A"), subText = c("#7D776A"), accent = c("#BD5D3A"), accentPressed = c("#A44F30"), onAccent = c("#FFFFFF"),
        border = c("#CFC4AF"), shadow = c("#1F000000"), candText = c("#3D3D3A"), candHighlight = c("#EBCFC0"), candHighlightText = c("#7A3519"),
        popup = c("#F5F0E6"), popupText = c("#3D3D3A"), divider = c("#CFC4AF"), composingBg = c("#EBCFC0"), dark = false,
    )

    fun resolve(ctx: Context, name: String, borders: Boolean): Palette {
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val p = when (name) {
            "light" -> ivory
            "dark" -> slate
            "clay" -> clay
            "oat" -> oat
            else -> if (night) slate else ivory
        }.copy()
        p.keyBorders = borders
        return p
    }
}
