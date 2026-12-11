package kumahon.desktop

import kumahub.glossary.GlossaryTree
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SpanishFixtureTest {
    @TempDir lateinit var dir: File

    private val gloss = File("../kumahub/src/test/resources/kumahub/gloss")

    @Test fun spanishFixturesMatchWhatTheDllReturns(): Unit {
        val zips = System.getenv("KUMAHON_DICT_DIR")?.let { File(it) }
        assumeTrue(zips != null && zips.isDirectory, "set KUMAHON_DICT_DIR to a folder with JMdict_spanish.zip and sankoku8-opus-es-jp.zip")
        assumeTrue(HoshiLoader.available(), "hoshidicts_jni.dll not built: run desktop\native\build.bat")
        HoshiLoader.install(File(System.getProperty("java.io.tmpdir"), "kumahon-native-test"))
        val store = DictionaryStore(File(dir, "dictionaries"))
        try {
            store.import(File(zips, "JMdict_spanish.zip"))
            store.import(File(zips, "sankoku8-opus-es-jp.zip"))
            fun trees(vararg words: String) = words.flatMap { store.lookup(it) }.flatMap { r -> r.term.glossaries.map { GlossaryTree.parse(it.glossary) } }
            fun expected(name: String) = GlossaryTree.parse(File(gloss, "$name.json").readText())
            val shimeru = trees("締める", "絞める", "閉める", "占める", "締め")
            val results = listOf(
                "jmdict-es-goudou" to trees("合同").any { it == expected("jmdict-es-goudou") },
                "sankoku-es-shimeru" to shimeru.any { it == expected("sankoku-es-shimeru") },
                "sankoku-es-shimeru2" to shimeru.any { it == expected("sankoku-es-shimeru2") },
            )
            File(System.getenv("KUMAHON_DICT_DIR"), "spanish-fixtures.txt").writeText(results.joinToString("\n") { "${it.first} ${it.second}" })
            assertTrue(results.all { it.second }, results.toString())
        } finally {
            store.close()
        }
    }
}
