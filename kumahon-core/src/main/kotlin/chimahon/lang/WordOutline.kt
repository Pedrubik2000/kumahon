package chimahon.lang

object WordOutline {
    val COLOURS = mapOf("u" to 0xFFD32F2F.toInt(), "d" to 0xFF2E7D32.toInt(), "b" to 0xFF1565C0.toInt())

    fun skipped(text: String, shortSide: Float): Boolean {
        val t = text.filterNot { it.isWhitespace() }
        return shortSide < 0.02f || (t.length <= 3 && t.all { it in '぀'..'ヿ' })
    }

    fun pick(states: Collection<String>): String? = listOf("u", "d", "b").firstOrNull { it in states }

    fun perText(texts: List<String>, rows: List<Triple<Int, Int, String>>): List<String?> {
        var at = 0
        return texts.map { t ->
            val end = at + t.length
            val s = rows.filter { (start, len) -> start < end && start + len > at }.map { it.third }
            at = end + 1
            pick(s)
        }
    }
}
