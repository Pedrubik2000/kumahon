package kumahon.desktop

import io.github.pedrubik2000.hachidori.PcStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File

object HdTest {
    lateinit var client: HdClient

    private val tmp = File(System.getProperty("java.io.tmpdir"), "kumahon-native-test")

    fun native() = assumeTrue(HachidoriHost.available(), "hachidori_native.dll is not packaged")

    fun store(dir: File, fake: List<Pair<String, List<String>>> = emptyList(), hosting: Boolean = true): DictionaryStore {
        native()
        val dicts = File(dir, "hachidori/dicts").apply { mkdirs() }
        val list = JSONArray()
        for ((name, types) in fake) {
            File(dicts, name).mkdirs()
            val counts = JSONObject().put("terms", JSONObject().put("total", if ("term" in types) 1 else 0))
                .put("termMeta", JSONObject().put("freq", if ("frequency" in types) 1 else 0).put("pitch", if ("pitch" in types) 1 else 0))
                .put("kanji", JSONObject().put("total", if ("kanji" in types) 1 else 0))
            File(dicts, "$name/index.json").writeText(JSONObject().put("title", name).put("counts", counts).toString())
            list.put(JSONObject().put("folder", name).put("title", name).put("enabled", true)
                .put("terms", if ("term" in types) 1 else 0).put("freq", if ("frequency" in types) 1 else 0).put("pitch", if ("pitch" in types) 1 else 0).put("kanji", if ("kanji" in types) 1 else 0))
        }
        if (fake.isNotEmpty()) File(dicts, "dictionaries.json").writeText(list.toString())
        val server = PcStore(dicts, HachidoriHost.dll(tmp), languages = HachidoriHost.languages(tmp)).serve(0)
        client = HdClient(server.address.port)
        return DictionaryStore(File(dir, "hachidori"), EngineHost.of(Engine(client, hosting)), File(dir, "dictionaries"))
    }

    fun names(vararg n: String) = n.map { it to listOf("term") }
}
