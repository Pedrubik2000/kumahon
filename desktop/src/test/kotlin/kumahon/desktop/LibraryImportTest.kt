package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LibraryImportTest {
    @TempDir lateinit var tmp: File

    private fun file(path: String, text: String = "x") = File(tmp, path).apply { parentFile.mkdirs(); writeText(text) }

    private fun rel(root: File, plan: List<Pair<File, File>>) = plan.map { it.second.relativeTo(root).invariantSeparatorsPath }

    @Test fun seriesFolderOfArchivesAndImageFoldersKeepsItsName() {
        file("pick/Frieren/Frieren v01.cbz")
        file("pick/Frieren/Vol 02/001.jpg")
        file("pick/Frieren/notes.txt")
        val root = File(tmp, "lib")
        assertEquals(setOf("Frieren/Frieren v01.cbz", "Frieren/Vol 02"), rel(root, planImport(listOf(File(tmp, "pick/Frieren")), root, "")).toSet())
    }

    @Test fun folderOfImagesIsOneVolume() {
        file("pick/Yotsuba 01/001.png")
        val root = File(tmp, "lib")
        assertEquals(listOf("Yotsuba 01/Yotsuba 01"), rel(root, planImport(listOf(File(tmp, "pick/Yotsuba 01")), root, "")))
    }

    @Test fun pickedFilesGoToTheNamedSeries() {
        val a = file("dl/Dandadan v01.cbz")
        val b = file("dl/Dandadan v02.cbz")
        val txt = file("dl/readme.txt")
        val root = File(tmp, "lib")
        file("lib/Dandadan/Dandadan v01.cbz")
        assertEquals(listOf("Dandadan/Dandadan v01.cbz", "Dandadan/Dandadan v02.cbz"), rel(root, planImport(listOf(a, b, txt), root, "Dandadan")))
        assertEquals(1, runImport(planImport(listOf(a, b), root, "Dandadan").filterNot { it.second.exists() }, root))
        assertEquals("x", File(root, "Dandadan/Dandadan v02.cbz").readText())
        assertTrue(planImport(listOf(a, b), root, "bad:name").isEmpty())
        assertTrue(planImport(listOf(a, b), root, " ").isEmpty())
    }

    @Test fun runImportCopiesAndTheLibraryShowsIt() {
        file("pick/Frieren/Frieren v01.cbz", "one")
        file("pick/Frieren/Vol 02/001.jpg", "img")
        val root = File(tmp, "lib")
        val n = runImport(planImport(listOf(File(tmp, "pick/Frieren")), root, ""), root)
        assertEquals(2, n)
        assertEquals("one", File(root, "Frieren/Frieren v01.cbz").readText())
        assertEquals("img", File(root, "Frieren/Vol 02/001.jpg").readText())
        assertTrue(File(tmp, "pick/Frieren/Frieren v01.cbz").isFile)
        assertFalse(File(root, ".importing").exists())
        assertEquals(listOf("Frieren"), listLibrary(root).map { it.name })
        assertEquals(2, listLibrary(root)[0].volumes.size)
    }

    @Test fun dotFoldersAreNotSeries() {
        file("lib/.importing/x/1.cbz")
        file("lib/A/1.cbz")
        assertEquals(listOf("A"), listLibrary(File(tmp, "lib")).map { it.name })
    }

    @Test fun seriesGuessDropsVolumeAndBrackets() {
        assertEquals("Dandadan", seriesGuess(listOf(File("x/Dandadan v01.cbz"))))
        assertEquals("葬送のフリーレン", seriesGuess(listOf(File("x/[Group] 葬送のフリーレン 第01巻.cbz"))))
        assertEquals("One Piece", seriesGuess(listOf(File("x/One Piece - Vol. 105 (2023).cbz"))))
        assertEquals("Yotsuba", seriesGuess(listOf(File("x/Yotsuba 03.zip"))))
        assertEquals("Downloads", seriesGuess(listOf(File("Downloads/01.cbz"))))
    }
}
