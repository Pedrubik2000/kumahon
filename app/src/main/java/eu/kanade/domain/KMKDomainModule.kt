package eu.kanade.domain

import chimahon.anki.AnkiDroidInventoryProvider
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.sync.SyncPreferences
import mihon.feature.stats.indexing.ImmersionIndexJob
import mihon.feature.stats.indexing.SqlImmersionIndexExclusionPolicy
import mihon.feature.stats.legacy.LegacyStatsImporter
import mihon.feature.stats.repair.ImmersionRepairJob
import mihon.feature.stats.rollup.ImmersionRollupJob
import tachiyomi.data.immersion.SqlDelightImmersionRepository
import tachiyomi.data.libraryUpdateError.LibraryUpdateErrorRepositoryImpl
import tachiyomi.data.libraryUpdateErrorMessage.LibraryUpdateErrorMessageRepositoryImpl
import tachiyomi.domain.immersion.model.AnkiOperationEvent
import tachiyomi.domain.immersion.model.ExposureEvent
import tachiyomi.domain.immersion.repository.FeatureFlaggedImmersionRecorderRepository
import tachiyomi.domain.immersion.repository.ImmersionAnalyticsRepository
import tachiyomi.domain.immersion.repository.ImmersionAnkiRepository
import tachiyomi.domain.immersion.repository.ImmersionGoalRepository
import tachiyomi.domain.immersion.repository.ImmersionIndexRepository
import tachiyomi.domain.immersion.repository.ImmersionLegacyImportRepository
import tachiyomi.domain.immersion.repository.ImmersionMaintenanceRepository
import tachiyomi.domain.immersion.repository.ImmersionRecorderRepository
import tachiyomi.domain.immersion.repository.ImmersionStatsRepository
import tachiyomi.domain.immersion.repository.NoOpImmersionRecorderRepository
import tachiyomi.domain.immersion.service.AnkiInventoryProvider
import tachiyomi.domain.immersion.service.AnkiInventorySynchronizer
import tachiyomi.domain.immersion.service.DefaultSourceTextNormalizer
import tachiyomi.domain.immersion.service.ImmersionAnalyticsService
import tachiyomi.domain.immersion.service.ImmersionDeviceIdProvider
import tachiyomi.domain.immersion.service.ImmersionEventPersistenceObserver
import tachiyomi.domain.immersion.service.ImmersionExportService
import tachiyomi.domain.immersion.service.ImmersionIndexExclusionPolicy
import tachiyomi.domain.immersion.service.ImmersionIndexingEngine
import tachiyomi.domain.immersion.service.ImmersionReindexController
import tachiyomi.domain.immersion.service.ImmersionRepairScheduler
import tachiyomi.domain.immersion.service.ImmersionStatsDiagnosticsStore
import tachiyomi.domain.immersion.service.ImmersionStatsPreferences
import tachiyomi.domain.immersion.service.PreferenceImmersionStatsDiagnosticsPersistence
import tachiyomi.domain.immersion.service.SourceTextNormalizer
import tachiyomi.domain.libraryUpdateError.interactor.DeleteLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.interactor.InsertLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.repository.LibraryUpdateErrorRepository
import tachiyomi.domain.libraryUpdateErrorMessage.interactor.InsertLibraryUpdateErrorMessages
import tachiyomi.domain.libraryUpdateErrorMessage.repository.LibraryUpdateErrorMessageRepository
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addFactory
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get

class KMKDomainModule : InjektModule {

    override fun InjektRegistrar.registerInjectables() {
        // Immersion statistics -->
        addSingletonFactory { ImmersionStatsPreferences(get()) }
        addSingletonFactory {
            ImmersionStatsDiagnosticsStore(
                PreferenceImmersionStatsDiagnosticsPersistence(get()),
            )
        }
        addSingletonFactory {
            SqlDelightImmersionRepository(
                handler = get(),
                onAllStatsReset = { get<ImmersionStatsDiagnosticsStore>().clear() },
            )
        }
        addSingletonFactory { NoOpImmersionRecorderRepository() }

        // Capture is gated here rather than at each call site, so a disabled
        // feature cannot write to the database from any code path.
        addSingletonFactory<ImmersionRecorderRepository> {
            val preferences = get<ImmersionStatsPreferences>()
            FeatureFlaggedImmersionRecorderRepository(
                delegate = get<SqlDelightImmersionRepository>(),
                disabledDelegate = get<NoOpImmersionRecorderRepository>(),
                isEnabled = { preferences.captureEnabled().get() },
                diagnostics = get(),
            )
        }
        addSingletonFactory<ImmersionIndexRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory<ImmersionLegacyImportRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory<ImmersionStatsRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory<ImmersionAnalyticsRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory<ImmersionMaintenanceRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory<ImmersionGoalRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory<ImmersionAnkiRepository> { get<SqlDelightImmersionRepository>() }
        addSingletonFactory { ImmersionAnalyticsService(get(), get()) }
        addSingletonFactory { ImmersionExportService(get(), get()) }
        addSingletonFactory<AnkiInventoryProvider> { AnkiDroidInventoryProvider(get()) }
        addSingletonFactory { AnkiInventorySynchronizer(get(), get()) }
        addSingletonFactory<SourceTextNormalizer> { DefaultSourceTextNormalizer() }
        addSingletonFactory<ImmersionIndexExclusionPolicy> {
            SqlImmersionIndexExclusionPolicy(get())
        }
        addSingletonFactory {
            ImmersionIndexingEngine(
                repository = get(),
                normalizer = get(),
                exclusionPolicy = get(),
            )
        }
        addSingletonFactory { ImmersionReindexController(get(), get()) }
        addSingletonFactory {
            LegacyStatsImporter(
                application = get(),
                repository = get(),
                getManga = get(),
                dictionaryPreferences = get(),
                sourceManager = get(),
            )
        }
        // Immersion statistics <--


        addSingletonFactory<LibraryUpdateErrorMessageRepository> { LibraryUpdateErrorMessageRepositoryImpl(get()) }
        addFactory { InsertLibraryUpdateErrorMessages(get()) }

        addSingletonFactory<LibraryUpdateErrorRepository> { LibraryUpdateErrorRepositoryImpl(get()) }
        addFactory { DeleteLibraryUpdateErrors(get()) }
        addFactory { InsertLibraryUpdateErrors(get()) }
    }
}
