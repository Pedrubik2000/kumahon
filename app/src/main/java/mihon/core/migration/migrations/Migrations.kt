package mihon.core.migration.migrations

import mihon.core.migration.Migration

val migrations: List<Migration>
    get() = listOf(
        SetupLibraryUpdateMigration(),
        SetupAppUpdateMigration(),
        SetupImmersionStatsJobsMigration(),
        DeleteAnimeDatabaseMigration(),
        CancelBackupJobsMigration(),
    )
