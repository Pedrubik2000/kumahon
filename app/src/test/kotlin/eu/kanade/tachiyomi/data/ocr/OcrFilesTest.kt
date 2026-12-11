package eu.kanade.tachiyomi.data.ocr

import android.content.Context
import chimahon.ocr.OcrFileData
import chimahon.ocr.OcrTextBlock
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import java.io.File

class OcrFilesTest {

    @TempDir
    lateinit var tempDir: File

    private val json = Json { ignoreUnknownKeys = true }

    private val downloadChanges = MutableSharedFlow<Unit>()

    private val manga = mockk<Manga>(relaxed = true) {
        every { id } returns 2L
        every { ogTitle } returns "Manga"
    }
    private val source = mockk<Source>(relaxed = true) {
        every { id } returns 1L
    }

    private fun chapter(chapterId: Long) = mockk<Chapter>(relaxed = true) {
        every { id } returns chapterId
        every { name } returns "Chapter $chapterId"
        every { scanlator } returns null
        every { url } returns "/chapter/$chapterId"
    }

    private fun newManager(
        downloadProvider: DownloadProvider = mockk {
            every { findChapterDir(any(), any(), any(), any(), any()) } returns null
        },
        downloadManager: DownloadManager = mockk {
            every { isChapterDownloaded(any(), any(), any(), any(), any(), any()) } returns false
        },
        pageNames: (UniFile) -> List<String> = { emptyList() },
        onDropped: (Chapter) -> Unit = {},
        localSourceDir: () -> UniFile? = { null },
    ): OcrFiles {
        val context = mockk<Context> {
            every { filesDir } returns tempDir
        }
        val downloadCache = mockk<DownloadCache> {
            every { changes } returns downloadChanges
        }
        return OcrFiles(
            context = context,
            json = json,
            downloadManager = downloadManager,
            downloadProvider = downloadProvider,
            downloadCache = downloadCache,
            invalidationScope = CoroutineScope(Dispatchers.Unconfined),
            pageNames = pageNames,
            onDropped = onDropped,
            localSourceDir = localSourceDir,
        )
    }

    private fun block(text: String) = OcrTextBlock(
        xmin = 0.1f,
        ymin = 0.2f,
        xmax = 0.3f,
        ymax = 0.4f,
        lines = listOf(text),
        vertical = true,
    )

    private fun internalCacheFile(chapterId: Long): File {
        return File(tempDir, "ocr_cache/1/2/$chapterId.json")
    }

    @Test
    fun `internal-storage reads after the first are served from the memo without touching disk`() = runTest {
        val chapter = chapter(3L)

        newManager().apply {
            savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("page0")), language = "ja")
            savePage(manga, chapter, source, pageIndex = 1, blocks = listOf(block("page1")), language = "ja")
        }

        val downloadProvider = mockk<DownloadProvider> {
            every { findChapterDir(any(), any(), any(), any(), any()) } returns null
        }
        val manager = newManager(downloadProvider)

        assertEquals(listOf(block("page0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        internalCacheFile(3L).delete()
        assertEquals(listOf(block("page1")), manager.loadPage(manga, chapter, source, pageIndex = 1))
        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 2))

        verify(exactly = 1) { downloadProvider.findChapterDir(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `save refreshes the memo and persists to disk`() = runTest {
        val chapter = chapter(4L)
        val manager = newManager()

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("v1")), language = "ja")
        assertEquals(listOf(block("v1")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("v2")), language = "ja")
        assertEquals(listOf(block("v2")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        assertEquals(listOf(block("v2")), newManager().loadPage(manga, chapter, source, pageIndex = 0))
    }

    @Test
    fun `deleteForChapter invalidates the memo`() = runTest {
        val chapter = chapter(5L)
        val manager = newManager()

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("page0")), language = "ja")
        assertEquals(listOf(block("page0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        manager.deleteForChapter(manga, chapter, source)
        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
    }

    @Test
    fun `corrupt cache file is not clobbered by a save`() = runTest {
        val chapter = chapter(6L)
        val corruptContent = "not json {{{"
        internalCacheFile(6L).apply {
            parentFile?.mkdirs()
            writeText(corruptContent)
        }

        val manager = newManager()
        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("page0")), language = "ja")

        assertEquals(corruptContent, internalCacheFile(6L).readText())
        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
    }

    @Test
    fun `memo evicts least recently used chapters`() = runTest {
        val downloadProvider = mockk<DownloadProvider> {
            every { findChapterDir(any(), any(), any(), any(), any()) } returns null
        }
        val manager = newManager(downloadProvider)

        (1L..5L).forEach { manager.loadPage(manga, chapter(it), source, pageIndex = 0) }
        verify(exactly = 5) { downloadProvider.findChapterDir(any(), any(), any(), any(), any()) }

        manager.loadPage(manga, chapter(1L), source, pageIndex = 0)
        verify(exactly = 6) { downloadProvider.findChapterDir(any(), any(), any(), any(), any()) }
        manager.loadPage(manga, chapter(5L), source, pageIndex = 0)
        verify(exactly = 6) { downloadProvider.findChapterDir(any(), any(), any(), any(), any()) }
    }

    private fun downloadedManager(
        findChapterDir: () -> UniFile?,
        isDownloaded: () -> Boolean,
        downloadProvider: DownloadProvider = mockk {
            every { findChapterDir(any(), any(), any(), any(), any()) } answers { findChapterDir() }
        },
    ): Pair<OcrFiles, DownloadProvider> {
        val downloadManager = mockk<DownloadManager> {
            every { isChapterDownloaded(any(), any(), any(), any(), any(), any()) } answers { isDownloaded() }
        }
        return newManager(downloadProvider, downloadManager) to downloadProvider
    }

    @Test
    fun `downloaded directory chapter saves to and reads from the chapter dir`() = runTest {
        val chapter = chapter(7L)
        val chapterDirFile = File(tempDir, "downloads/Manga/Chapter 7").apply { mkdirs() }
        val chapterDir = UniFile.fromFile(chapterDirFile)!!
        val (manager, downloadProvider) = downloadedManager({ chapterDir }, { true })

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("dl0")), language = "ja")

        assertTrue(File(chapterDirFile, ".ocr_cache.json").exists())
        assertFalse(internalCacheFile(7L).exists())

        assertEquals(listOf(block("dl0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        manager.savePage(manga, chapter, source, pageIndex = 1, blocks = listOf(block("dl1")), language = "ja")
        assertEquals(listOf(block("dl1")), manager.loadPage(manga, chapter, source, pageIndex = 1))
        verify(exactly = 3) { downloadProvider.findChapterDir(any(), any(), any(), any(), any()) }

        val (coldManager, _) = downloadedManager({ chapterDir }, { true })
        assertEquals(listOf(block("dl0")), coldManager.loadPage(manga, chapter, source, pageIndex = 0))
        assertEquals(listOf(block("dl1")), coldManager.loadPage(manga, chapter, source, pageIndex = 1))
    }

    @Test
    fun `cbz chapter uses the sidecar file and never clobbers a corrupt sidecar`() = runTest {
        val chapter = chapter(9L)
        val mangaDirFile = File(tempDir, "downloads/Manga").apply { mkdirs() }
        File(mangaDirFile, "Chapter 9.cbz").createNewFile()
        val cbz = UniFile.fromFile(mangaDirFile)!!.findFile("Chapter 9.cbz")!!
        val (manager, _) = downloadedManager({ cbz }, { true })

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("cbz0")), language = "ja")

        val sidecar = File(mangaDirFile, "Chapter 9.cbz.ocr.json")
        assertTrue(sidecar.exists())
        assertEquals(listOf(block("cbz0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        val corruptContent = "not json {{{"
        sidecar.writeText(corruptContent)
        downloadChanges.emit(Unit)

        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
        manager.savePage(manga, chapter, source, pageIndex = 1, blocks = listOf(block("cbz1")), language = "ja")
        assertEquals(corruptContent, sidecar.readText())
    }

    @Test
    fun `download cache change invalidates the memo after chapter deletion and re-download`() = runTest {
        val chapter = chapter(10L)
        val chapterDirFile = File(tempDir, "downloads/Manga/Chapter 10")
        chapterDirFile.mkdirs()
        var currentDir: UniFile? = UniFile.fromFile(chapterDirFile)
        var downloaded = true
        val (manager, _) = downloadedManager({ currentDir }, { downloaded })

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("page0")), language = "ja")
        assertEquals(listOf(block("page0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        chapterDirFile.deleteRecursively()
        currentDir = null
        downloaded = false
        assertEquals(listOf(block("page0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        downloadChanges.emit(Unit)
        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))

        chapterDirFile.mkdirs()
        currentDir = UniFile.fromFile(chapterDirFile)
        downloaded = true
        downloadChanges.emit(Unit)
        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
        assertEquals(emptySet<Int>(), manager.pageIndexesOnDisk(manga, chapter, source))
    }

    @Test
    fun `pageIndexesOnDisk bypasses the memo and reflects disk truth`() = runTest {
        val chapter = chapter(12L)
        val chapterDirFile = File(tempDir, "downloads/Manga/Chapter 12")
        chapterDirFile.mkdirs()
        var currentDir: UniFile? = UniFile.fromFile(chapterDirFile)
        var downloaded = true
        val (manager, _) = downloadedManager({ currentDir }, { downloaded })

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("page0")), language = "ja")
        assertEquals(listOf(block("page0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        chapterDirFile.deleteRecursively()
        currentDir = null
        downloaded = false
        assertEquals(emptySet<Int>(), manager.pageIndexesOnDisk(manga, chapter, source))

        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
    }

    @Test
    fun `save discards the memoized base when the chapter location changes`() = runTest {
        val chapter = chapter(11L)
        val dirA = File(tempDir, "downloads/Manga/Chapter 11").apply { mkdirs() }
        val dirB = File(tempDir, "downloads-new/Manga/Chapter 11").apply { mkdirs() }
        var currentDir = dirA
        val (manager, _) = downloadedManager({ UniFile.fromFile(currentDir) }, { true })

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("a0")), language = "ja")
        assertEquals(listOf(block("a0")), manager.loadPage(manga, chapter, source, pageIndex = 0))

        currentDir = dirB
        manager.savePage(manga, chapter, source, pageIndex = 1, blocks = listOf(block("b1")), language = "ja")

        val dataB = json.decodeFromString<OcrFileData>(File(dirB, ".ocr_cache.json").readText())
        assertEquals(setOf(1), dataB.pages.keys)

        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
        assertEquals(listOf(block("b1")), manager.loadPage(manga, chapter, source, pageIndex = 1))
    }

    @Test
    fun `a save whose atomic write cannot start is not recorded as persisted`() = runTest {
        val chapter = chapter(8L)
        val cacheFile = mockk<UniFile> {
            every { openInputStream() } answers { "".byteInputStream() }
            every { name } returns ".ocr_cache.json"
            every { parentFile } returns mockk {
                every { createFile(any()) } returns null
            }
        }
        val chapterDir = mockk<UniFile> {
            every { isDirectory } returns true
            every { filePath } returns "/downloads/Manga/Chapter 8"
            every { findFile(".ocr_cache.json") } returns cacheFile
        }
        val (manager, _) = downloadedManager({ chapterDir }, { true })

        manager.savePage(manga, chapter, source, pageIndex = 0, blocks = listOf(block("page0")), language = "ja")

        assertNull(manager.loadPage(manga, chapter, source, pageIndex = 0))
        assertEquals(emptySet<Int>(), manager.pageIndexesOnDisk(manga, chapter, source))
        assertFalse(internalCacheFile(8L).exists())
    }

    private val dropped = mutableListOf<Long>()

    private fun fakeSniff(f: UniFile) = f.openInputStream().use { it.read() == 0x89 }

    private fun volumeManager(volume: UniFile, archiveNames: List<String> = emptyList()) = newManager(
        downloadProvider = mockk { every { findChapterDir(any(), any(), any(), any(), any()) } returns volume },
        downloadManager = mockk { every { isChapterDownloaded(any(), any(), any(), any(), any(), any()) } returns true },
        pageNames = { v -> if (v.isDirectory) DirectoryPages(v, ::fakeSniff).names else archiveNames },
        onDropped = { dropped += it.id },
    )

    private fun folderVolume(vararg pages: String, ocrJson: String): OcrFiles {
        val dir = File(tempDir, "vol").apply { mkdirs() }
        pages.forEach { File(dir, it).writeBytes(byteArrayOf(0x89.toByte())) }
        File(dir, ".ocr_cache.json").writeText(ocrJson)
        File(dir, "ComicInfo.xml").writeText("<ComicInfo/>")
        return volumeManager(UniFile.fromFile(dir)!!)
    }

    private fun rarVolume(archiveNames: List<String>, ocrJson: String): OcrFiles {
        val rar = File(tempDir, "vol.rar").apply { writeBytes(byteArrayOf(1)) }
        internalCacheFile(5L).apply { parentFile!!.mkdirs() }.writeText(ocrJson)
        return volumeManager(UniFile.fromFile(rar)!!, archiveNames)
    }

    private val oldFile = """{"pages":{"0":{"blocks":[],"language":"ja","version":2}},"version":2}"""

    private val sidecar get() = File(tempDir, "vol/.ocr_cache.json")

    @Test
    fun `an old OCR file of a folder whose cover moves to the front is dropped`(): Unit = runTest {
        val manager = folderVolume("000.jpeg", "001.jpeg", "!cover.jpeg", ocrJson = oldFile)

        assertNull(manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        assertFalse(sidecar.exists())
        assertEquals(listOf(5L), dropped)
    }

    @Test
    fun `an old OCR file of a folder without a cover is kept and stamped`(): Unit = runTest {
        val manager = folderVolume("000.jpeg", "001.jpeg", ocrJson = oldFile)

        assertEquals(emptyList<OcrTextBlock>(), manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        assertTrue(sidecar.readText().contains("\"order\":2"))
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun `a cover already first leaves the OCR alone though the folder holds other files`(): Unit = runTest {
        val manager = folderVolume("cover.jpeg", "p1.jpeg", "p2.jpeg", ocrJson = oldFile)

        assertEquals(emptyList<OcrTextBlock>(), manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        assertTrue(sidecar.exists())
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun `an OCR file written in the new order is kept whatever the volume holds`(): Unit = runTest {
        val manager = folderVolume("000.jpeg", "!cover.jpeg", ocrJson = oldFile.dropLast(1) + ",\"order\":2}")

        assertEquals(emptyList<OcrTextBlock>(), manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
    }

    @Test
    fun `saving into a dropped file starts a new-order file`(): Unit = runTest {
        val manager = folderVolume("000.jpeg", "!cover.jpeg", ocrJson = oldFile)

        manager.savePage(manga, chapter(5L), source, pageIndex = 1, blocks = listOf(block("x")), language = "ja")

        assertNull(manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        assertEquals(listOf(block("x")), manager.loadPage(manga, chapter(5L), source, pageIndex = 1))
        assertTrue(sidecar.readText().contains("\"order\":2"))
    }

    @Test
    fun `a rar volume's old internal OCR is dropped when it holds a cover that moves`(): Unit = runTest {
        val manager = rarVolume(listOf("a${92.toChar()}000.jpeg", "a${92.toChar()}001.jpeg", "a${92.toChar()}!cover.jpeg"), oldFile)

        assertNull(manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        assertFalse(internalCacheFile(5L).exists())
        assertEquals(listOf(5L), dropped)
    }

    @Test
    fun `a rar volume's old internal OCR is kept without a cover and a save does not restamp it first`(): Unit = runTest {
        val manager = rarVolume(listOf("000.jpeg", "001.jpeg"), oldFile)

        assertEquals(emptyList<OcrTextBlock>(), manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        manager.savePage(manga, chapter(5L), source, pageIndex = 1, blocks = listOf(block("x")), language = "ja")
        assertEquals(listOf(block("x")), manager.loadPage(manga, chapter(5L), source, pageIndex = 1))
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun `saving first into a rar volume's old internal OCR checks it before stamping`(): Unit = runTest {
        val manager = rarVolume(listOf("000.jpeg", "!cover.jpeg"), oldFile)

        manager.savePage(manga, chapter(5L), source, pageIndex = 1, blocks = listOf(block("x")), language = "ja")

        assertNull(manager.loadPage(manga, chapter(5L), source, pageIndex = 0))
        assertEquals(listOf(5L), dropped)
    }

    private val localSource = mockk<Source>(relaxed = true) {
        every { id } returns 0L
    }

    private fun localChapter(chapterId: Long, file: String) = mockk<Chapter>(relaxed = true) {
        every { id } returns chapterId
        every { name } returns file.substringBeforeLast('.')
        every { scanlator } returns null
        every { url } returns "Jibaku Shounen Hanako-kun/$file"
    }

    private fun localManager(file: String, ocrJson: String, pageNames: (UniFile) -> List<String>): OcrFiles {
        val root = File(tempDir, "local")
        File(root, "Jibaku Shounen Hanako-kun").mkdirs()
        File(root, "Jibaku Shounen Hanako-kun/$file").writeBytes(byteArrayOf(1))
        File(tempDir, "ocr_cache/0/2/7.json").apply { parentFile!!.mkdirs() }.writeText(ocrJson)
        return newManager(
            pageNames = pageNames,
            onDropped = { dropped += it.id },
            localSourceDir = { UniFile.fromFile(root) },
        )
    }

    @Test
    fun `a local rar chapter is found by its url and its old OCR with a cover is dropped`(): Unit = runTest {
        val manager = localManager("第01巻.rar", oldFile) { listOf("a/000.jpeg", "a/001.jpeg", "a/!cover.jpeg") }

        assertNull(manager.loadPage(manga, localChapter(7L, "第01巻.rar"), localSource, pageIndex = 0))
        assertFalse(File(tempDir, "ocr_cache/0/2/7.json").exists())
        assertEquals(listOf(7L), dropped)
    }

    @Test
    fun `a local rar chapter without a cover keeps its OCR and is stamped`(): Unit = runTest {
        val manager = localManager("第01巻.rar", oldFile) { listOf("a/000.jpeg", "a/001.jpeg") }

        assertEquals(emptyList<OcrTextBlock>(), manager.loadPage(manga, localChapter(7L, "第01巻.rar"), localSource, pageIndex = 0))
        assertTrue(File(tempDir, "ocr_cache/0/2/7.json").readText().contains("\"order\":2"))
    }

    @Test
    fun `an empty page list does not stamp and an epub is not checked`(): Unit = runTest {
        localManager("v1.epub", oldFile) { error("never listed") }
            .loadPage(manga, localChapter(7L, "v1.epub"), localSource, pageIndex = 0)
        assertFalse(File(tempDir, "ocr_cache/0/2/7.json").readText().contains("order"))

        localManager("v2.rar", oldFile) { emptyList() }
            .loadPage(manga, localChapter(7L, "v2.rar"), localSource, pageIndex = 0)
        assertFalse(File(tempDir, "ocr_cache/0/2/7.json").readText().contains("order"))
    }

    @Test
    fun `a page list that throws is tried once`(): Unit = runTest {
        var calls = 0
        val manager = localManager("v3.rar", oldFile) { calls++; error("unreadable") }
        val chapter = localChapter(7L, "v3.rar")

        manager.pageIndexesOnDisk(manga, chapter, localSource)
        manager.pageIndexesOnDisk(manga, chapter, localSource)

        assertEquals(1, calls)
        assertFalse(File(tempDir, "ocr_cache/0/2/7.json").readText().contains("order"))
    }
}
