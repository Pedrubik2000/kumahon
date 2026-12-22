package eu.kanade.tachiyomi.data.mangadex

import org.jsoup.Jsoup

internal object ChapterLists {
    private val numbered = Regex("""^(?:(?:Chapter|Days?|Mission)\s+)?(\d+)(?:\.\s|:\s|\s*[-–]\s|$)""", RegexOption.IGNORE_CASE)
    private val missions = Regex("""^Missions?:\s*(\d+)\s*[–-]\s*(\d+)$""", RegexOption.IGNORE_CASE)

    fun parse(html: String, title: String): Map<Int, Int> {
        val document = Jsoup.parse(html)
        val heading = document.title().removeSuffix(" - Wikipedia")
        if (!heading.equals("List of $title chapters", ignoreCase = true)) return emptyMap()
        val result = mutableMapOf<Int, Int>()
        for (header in document.select("th[id^=vol]")) {
            val volume = header.id().removePrefix("vol").toIntOrNull() ?: continue
            if (volume <= 0 || header.text().toIntOrNull() != volume) continue
            val row = header.parent()?.nextElementSibling() ?: continue
            if (row.tagName() != "tr" || row.selectFirst("th[id^=vol]") != null) continue
            val chapters = mutableListOf<Int>()
            for (list in row.select("ol[start], ul")) {
                val start = list.attr("start").toIntOrNull()
                for ((index, item) in list.children().withIndex()) {
                    if (item.tagName() != "li") continue
                    if (start != null) {
                        if (item.hasAttr("value")) return emptyMap()
                        chapters.add(start + index)
                    } else {
                        val text = item.text()
                        val range = missions.matchEntire(text)
                        if (range != null) {
                            val first = range.groupValues[1].toIntOrNull() ?: continue
                            val last = range.groupValues[2].toIntOrNull() ?: continue
                            if (last >= first && last - first < 100) chapters.addAll(first..last)
                        } else {
                            numbered.find(text)?.groupValues?.get(1)?.toIntOrNull()?.let(chapters::add)
                        }
                    }
                }
            }
            if (chapters.isEmpty() || chapters.first() < 1 || chapters.zipWithNext().any { (a, b) -> b != a + 1 }) continue
            for (chapter in chapters) {
                if (result.put(chapter, volume) != null) return emptyMap()
            }
        }
        return result
    }

    fun fill(known: Map<Double, Int>, listed: Map<Int, Int>): Map<Double, Int> {
        val matches = mutableSetOf<Int>()
        for ((chapter, volume) in listed) {
            val existing = known[chapter.toDouble()] ?: continue
            if (existing != volume) return known
            matches.add(volume)
        }
        if (matches.size < 2) return known
        return listed.mapKeys { it.key.toDouble() } + known
    }
}
