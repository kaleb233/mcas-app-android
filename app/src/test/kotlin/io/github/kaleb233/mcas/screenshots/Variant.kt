package io.github.kaleb233.mcas.screenshots

import kotlin.math.roundToInt

enum class PhoneSize(val id: String, val widthDp: Int, val heightDp: Int) {
    Small("small", 360, 640),
    Large("large", 412, 915),
}

/** One cell of the screenshot matrix (ADR 0019): theme × language × phone size, plus a large font. */
data class Variant(val dark: Boolean, val language: String, val size: PhoneSize, val fontScale: Float = 1f) {
    val name: String =
        listOf(if (dark) "dark" else "light", language, size.id).joinToString("_") +
            if (fontScale != 1f) "_font${(fontScale * 100).roundToInt()}" else ""

    /**
     * Robolectric qualifiers in Android's order: locale with region (weekday order and date formats need one; English
     * as in Britain, like the app's spelling), width, height, night mode, density.
     */
    fun qualifiers(heightDp: Int = size.heightDp, widthDp: Int = size.widthDp): String {
        val locale = if (language == "de") "de-rDE" else "en-rGB"
        return "$locale-w${widthDp}dp-h${heightDp}dp-${if (widthDp > heightDp) "land-" else ""}${if (dark) "night" else "notnight"}-xhdpi"
    }

    override fun toString() = name

    companion object {
        val matrix: List<Variant> = buildList {
            for (dark in listOf(false, true)) {
                for (language in listOf("de", "en")) {
                    for (size in PhoneSize.entries) add(Variant(dark, language, size))
                }
            }
            add(Variant(dark = false, language = "de", size = PhoneSize.Small, fontScale = 1.3f))
            // Android 14 lets people scale text up to 200 %: nothing may be cut off or overlap even then.
            add(Variant(dark = false, language = "de", size = PhoneSize.Small, fontScale = 2f))
        }

        /** Long screens are also shot scrolled to the end – on the small phone, where content runs longest. */
        val scrolledToEnd = setOf("light_de_small", "dark_en_small", "light_de_small_font130", "light_de_small_font200")
    }
}
