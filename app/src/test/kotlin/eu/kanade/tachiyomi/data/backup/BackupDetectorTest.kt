package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContainExactly
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Test

class BackupDetectorTest {

    // The shape of an anime source in a backup made before the anime side was removed.
    @Serializable
    private data class OldAnimeSource(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(2) val sourceId: Long,
    )

    @Serializable
    private data class OldLegacyBackup(
        @ProtoNumber(103) val backupAnimeSources: List<OldAnimeSource> = emptyList(),
    )

    // A current-format backup made before the trim: manga sources plus anime fields 501 / 503.
    @Serializable
    private data class OldBackup(
        @ProtoNumber(101) val backupSources: List<BackupSource> = emptyList(),
        @ProtoNumber(501) val backupAnime: List<OldAnimeSource> = emptyList(),
        @ProtoNumber(503) val backupAnimeSources: List<OldAnimeSource> = emptyList(),
    )

    @Test
    fun `detects Anikku legacy anime backup`() {
        val bytes = ProtoBuf.encodeToByteArray(
            OldLegacyBackup.serializer(),
            OldLegacyBackup(backupAnimeSources = listOf(OldAnimeSource("Anime source", 123L))),
        )

        BackupDetector.isLegacyBackup(bytes).shouldBeTrue()
    }

    @Test
    fun `does not classify current manga backup as legacy`() {
        val bytes = ProtoBuf.encodeToByteArray(Backup.serializer(), Backup())

        BackupDetector.isLegacyBackup(bytes).shouldBeFalse()
    }

    @Test
    fun `a backup made before the trim still decodes its manga part and ignores the anime fields`() {
        val bytes = ProtoBuf.encodeToByteArray(
            OldBackup.serializer(),
            OldBackup(
                backupSources = listOf(BackupSource("Manga source", 7L)),
                backupAnime = listOf(OldAnimeSource("Some anime", 1L)),
                backupAnimeSources = listOf(OldAnimeSource("Anime source", 123L)),
            ),
        )

        val backup = ProtoBuf.decodeFromByteArray(Backup.serializer(), bytes)

        backup.backupSources.shouldContainExactly(BackupSource("Manga source", 7L))
    }
}
