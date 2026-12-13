package kumahon.desktop

import io.github.pedrubik2000.hachidori.PcRemote
import io.github.pedrubik2000.hachidori.PcShared
import io.github.pedrubik2000.hachidori.PcStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class HdClient(private val port: Int = PcStore.PC_PORT) {
    private fun post(body: JSONObject, readTimeout: Int = 300_000): String {
        val c = URL("http://127.0.0.1:$port/hd/call").openConnection() as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = readTimeout
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val text = (if (c.responseCode == 200) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        if (c.responseCode != 200) throw IOException("dictionary store answered ${c.responseCode}: $text")
        return text
    }

    fun lookup(text: String, maxResults: Int, scanLength: Int, language: String, dictionaries: List<String>): String =
        post(JSONObject().put("m", "lookup").put("text", text).put("maxResults", maxResults).put("scanLength", scanLength).put("language", language).put("dictionaries", JSONArray(dictionaries)))

    fun styles(): String = post(JSONObject().put("m", "styles"))

    fun list(): JSONArray = JSONArray(post(JSONObject().put("m", "list")))

    fun import(path: String): JSONObject = JSONObject(post(JSONObject().put("m", "import").put("path", path)))

    fun remove(folder: String): Boolean = post(JSONObject().put("m", "remove").put("folder", folder)).toBoolean()

    fun setEnabled(folder: String, on: Boolean): Boolean = post(JSONObject().put("m", "setEnabled").put("folder", folder).put("on", on)).toBoolean()

    fun setOrder(folders: List<String>): Boolean = post(JSONObject().put("m", "setOrder").put("folders", JSONArray(folders))).toBoolean()

    fun media(dictionary: String, path: String): ByteArray? {
        val c = URL("http://127.0.0.1:$port/hd/media").openConnection() as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = 60_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write(JSONObject().put("dictionary", dictionary).put("path", path).toString().toByteArray(Charsets.UTF_8)) }
        return if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
    }

    fun alive(): Boolean = runCatching {
        val c = URL("http://127.0.0.1:$port/hd/call").openConnection() as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = 2000
        c.requestMethod = "POST"
        c.doOutput = true
        c.outputStream.use { it.write("""{"m":"ping"}""".toByteArray()) }
        c.responseCode > 0
    }.getOrDefault(false)
}

class Engine(val client: HdClient, val hosting: Boolean)

class EngineDown(message: String) : IOException(message)

class EngineHost private constructor(private val run: (() -> Engine)?, private val log: (String) -> Unit) {
    @Volatile var engine: Engine? = null
        private set
    @Volatile var ready = false
        private set
    @Volatile var changed: () -> Unit = {}
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    fun retry() {
        val r = run ?: return
        if (engine?.hosting == true) return
        if (!running.compareAndSet(false, true)) return
        Thread {
            try {
                engine = r()
            } catch (e: Throwable) {
                log("hachidori store: $e")
            }
            running.set(false)
            ready = true
            if (engine != null) changed()
        }.apply { isDaemon = true; name = "hachidori-start"; start() }
    }

    companion object {
        fun of(engine: Engine?) = EngineHost(null) {}.also { it.engine = engine; it.ready = true }

        fun start(log: (String) -> Unit, run: () -> Engine): EngineHost = EngineHost(run, log).also { it.retry() }
    }
}

object HachidoriHost {
    private const val RESOURCE = "/native/hachidori_native.dll"

    fun available(): Boolean = HachidoriHost::class.java.getResource(RESOURCE) != null

    fun dll(dir: File): File = extractNative(dir, RESOURCE, "hachidori_native", "copy hachidori_native.dll from C:/dojo/work/hachidori-native/build-win")

    fun languages(dir: File): File {
        val root = File(dir, "hachidori-languages")
        for (name in listOf("language.json", "transforms.json")) {
            val bytes = checkNotNull(HachidoriHost::class.java.getResourceAsStream("/hachidori/ja/$name")) { "language pack ja is missing" }.use { it.readBytes() }
            val f = File(root, "ja/$name")
            if (!f.isFile || !f.readBytes().contentEquals(bytes)) {
                f.parentFile.mkdirs()
                val part = File.createTempFile("lang-", ".part", f.parentFile)
                part.writeBytes(bytes)
                Files.move(part.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        return root
    }

    fun engineFor(port: Int, hostIt: () -> Unit): Engine {
        val client = HdClient(port)
        if (client.alive()) return Engine(client, hosting = false)
        try {
            hostIt()
        } catch (e: Exception) {
            if (client.alive()) return Engine(client, hosting = false)
            throw e
        }
        return Engine(client, hosting = true)
    }

    fun start(data: File, port: Int = PcStore.PC_PORT, log: (String) -> Unit = { System.err.println(it) }, nativeDir: File = data, dicts: File = PcStore.defaultDir(), store: File = storeFor(dicts)): EngineHost {
        return EngineHost.start(log) {
            engineFor(port) {
                val s = backend(data, port, dicts, nativeDir, log, store)
                if (s.local == null) runCatching { s.state(null) }.onFailure { log("store takeover: $it") }
                if (s.local == null) throw IOException("port $port is hosted by the other app")
            }
        }
    }

    private val shared = HashMap<Pair<File, Int>, PcShared>()

    fun storeFor(dicts: File): File = if (dicts.absoluteFile == PcStore.defaultDir().absoluteFile) PcStore.dictionariesDir() else dicts

    @Synchronized fun backend(data: File, port: Int = PcStore.PC_PORT, dicts: File = PcStore.defaultDir(), nativeDir: File = data, log: (String) -> Unit = { System.err.println(it) }, store: File = storeFor(dicts)): PcShared =
        shared.getOrPut(dicts.absoluteFile to port) {
            if (!PcRemote(port).alive()) runCatching { DictMigration.migrate(File(data, "hachidori/dicts"), store) }.onFailure { log("dictionary move: $it") }
            PcShared(dicts, port, { log("store: $it") }) { PcStore(store, dll(nativeDir), languages = languages(nativeDir)) }
        }

    @Synchronized fun close() { shared.values.forEach { it.close() }; shared.clear() }
}

fun extractNative(dir: File, resource: String, base: String, hint: String): File {
    val bytes = checkNotNull(HachidoriHost::class.java.getResourceAsStream(resource)) { "$base.dll is not packaged: $hint" }.use { it.readBytes() }
    val tag = MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }
    val file = File(dir, "native/$base-$tag.dll")
    if (file.exists() && file.length() == bytes.size.toLong()) return file
    file.parentFile.mkdirs()
    val part = File.createTempFile("$base-", ".part", file.parentFile)
    part.writeBytes(bytes)
    try {
        Files.move(part.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (e: Exception) {
        part.delete()
        if (!(file.exists() && file.length() == bytes.size.toLong())) throw e
    }
    return file
}
