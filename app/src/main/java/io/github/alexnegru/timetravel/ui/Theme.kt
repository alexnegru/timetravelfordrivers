package io.github.alexnegru.timetravel.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import io.github.alexnegru.timetravel.R

/** One set of colours. The look follows navigation apps: soft surfaces, round shapes, a sky blue accent. */
class Scheme(
    val bg: Int, val card: Int, val text: Int, val dim: Int, val faint: Int, val track: Int,
    /** Accent for text and lines. */
    val accent: Int,
    /** Fill of the main button, and the text colour on it. */
    val fill: Int, val onFill: Int,
    /** Time saved and time lost. */
    val save: Int, val lose: Int,
) {
    companion object {
        val LIGHT = Scheme(
            bg = 0xFFF3F5F8.toInt(), card = 0xFFFFFFFF.toInt(), text = 0xFF1D2733.toInt(),
            dim = 0xFF5F6B7A.toInt(), faint = 0xFF9AA5B1.toInt(), track = 0xFFE1E6EC.toInt(),
            accent = 0xFF0A93E8.toInt(), fill = 0xFF33CCFF.toInt(), onFill = 0xFF0B2233.toInt(),
            save = 0xFF0A93E8.toInt(), lose = 0xFFE8590C.toInt(),
        )
        val DARK = Scheme(
            bg = 0xFF141C26.toInt(), card = 0xFF1F2A37.toInt(), text = 0xFFFFFFFF.toInt(),
            dim = 0xFFA9B6C4.toInt(), faint = 0xFF6E7C8C.toInt(), track = 0xFF2E3B4A.toInt(),
            accent = 0xFF33CCFF.toInt(), fill = 0xFF33CCFF.toInt(), onFill = 0xFF0B2233.toInt(),
            save = 0xFF33CCFF.toInt(), lose = 0xFFFF9A5C.toInt(),
        )
    }
}

object Palette {
    /** The scheme of the app screens. It follows the dark mode setting of the phone. */
    var s: Scheme = Scheme.DARK
        private set

    fun follow(config: Configuration) {
        val night = config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        s = if (night) Scheme.DARK else Scheme.LIGHT
    }
}

/** Rubik, a round sans serif font (SIL Open Font License). */
object Fonts {
    private var regular: Typeface? = null
    private var medium: Typeface? = null
    private var bold: Typeface? = null

    fun regular(c: Context): Typeface = regular ?: load(c, 400, Typeface.DEFAULT).also { regular = it }
    fun medium(c: Context): Typeface = medium ?: load(c, 500, Typeface.DEFAULT_BOLD).also { medium = it }
    fun bold(c: Context): Typeface = bold ?: load(c, 700, Typeface.DEFAULT_BOLD).also { bold = it }

    // Rubik is one variable font file in assets/. Each weight is an instance of
    // it. If the file cannot load, the app uses the system font.
    private fun load(c: Context, weight: Int, fallback: Typeface): Typeface =
        runCatching {
            Typeface.Builder(c.applicationContext.assets, "fonts/rubik.ttf")
                .setFontVariationSettings("'wght' $weight")
                .setWeight(weight)
                .build()
        }.getOrDefault(fallback)
}
