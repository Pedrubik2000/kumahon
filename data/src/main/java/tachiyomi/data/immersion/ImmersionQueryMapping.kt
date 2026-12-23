package tachiyomi.data.immersion

import tachiyomi.domain.immersion.model.ImmersionDataException
import tachiyomi.domain.immersion.model.PersistenceErrorCode
import tachiyomi.domain.immersion.model.StatsFilter

internal data class AnalyticsSqlArgs(
    val filterMediaKinds: Long,
    val mediaKinds: Collection<String>,
    val filterProfileIds: Long,
    val profileIds: Collection<String>,
    val filterLanguageTags: Long,
    val languageTags: Collection<String>,
    val filterTitleIds: Long,
    val titleIds: Collection<String>,
    val filterProvenance: Long,
    val provenanceStates: Collection<String>,
    val filterMaturity: Long,
    val maturityTiers: Collection<String>,
    val maturityAggregation: String,
)

internal fun StatsFilter.sqlArgs(): AnalyticsSqlArgs =
    AnalyticsSqlArgs(
        filterMediaKinds = mediaKinds.isNotEmpty().toLong(),
        mediaKinds = mediaKinds.map { it.name }.ifEmpty { listOf("") },
        filterProfileIds = profileIds.isNotEmpty().toLong(),
        profileIds = profileIds.ifEmpty { setOf("") },
        filterLanguageTags = languageTags.isNotEmpty().toLong(),
        languageTags = languageTags.map { it.value }.ifEmpty { listOf("") },
        filterTitleIds = titleIds.isNotEmpty().toLong(),
        titleIds = titleIds.map { it.value }.ifEmpty { listOf("") },
        filterProvenance = provenanceStates.isNotEmpty().toLong(),
        provenanceStates = provenanceStates.map { it.name }.ifEmpty { listOf("") },
        filterMaturity = maturityTiers.isNotEmpty().toLong(),
        maturityTiers = maturityTiers.map { it.name }.ifEmpty { listOf("") },
        maturityAggregation = ankiMaturityAggregation.name,
    )

internal inline fun <T> mapCorruption(subject: String, block: () -> T): T =
    try {
        block()
    } catch (error: ImmersionDataException) {
        throw error
    } catch (error: RuntimeException) {
        throw ImmersionDataException(
            PersistenceErrorCode.CORRUPT_VALUE,
            "Invalid value stored for $subject",
            error,
        )
    }

internal fun Long.toIntExact(field: String): Int =
    try {
        Math.toIntExact(this)
    } catch (error: ArithmeticException) {
        throw IllegalArgumentException("$field is outside the supported range", error)
    }

internal fun Boolean.toLong(): Long = if (this) 1 else 0
