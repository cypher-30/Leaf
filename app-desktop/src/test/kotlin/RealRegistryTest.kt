import leaf.app.RealRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The real registry writer (F083), on a throwaway key of its own under HKCU\Software that is deleted at the end; nothing of Leaf's or Windows'
 * is touched. Proves values holding quote marks arrive whole (the reg tool started from Java lost them), plus empty and REG_NONE values.
 */
class RealRegistryTest {
    @Test fun quotedEmptyAndNoneValuesArriveWhole() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        val key = "HKCU\\Software\\LeafRegistryTest-" + System.nanoTime().toString(36)
        try {
            val cmd = "\"C:\\Program Files\\Some Place\\Leaf.exe\" \"%1\""
            assertEquals(0, RealRegistry.run(listOf("add", "$key\\shell\\open\\command", "/ve", "/d", cmd, "/f")).first)
            assertEquals(0, RealRegistry.run(listOf("add", "$key\\SupportedTypes", "/v", ".pdf", "/d", "", "/f")).first)
            assertEquals(0, RealRegistry.run(listOf("add", "$key\\OpenWithProgids", "/v", "Leaf.PDF", "/t", "REG_NONE", "/f")).first)
            val (c, out) = RealRegistry.run(listOf("query", "$key\\shell\\open\\command", "/ve"))
            assertEquals(0, c); assertTrue(out.contains(cmd), "read back: $out")
            val (c2, out2) = RealRegistry.run(listOf("query", "$key\\SupportedTypes", "/v", ".pdf"))
            assertEquals(0, c2, out2); assertTrue(out2.contains("REG_SZ"), out2)
            val (c3, out3) = RealRegistry.run(listOf("query", "$key\\OpenWithProgids", "/v", "Leaf.PDF"))
            assertEquals(0, c3, out3); assertTrue(out3.contains("REG_NONE"), out3)
            assertEquals(5, RealRegistry.run(listOf("add", "HKLM\\Software\\LeafRegistryTest", "/ve", "/d", "x", "/f")).first, "never outside HKCU")
        } finally {
            RealRegistry.run(listOf("delete", key, "/f"))
        }
        assertTrue(RealRegistry.run(listOf("query", key)).first != 0, "the throwaway key is gone")
    }
}
