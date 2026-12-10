package eu.kanade.presentation.more.stats

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.immersion.model.MaturityTier
import tachiyomi.domain.immersion.model.ProvenanceState

class StatsFilterSelectionTest {

    @Test
    fun `unknown persisted values fail closed instead of widening to all`() {
        setOf("FUTURE_MATURITY")
            .decodePersistedStatsFilterSelection(MaturityTier.UNAVAILABLE) shouldBe
            setOf(MaturityTier.UNAVAILABLE)
        setOf("FUTURE_PROVENANCE")
            .decodePersistedStatsFilterSelection(ProvenanceState.UNAVAILABLE) shouldBe
            setOf(ProvenanceState.UNAVAILABLE)
    }

    @Test
    fun `empty and partially decodable persisted values keep their intended scope`() {
        emptySet<String>()
            .decodePersistedStatsFilterSelection(MaturityTier.UNAVAILABLE) shouldBe emptySet()
        setOf(MaturityTier.MATURE.name, "FUTURE_MATURITY")
            .decodePersistedStatsFilterSelection(MaturityTier.UNAVAILABLE) shouldBe
            setOf(MaturityTier.MATURE)
        setOf(ProvenanceState.PARTIAL.name)
            .decodePersistedStatsFilterSelection(ProvenanceState.UNAVAILABLE) shouldBe
            setOf(ProvenanceState.PARTIAL)
    }
}
