package mihon.core.migration.migrations

import android.app.Application
import androidx.work.WorkManager
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext

class CancelBackupJobsMigration : Migration {
    override val version: Float = Migration.ALWAYS

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val context = migrationContext.get<Application>() ?: return false
        val workManager = WorkManager.getInstance(context)
        listOf("BackupCreator", "BackupCreator:manual", "BackupRestore").forEach {
            workManager.cancelUniqueWork(it)
            workManager.cancelAllWorkByTag(it)
        }
        return true
    }
}
