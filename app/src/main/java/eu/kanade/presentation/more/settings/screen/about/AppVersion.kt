package eu.kanade.presentation.more.settings.screen.about

import android.content.Context
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.util.lang.toDateTimestampString
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import eu.kanade.tachiyomi.util.system.isPreviewBuildType
import eu.kanade.tachiyomi.util.system.toast
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.lang.withUIContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.release.interactor.GetApplicationRelease
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

suspend fun getReleaseNotes(
    context: Context,
    onAvailableUpdate: (GetApplicationRelease.Result.NewUpdate) -> Unit,
    onFinish: () -> Unit,
) {
    val updateChecker = AppUpdateChecker()
    withUIContext {
        try {
            when (val result = withIOContext { updateChecker.getReleaseNotes() }) {
                is GetApplicationRelease.Result.NewUpdate -> {
                    onAvailableUpdate(result)
                }

                else -> {}
            }
        } catch (e: Exception) {
            context.toast(e.message)
            logcat(LogPriority.ERROR, e)
        } finally {
            onFinish()
        }
    }
}

fun getVersionName(withBuildDate: Boolean): String {
    return when {
        isDebugBuildType -> {
            "Debug ${BuildConfig.COMMIT_SHA}".let {
                if (withBuildDate) {
                    "$it (${getFormattedBuildTime()})"
                } else {
                    it
                }
            }
        }

        isPreviewBuildType -> {
            "Beta r${BuildConfig.COMMIT_COUNT}".let {
                if (withBuildDate) {
                    "$it (${BuildConfig.COMMIT_SHA}, ${getFormattedBuildTime()})"
                } else {
                    "$it (${BuildConfig.COMMIT_SHA})"
                }
            }
        }

        else -> {
            "Stable ${BuildConfig.VERSION_NAME}".let {
                if (withBuildDate) {
                    "$it (${getFormattedBuildTime()})"
                } else {
                    it
                }
            }
        }
    }
}

internal fun getFormattedBuildTime(): String {
    return try {
        LocalDateTime.ofInstant(
            Instant.parse(BuildConfig.BUILD_TIME),
            ZoneId.systemDefault(),
        )
            .toDateTimestampString(
                UiPreferences.dateFormat(
                    Injekt.get<UiPreferences>().dateFormat().get(),
                ),
            )
    } catch (_: Exception) {
        BuildConfig.BUILD_TIME
    }
}
