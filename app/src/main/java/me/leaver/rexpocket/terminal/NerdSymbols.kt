package me.leaver.rexpocket.terminal

import android.content.res.AssetManager
import android.graphics.Typeface

/**
 * The icons a terminal font lacks. Programs draw file and folder icons with Nerd Fonts' private-use
 * characters (Rex 1.1.0's File browser: U+F07B for a folder, U+F016 for a file); the system
 * monospace has none of them, so they were missing-glyph boxes. The symbols-only Nerd Font is
 * bundled for those cells: Nerd Fonts 3.4.0 at commit fa7b8599 (the catalog's), file
 * `patched-fonts/NerdFontsSymbolsOnly/SymbolsNerdFontMono-Regular.ttf`, SHA-256 f0f624d9…9561c60,
 * under the MIT licence in `assets/licenses/NerdFontsSymbolsOnly-LICENSE`.
 */
internal object NerdSymbols {
    const val ASSET = "fonts/SymbolsNerdFontMono-Regular.ttf"

    @Volatile private var face: Typeface? = null

    /** Read from the APK once, the first time a cell needs it. */
    fun typeface(assets: AssetManager): Typeface =
        face ?: synchronized(this) { face ?: Typeface.createFromAsset(assets, ASSET).also { face = it } }

    /** Unicode's private-use areas: the BMP's, where most Nerd Font icons are, and planes 15 and 16. */
    fun isPrivateUse(point: Int): Boolean =
        point in 0xE000..0xF8FF || point in 0xF0000..0xFFFFD || point in 0x100000..0x10FFFD
}
