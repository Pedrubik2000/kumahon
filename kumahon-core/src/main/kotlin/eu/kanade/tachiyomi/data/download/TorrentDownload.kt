package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.data.coverage.Coverage
import eu.kanade.tachiyomi.source.online.all.VolumeLabels

object TorrentDownload {
    data class Option(
        val sourceId: Long,
        val sourceName: String,
        val magnet: String,
        val volumes: List<Int>,
        val adds: List<Int>,
        val alreadyHere: List<Int>,
        val extra: List<Int>,
        val seeders: Int?,
        val size: String?,
    )

    fun options(wanted: Collection<Int>, here: Set<Int>, coverages: List<Coverage>): List<Option> {
        val want = wanted.toSet()
        return coverages.filter { it.state == Coverage.State.FOUND }.flatMap { c ->
            c.files.mapNotNull { f ->
                val magnet = f.links.firstOrNull { it.startsWith("magnet:") } ?: return@mapNotNull null
                val adds = f.volumes.filter { it in want }
                if (adds.isEmpty()) return@mapNotNull null
                Option(
                    sourceId = c.sourceId,
                    sourceName = c.sourceName,
                    magnet = magnet,
                    volumes = f.volumes.sorted(),
                    adds = adds.sorted(),
                    alreadyHere = f.volumes.filter { it !in want && it in here }.sorted(),
                    extra = f.volumes.filter { it !in want && it !in here }.sorted(),
                    seeders = f.seeders,
                    size = f.size,
                )
            }
        }.distinctBy { it.magnet }.sortedWith(

            compareBy<Option> { it.seeders == 0 }.thenByDescending { it.adds.size }
                .thenByDescending { it.seeders ?: 0 }.thenBy { it.extra.size + it.alreadyHere.size }
                .thenByDescending { FileSize.bytes(it.size) ?: 0L },
        )
    }

    data class Plan(
        val fetched: List<String>,
        val bytes: Long,
        val chapters: Boolean,
        val everything: Boolean,
        val scans: Boolean = false,
    )

    fun plan(files: List<Pair<String, Long>>, wanted: Set<Int>): Plan {
        val paths = files.map { it.first }
        val fetched = wantedFiles(paths, wanted).toSet()
        val names = paths.filter { it in fetched }.map { it.substringAfterLast('/') }
        return Plan(
            fetched = names,
            bytes = files.filter { it.first in fetched }.sumOf { it.second },
            chapters = VolumeLabels.areChapters(paths),
            everything = wanted.isNotEmpty() && fetched.size == paths.size &&
                paths.all { VolumeLabels.volumes(it.substringAfterLast('/')).isEmpty() },
            scans = names.any { VolumeLabels.scans(it) },
        )
    }

    fun wantedFiles(paths: List<String>, wanted: Set<Int>): List<String> {
        if (wanted.isEmpty()) return paths
        val numbered = paths.associateWith { VolumeLabels.volumes(it.substringAfterLast('/')) }
        if (numbered.values.all { it.isEmpty() }) return paths
        return paths.filter { p -> numbered.getValue(p).any { it in wanted } }
    }
}
