package eu.kanade.tachiyomi.source.online.all

data class PostFile(val label: String, val links: List<String>, val seeders: Int? = null, val size: String? = null)
