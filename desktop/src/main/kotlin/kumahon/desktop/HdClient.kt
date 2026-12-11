package kumahon.desktop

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

    fun call(fn: String, vararg args: String): String = post(JSONObject().put("m", "call").put("fn", fn).put("a", JSONArray(args.toList()).toString()))

    fun state(stored: JSONObject? = null): JSONObject? = post(JSONObject().put("m", "state").put("s", stored?.toString().orEmpty())).takeIf { it.isNotBlank() }?.let(::JSONObject)

    fun apply(state: JSONObject): JSONObject? = post(JSONObject().put("m", "apply").put("s", state.toString())).takeIf { it.isNotBlank() }?.let(::JSONObject)

    fun fs(op: String, a: String, b: String = "", c: String = ""): String = post(JSONObject().put("m", "fs").put("op", op).put("a", a).put("b", b).put("c", c))

    fun alive(): Boolean = runCatching { post(JSONObject().put("m", "fs").put("op", "stat").put("a", "/dicts").put("b", "").put("c", ""), 2000).startsWith("ok:") }.getOrDefault(false)

    fun stage(zip: File, name: String) {
        zip.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            var first = true
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                val r = fs("put", "/$name", String(buf, 0, n, Charsets.ISO_8859_1), if (first) "" else "1")
                check(r.startsWith("ok:")) { "could not stage ${zip.name}: $r" }
                first = false
            }
            if (first) check(fs("put", "/$name", "", "").startsWith("ok:")) { "could not stage ${zip.name}" }
        }
    }
}

class Engine(val client: HdClient, val hosting: Boolean)

class EngineDown(message: String) : IOException(message)

class EngineHost private constructor(private val run: (() -> Engine)?, private val log: (String) -> Unit) {
    @Volatile var engine: Engine? = null
        private set
    @Volatile var ready = false
        private set
    @Volatile var changed: () -> Unit = {}
    private val waiting = ArrayList<() -> Unit>()
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    fun whenReady(f: () -> Unit) {
        val now = synchronized(this) { if (!ready) waiting += f; ready }
        if (now) f()
    }

    fun retry() {
        val r = run ?: return
        if (!running.compareAndSet(false, true)) return
        Thread {
            try {
                engine = r()
            } catch (e: Throwable) {
                log("hachidori store: $e")
            }
            running.set(false)
            val todo = synchronized(this) { ready = true; waiting.toList().also { waiting.clear() } }
            todo.forEach { it() }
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

    fun start(data: File, port: Int = PcStore.PC_PORT, log: (String) -> Unit = { System.err.println(it) }, nativeDir: File = data): EngineHost =
        EngineHost.start(log) { engineFor(port) { PcStore(File(data, "hachidori/dicts"), dll(nativeDir)).serve(port) } }

    fun language(code: String): Pair<String, String> {
        fun text(name: String) = checkNotNull(HachidoriHost::class.java.getResourceAsStream("/hachidori/$code/$name")) { "language pack $code is missing" }.use { it.readBytes().toString(Charsets.UTF_8) }
        return text("language.json") to text("transforms.json")
    }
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
