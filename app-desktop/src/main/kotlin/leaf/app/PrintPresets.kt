package leaf.app

import leaf.pdf.PrintFit
import leaf.pdf.PrintSides
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** A named set of print choices that can be applied in one click. Pages are never part of it: they differ every time. */
class PrintPreset(val name: String, val printer: String, val copies: Int, val fit: PrintFit, val sides: PrintSides, val blackAndWhite: Boolean)

/**
 * Print presets kept on this PC only: one small text file ([dir]/print-presets.properties), written beside and swapped in so a crash cannot
 * leave half a file. A broken file or an entry it does not understand just means fewer presets.
 */
class PrintPresetStore(private val dir: File) {
    private val file get() = File(dir, "print-presets.properties")

    @Synchronized fun list(): List<PrintPreset> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val p = Properties().also { pr -> file.inputStream().use { pr.load(it) } }
            (0 until (p.getProperty("count")?.toIntOrNull() ?: 0).coerceAtMost(MAX)).mapNotNull { i ->
                val name = p.getProperty("$i.name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PrintPreset(
                    name, p.getProperty("$i.printer") ?: "", (p.getProperty("$i.copies")?.toIntOrNull() ?: 1).coerceIn(1, 99),
                    PrintFit.entries.firstOrNull { it.name == p.getProperty("$i.fit") } ?: PrintFit.Shrink,
                    PrintSides.entries.firstOrNull { it.name == p.getProperty("$i.sides") } ?: PrintSides.One,
                    p.getProperty("$i.bw") == "true",
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Saves [preset], replacing one with the same name (ignoring case). Returns the new list. */
    @Synchronized fun save(preset: PrintPreset): List<PrintPreset> {
        val all = (list().filter { !it.name.equals(preset.name, ignoreCase = true) } + preset).takeLast(MAX)
        write(all); return all
    }

    @Synchronized fun delete(name: String): List<PrintPreset> {
        val all = list().filter { !it.name.equals(name, ignoreCase = true) }
        write(all); return all
    }

    private fun write(all: List<PrintPreset>) {
        runCatching {
            dir.mkdirs()
            val p = Properties().apply {
                setProperty("count", all.size.toString())
                all.forEachIndexed { i, x ->
                    setProperty("$i.name", x.name); setProperty("$i.printer", x.printer); setProperty("$i.copies", x.copies.toString())
                    setProperty("$i.fit", x.fit.name); setProperty("$i.sides", x.sides.name); setProperty("$i.bw", x.blackAndWhite.toString())
                }
            }
            val tmp = File(dir, "print-presets.properties.tmp")
            tmp.outputStream().use { p.store(it, "Leaf print presets") }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    companion object {
        const val MAX = 12
        fun default(): PrintPresetStore = PrintPresetStore(RecentFiles.defaultDir())
    }
}
