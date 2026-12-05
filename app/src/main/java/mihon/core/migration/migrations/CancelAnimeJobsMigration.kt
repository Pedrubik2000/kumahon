package mihon.core.migration.migrations

import android.app.Application
import eu.kanade.tachiyomi.util.system.workManager
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext

/** The anime side is gone (trim step 1): cancel its jobs that older installs scheduled, which would fail on every run. */
class CancelAnimeJobsMigration : Migration {
    override val version: Float = Migration.ALWAYS

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val wm = (migrationContext.get<Application>() ?: return false).workManager
        listOf("AnimeLibraryUpdate", "AnimeLibraryUpdate-auto", "AnimeLibraryUpdate-manual", "DelayedAnimeTrackingUpdate", "AnimeDownloader", "AnimeMetadataUpdate", "EHBackgroundUpdater", "SyncDataJob", "SyncDataJob:auto", "SyncDataJob:manual", "ExtensionUpdate")
            .forEach { wm.cancelAllWorkByTag(it); wm.cancelUniqueWork(it) }
        return true
    }
}
