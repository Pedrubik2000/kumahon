package mihon.core.migration.migrations

import mihon.core.migration.Migration

val migrations: List<Migration>
    get() = listOf(
        SetupBackupCreateMigration(),
        SetupLibraryUpdateMigration(),
        // DelegateNHentaiMigration(),
        // MergedMangaRewriteMigration(),
        // LogoutFromMALMigration(),
        // MoveDOHSettingMigration(),
        // ResetRotationSettingMigration(),
        // ResetReaderSettingsMigration(),
        // DeleteOldMangaDexTracksMigration(),
        // RemoveOldReaderThemeMigration(),
        // RemoveShorterLibraryUpdatesMigration(),
        // MoveLibrarySortingSettingsMigration(),
        // RemoveShortLibraryUpdatesMigration(),
        // MoveLibraryNonCompleteSettingMigration(),
        // DeleteOldEhFavoritesDatabaseMigration(),
        // MoveSecureScreenSettingMigration(),
        // MoveCoverOnlyGridSettingMigration(),
        // MoveCatalogueCoverOnlyGridSettingMigration(),
        // MoveLatestToFeedMigration(),
        // MoveReaderTapSettingMigration(),
        // MoveSortingModeSettingsMigration(),
        // MoveSortingModeSettingMigration(),
        // AlwaysBackupMigration(),
        // ResetFilterAndSortSettingsMigration(),
        // ChangeThemeModeToUppercaseMigration(),
        // MoveReadingButtonSettingMigration(),
        // ChangeTrackingQueueTypeMigration(),
        // LogoutFromMangaDexMigration(),
        // RemoveUpdateCheckerJobsMigration(),
        // RemoveBatteryNotLowRestrictionMigration(),
        // MoveRelativeTimeSettingMigration(),
        // ClearBrokenPagePreviewCacheMigration(),
        // MoveSettingsToPrivateOrAppStateMigration(),
        // MoveCacheToDiskSettingMigration(),
        // MoveEncryptionSettingsToAppStateMigration(),
        // KMK -->
        IntegratedHentaiMigration(),
        SetupAppUpdateMigration(),
        SetupImmersionStatsJobsMigration(),
        CancelAnimeJobsMigration(),
        // KMK <--
        CategoryPreferencesCleanupMigration(),
        RemoveDuplicateReaderPreferenceMigration(),
        // KMK -->
        DisabledRepoMigration(),
        ChapterUrlHashMigration(),
        // KMK <--
    )
