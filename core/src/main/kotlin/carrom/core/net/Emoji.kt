package carrom.core.net

/**
 * What a player reacts with: one emoji, whichever they like. It comes from
 * another phone, so what is not exactly one is not shown.
 */
object Emoji {
    /** All there was in 0.6.0. They travel by position, so that a build from then still shows them. Never change the order. */
    val OLD = listOf("\uD83D\uDC4D", "\uD83D\uDE4F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE2D", "\uD83D\uDE21")

    /** The longest there are, families with a skin tone each, take 23. */
    private const val LONGEST = 28

    /** The first emoji in [text], or null if there is none. */
    fun first(text: String): String? {
        var i = 0
        while (i < text.length) {
            val end = after(text, i)
            if (end > i) return text.substring(i, end).takeIf { it.length <= LONGEST }
            i += Character.charCount(text.codePointAt(i))
        }
        return null
    }

    fun isOne(text: String): Boolean = first(text) == text

    /** What a message means by [face] and [emoji], or null if it is nothing to show. */
    fun read(face: Int, emoji: String): String? = if (emoji.isEmpty()) OLD.getOrNull(face) else emoji.takeIf(::isOne)

    /** Where the emoji that begins at [start] ends, or [start] if none does. */
    private fun after(text: String, start: Int): Int {
        fun at(i: Int) = if (i < text.length) text.codePointAt(i) else 0
        val c = at(start)
        if (c in '0'.code..'9'.code || c == '#'.code || c == '*'.code) {
            val key = if (at(start + 1) == EMOJI_STYLE) start + 2 else start + 1
            return if (at(key) == KEYCAP) key + 1 else start
        }
        // Flags are two letters.
        if (c in LETTERS) return if (at(start + 2) in LETTERS) start + 4 else start
        var i = start
        while (true) {
            if (!isBase(at(i))) return start
            i += Character.charCount(at(i))
            if (at(i) == EMOJI_STYLE) i++
            if (at(i) in SKIN) i += 2
            while (at(i) in TAGS) i += 2
            // Several drawn as one, like a family: only if another really follows.
            if (at(i) != JOINER || !isBase(at(i + 1))) return i
            i++
        }
    }

    private const val JOINER = 0x200D
    private const val EMOJI_STYLE = 0xFE0F
    private const val KEYCAP = 0x20E3
    private val LETTERS = 0x1F1E6..0x1F1FF
    private val SKIN = 0x1F3FB..0x1F3FF
    private val TAGS = 0xE0020..0xE007F

    /**
     * Whole blocks and not the exact list, which grows every year. A few signs
     * in them are not emoji, but each is still a single sign.
     */
    private fun isBase(c: Int): Boolean = c in 0x1F000..0x1FAFF && c !in LETTERS || BLOCKS.any { c in it }

    private val BLOCKS = listOf(
        0x2194..0x21AA, 0x231A..0x23FF, 0x24C2..0x24C2, 0x25AA..0x25FE, 0x2600..0x27BF, 0x2934..0x2935, 0x2B05..0x2B55,
    ) + listOf(0xA9, 0xAE, 0x203C, 0x2049, 0x2122, 0x2139, 0x3030, 0x303D, 0x3297, 0x3299).map { it..it }
}
