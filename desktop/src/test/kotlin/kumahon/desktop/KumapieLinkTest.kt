package kumahon.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files

class KumapieLinkTest {
    @Test
    fun `the kumapie command is read from the registry answer`() {
        val out = "\r\nHKEY_CURRENT_USER\\Software\\Classes\\kumapie\\shell\\open\\command\r\n    (Default)    REG_SZ    \"C:\\Apps\\kumapie\\kumapie.exe\" \"%1\"\r\n\r\n"
        assertEquals("\"C:\\Apps\\kumapie\\kumapie.exe\" \"%1\"", Kumapie.parseRegQuery(out))
        assertNull(Kumapie.parseRegQuery("ERROR: The system was unable to find the specified registry key or value."))
    }

    @Test
    fun `only an exe that is there counts`() {
        val dir = Files.createTempDirectory("kp").toFile()
        val exe = File(dir, "kumapie.exe").apply { writeText("") }
        assertEquals(exe, Kumapie.exeOf("\"${exe.path}\" \"%1\""))
        assertNull(Kumapie.exeOf("\"${File(dir, "gone.exe").path}\" \"%1\""))
        dir.deleteRecursively()
    }
}
