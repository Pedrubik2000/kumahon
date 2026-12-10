package tachiyomi.domain.manga.interactor

import exh.metadata.sql.models.SearchMetadata
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.repository.MangaMetadataRepository

class GetFlatMetadataByIdTest {

    private val repository = mockk<MangaMetadataRepository>()

    @Test
    fun `a row left by a removed gallery source is returned as plain text, not decoded`() = runTest {
        val legacy = SearchMetadata(7, "uploader", """{"type":"exh.metadata.metadata.EHentaiSearchMetadata","gId":"1"}""", null, 1)
        coEvery { repository.getMetadataById(7) } returns legacy
        coEvery { repository.getTagsById(7) } returns emptyList()
        coEvery { repository.getTitlesById(7) } returns emptyList()

        GetFlatMetadataById(repository).await(7)?.metadata shouldBe legacy
    }

    @Test
    fun `a failing read gives null instead of crashing`() = runTest {
        coEvery { repository.getMetadataById(8) } throws IllegalStateException("bad row")

        GetFlatMetadataById(repository).await(8) shouldBe null
    }
}
