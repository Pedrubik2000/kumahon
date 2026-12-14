package eu.kanade.tachiyomi.data.download

object FileSize {
    private val size = Regex("""(?<![A-Za-z0-9_.,])(\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:[.,]\d+)?)\s*([KMGT])i?B(?![A-Za-z])""", RegexOption.IGNORE_CASE)
    private val thousands = Regex("""\d{1,3}(?:,\d{3})+(?:\.\d+)?""")

    fun find(text: String?): String? = text?.let { size.find(it)?.value }

    fun bytes(text: String?): Long? {
        val m = size.find(text ?: return null) ?: return null
        val g = m.groupValues[1]
        val n = (if (thousands.matches(g)) g.replace(",", "") else g.replace(',', '.')).toDoubleOrNull() ?: return null
        return (n * Math.pow(1024.0, "KMGT".indexOf(m.groupValues[2].uppercase()) + 1.0)).toLong()
    }
}
