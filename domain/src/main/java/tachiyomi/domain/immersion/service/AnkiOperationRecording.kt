package tachiyomi.domain.immersion.service

import kotlinx.serialization.Serializable
import tachiyomi.domain.immersion.model.AnkiOperationId
import tachiyomi.domain.immersion.model.AnkiOperationStatus
import tachiyomi.domain.immersion.model.AnkiOperationType
import tachiyomi.domain.immersion.model.SessionId
import tachiyomi.domain.immersion.model.SourceUnitId

@Serializable
data class AnkiOperationToken(
    val operationId: AnkiOperationId,
    val sessionId: SessionId?,
    val sourceUnitId: SourceUnitId?,
    val expressionHash: String,
    val normalizedExpression: String,
    val normalizedReading: String?,
    val occurredAtEpochMillis: Long = 0,
    val timezoneOffsetSeconds: Int = 0,
)

@Serializable
data class PendingAnkiOperation(
    val token: AnkiOperationToken,
    val operationType: AnkiOperationType,
    val status: AnkiOperationStatus,
    val noteId: Long?,
    val errorCode: String?,
)
