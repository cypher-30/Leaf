package leaf.pdf.jvm

import leaf.pdf.DocumentKind
import leaf.pdf.PdfAResult
import leaf.pdf.SpellLanguage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Helper programs Leaf runs as separate processes (never linked into it): qpdf, Ghostscript, ghostxps, hunspell and DjVuLibre come with the app in its
 * resources folder; LibreOffice and Calibre are used when the person already has them. Everything is local and offline.
 */
internal object ExternalTools {
    class Run(val code: Int, val output: String, val timedOut: Boolean)

    /** The folder holding qpdf, gs, xps, hunspell and djvu: LEAF_TOOLS, the packaged app's resources, or the project's libs folder when running from source. */
    fun root(): File? {
        val cands = ArrayList<File>()
        System.getenv("LEAF_TOOLS")?.let { cands += File(it) }
        System.getProperty("compose.application.resources.dir")?.let { cands += File(it, "tools") }
        var d: File? = File("").absoluteFile; var n = 0
        while (d != null && n < 5) { cands += File(d, "libs/resources/common/tools"); d = d.parentFile; n++ }
        return cands.firstOrNull { it.isDirectory }
    }
    fun find(rel: String): File? = root()?.let { File(it, rel) }?.takeIf { it.isFile }

    fun soffice(): File? = listOfNotNull(System.getenv("LEAF_SOFFICE"), "C:/Program Files/LibreOffice/program/soffice.exe", "C:/Program Files (x86)/LibreOffice/program/soffice.exe",
        System.getenv("LOCALAPPDATA")?.let { "$it/Programs/LibreOffice/program/soffice.exe" }).map { File(it) }.firstOrNull { it.isFile }
    fun calibre(): File? = listOfNotNull(System.getenv("LEAF_EBOOK_CONVERT"), "C:/Program Files/Calibre2/ebook-convert.exe", "C:/Program Files (x86)/Calibre2/ebook-convert.exe").map { File(it) }.firstOrNull { it.isFile }

    /** Runs [cmd], returns what it printed (both streams). Killed after [timeoutSec] seconds or when [cancelled] turns true. */
    fun run(cmd: List<String>, timeoutSec: Long, env: Map<String, String> = emptyMap(), dir: File? = null, cancelled: () -> Boolean = { false }): Run {
        val pb = ProcessBuilder(cmd).redirectErrorStream(true); dir?.let { pb.directory(it) }; pb.environment().putAll(env)
        val p = pb.start()
        val sb = StringBuilder(); val reader = Thread { p.inputStream.bufferedReader().use { r -> val buf = CharArray(4096); while (true) { val n = r.read(buf); if (n < 0) break; if (sb.length < 200_000) sb.append(buf, 0, n) } } }.also { it.isDaemon = true; it.start() }
        val end = System.nanoTime() + timeoutSec * 1_000_000_000L
        while (!p.waitFor(300, TimeUnit.MILLISECONDS)) {
            if (cancelled()) { p.destroyForcibly(); throw CancellationException("Stopped") }
            if (System.nanoTime() > end) { p.destroyForcibly(); reader.join(2000); return Run(-1, sb.toString(), true) }
        }
        reader.join(2000)
        return Run(p.exitValue(), sb.toString(), false)
    }

    fun missing(what: String, how: String) = IllegalArgumentException("$what is not available. $how")
}

/** Fast web view with qpdf (F060): rewrites the file so the first page can show before the rest has arrived. */
internal object PdfLinearize {
    fun linearize(source: File, target: File) {
        val qpdf = ExternalTools.find("qpdf/bin/qpdf.exe") ?: throw ExternalTools.missing("The qpdf helper", "Leaf's own copy of it is missing from this install.")
        target.parentFile?.mkdirs()
        val r = ExternalTools.run(listOf(qpdf.path, "--linearize", source.absolutePath, target.absolutePath), 180)
        // qpdf exits 3 when it wrote the file but had warnings
        if (r.timedOut) { target.delete(); throw IllegalArgumentException("Making the fast web copy took too long, so it was stopped.") }
        if ((r.code != 0 && r.code != 3) || !target.isFile || target.length() == 0L) {
            target.delete()
            throw IllegalArgumentException(if (r.output.contains("password", true) || r.output.contains("encrypt", true)) "This file is protected with a password, so it cannot be rewritten. Remove the protection first." else "Leaf could not make a fast web copy of this file. ${r.output.lines().firstOrNull { it.isNotBlank() }?.take(140) ?: ""}".trim())
        }
        val head = target.inputStream().use { it.readNBytes(2048) }.toString(Charsets.ISO_8859_1)
        if (!head.contains("/Linearized")) { target.delete(); throw IllegalArgumentException("The copy was made but is not in fast web form, so it was not kept.") }
    }
}

/** PDF/A archive copies with Ghostscript's PDF/A mode (F058). The samples' copies pass veraPDF for 1b, 2b and 3b (PdfAValidationTest). */
internal object PdfArchive {
    fun convert(source: File, target: File, part: Int, cancelled: () -> Boolean): PdfAResult {
        require(part in 1..3) { "Choose PDF/A-1, -2 or -3." }
        val gs = ExternalTools.find("gs/bin/gswin64c.exe") ?: throw ExternalTools.missing("The Ghostscript helper", "Leaf's own copy of it is missing from this install.")
        val icc = File(gs.parentFile.parentFile, "iccprofiles/default_rgb.icc").takeIf { it.isFile } ?: throw ExternalTools.missing("The colour profile for PDF/A", "Leaf's copy of Ghostscript is incomplete.")
        val tmp = Files.createTempDirectory("leaf-pdfa").toFile()
        try {
            val title = source.nameWithoutExtension.replace(Regex("[()\\\\]"), " ")
            val iccPath = icc.absolutePath.replace('\\', '/').replace("(", "\\(").replace(")", "\\)")
            val def = File(tmp, "def.ps").also { it.writeText("""%!
[ /Title ($title) /DOCINFO pdfmark
[/_objdef {icc_PDFA} /type /stream /OBJ pdfmark
[{icc_PDFA} <</N 3>> /PUT pdfmark
[{icc_PDFA} ($iccPath) (r) file /PUT pdfmark
[/_objdef {OutputIntent_PDFA} /type /dict /OBJ pdfmark
[{OutputIntent_PDFA} << /Type /OutputIntent /S /GTS_PDFA1 /DestOutputProfile {icc_PDFA} /OutputConditionIdentifier (sRGB) >> /PUT pdfmark
[{Catalog} <</OutputIntents [ {OutputIntent_PDFA} ]>> /PUT pdfmark
""", Charsets.US_ASCII) }
            val out = File(tmp, "out.pdf")
            val r = ExternalTools.run(listOf(gs.path, "--permit-file-read=$iccPath", "-dPDFA=$part", "-dBATCH", "-dNOPAUSE", "-dQUIET", "-sColorConversionStrategy=RGB", "-sDEVICE=pdfwrite", "-dPDFACompatibilityPolicy=1",
                "-sOutputFile=${out.absolutePath.replace('\\', '/')}", def.absolutePath.replace('\\', '/'), source.absolutePath.replace('\\', '/')), 600, cancelled = cancelled)
            if (r.timedOut) throw IllegalArgumentException("Making the archive copy took too long, so it was stopped.")
            if (r.code != 0 || !out.isFile || out.length() == 0L) throw IllegalArgumentException(if (r.output.contains("password", true) || r.output.contains("PasswordError")) "This file is protected with a password, so it cannot be archived. Remove the protection first." else "Leaf could not make an archive copy of this file. ${r.output.lines().firstOrNull { it.isNotBlank() && !it.startsWith("GPL Ghostscript") }?.take(140) ?: ""}".trim())
            val bytes = out.readBytes().toString(Charsets.ISO_8859_1)
            if (!bytes.contains("pdfaid:part") || !bytes.contains("/OutputIntent")) throw IllegalArgumentException("Ghostscript wrote a file but it is not marked as PDF/A, so it was not kept.")
            target.parentFile?.mkdirs(); Files.move(out.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            val dropped = r.output.lines().count { it.contains("annotation will not be present", true) }
            val other = r.output.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("GPL Ghostscript") && !it.contains("annotation", true) && !it.contains("Annotation set to non-printing", true) }.distinct().take(5)
            return PdfAResult(part, dropped, other)
        } finally { tmp.deleteRecursively() }
    }
}

/** Other kinds of document to PDF (F056 Office, F009 XPS, DjVu, e-books), each by the free program that reads it. */
internal object DocumentConvert {
    private val OFFICE = setOf("doc", "docx", "odt", "rtf", "txt", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp", "html", "htm", "wpd", "pages")
    private val EBOOK = setOf("epub", "mobi", "azw3", "fb2", "lit", "cbr")
    private val XPS = setOf("xps", "oxps")
    private val DJVU = setOf("djvu", "djv")

    fun kinds(): List<DocumentKind> = listOf(
        DocumentKind("Word, Excel, PowerPoint, OpenDocument, RTF, text and web pages", OFFICE.sorted(), "LibreOffice", ExternalTools.soffice() != null, "Install LibreOffice (free, libreoffice.org) and Leaf will use it."),
        DocumentKind("XPS pages", XPS.sorted(), "Ghostscript XPS", ExternalTools.find("xps/gxpswin64.exe") != null, "Leaf's own copy of the XPS helper is missing from this install."),
        DocumentKind("DjVu scans", DJVU.sorted(), "DjVuLibre", ExternalTools.find("djvu/ddjvu.exe") != null, "Leaf's own copy of the DjVu helper is missing from this install."),
        DocumentKind("E-books and comic archives (ePub, Mobi, AZW3, FB2, CBR)", EBOOK.sorted(), "Calibre", ExternalTools.calibre() != null, "Install Calibre (free, calibre-ebook.com) and Leaf will use it."),
    )

    fun kindOf(file: File): DocumentKind? = kinds().firstOrNull { file.extension.lowercase() in it.extensions }

    fun convert(source: File, target: File, cancelled: () -> Boolean): String {
        val ext = source.extension.lowercase()
        val kind = kinds().firstOrNull { ext in it.extensions } ?: throw IllegalArgumentException("Leaf cannot turn .$ext files into PDF. It can do ${kinds().joinToString("; ") { it.label }}.")
        if (!kind.available) throw IllegalArgumentException("${kind.tool} is needed for ${kind.label} and is not available. ${kind.missingHelp}")
        if (!source.isFile || source.length() == 0L) throw IllegalArgumentException("${source.name} is empty or missing.")
        val tmp = Files.createTempDirectory("leaf-doc").toFile()
        try {
            val out = File(tmp, "out.pdf")
            val r = when (kind.tool) {
                "LibreOffice" -> {
                    val profile = File(tmp, "profile").also { it.mkdirs() }.toURI().toString().replace("file:/", "file:///")
                    val outDir = File(tmp, "o").also { it.mkdirs() }
                    // a copy with a plain name keeps odd characters in the real name away from the command line
                    val src = File(tmp, "in." + ext).also { source.copyTo(it) }
                    val run = ExternalTools.run(listOf(ExternalTools.soffice()!!.path, "-env:UserInstallation=$profile", "--headless", "--norestore", "--nolockcheck", "--convert-to", "pdf", "--outdir", outDir.path, src.path), 300, cancelled = cancelled)
                    File(outDir, "in.pdf").takeIf { it.isFile }?.let { Files.move(it.toPath(), out.toPath()) }
                    run
                }
                "Ghostscript XPS" -> ExternalTools.run(listOf(ExternalTools.find("xps/gxpswin64.exe")!!.path, "-sDEVICE=pdfwrite", "-o", out.path, source.absolutePath), 300, cancelled = cancelled)
                "DjVuLibre" -> ExternalTools.run(listOf(ExternalTools.find("djvu/ddjvu.exe")!!.path, "-format=pdf", source.absolutePath, out.path), 600, cancelled = cancelled)
                else -> ExternalTools.run(listOf(ExternalTools.calibre()!!.path, source.absolutePath, out.path), 600, cancelled = cancelled)
            }
            if (r.timedOut) throw IllegalArgumentException("${kind.tool} took too long on ${source.name}, so it was stopped.")
            if (!out.isFile || out.length() == 0L) throw IllegalArgumentException("${kind.tool} could not turn ${source.name} into a PDF. The file may be damaged, protected or in a version it does not know." + (r.output.lines().firstOrNull { it.isNotBlank() }?.let { " It said: ${it.take(120)}" } ?: ""))
            val pages = try { Pdf.open(out).use { it.view.pageCount } } catch (_: Exception) { 0 }
            if (pages == 0) throw IllegalArgumentException("${kind.tool} made a file Leaf cannot open, so it was not kept.")
            target.parentFile?.mkdirs(); Files.move(out.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return kind.tool
        } finally { tmp.deleteRecursively() }
    }
}

/** Spell checking with hunspell and the dictionaries that come with Leaf (F026). Runs locally; the words never leave the computer. */
internal object SpellCheck {
    private val NAMES = mapOf("en_US" to "English (US)", "en_GB" to "English (UK)", "es_ES" to "Spanish", "fr" to "French")
    fun languages(): List<SpellLanguage> {
        val root = ExternalTools.root() ?: return emptyList()
        if (ExternalTools.find("hunspell/hunspell.exe") == null) return emptyList()
        return NAMES.filter { (c, _) -> File(root, "hunspell/dict/$c.dic").isFile && File(root, "hunspell/dict/$c.aff").isFile }.map { SpellLanguage(it.key, it.value) }
    }

    /** The words of [text] hunspell does not know in [language], each once, in the order they first appear. */
    fun misspelled(text: String, language: String): List<String> {
        if (text.isBlank()) return emptyList()
        require(NAMES.containsKey(language)) { "Leaf has no dictionary for that language." }
        val exe = ExternalTools.find("hunspell/hunspell.exe") ?: throw ExternalTools.missing("The spell checker", "Leaf's own copy of it is missing from this install.")
        val dict = File(exe.parentFile, "dict/$language")
        val tmp = File.createTempFile("leaf-spell", ".txt"); tmp.writeText(text, Charsets.UTF_8)
        try {
            // -i utf-8 reads the file as UTF-8, -l lists only the unknown words
            val r = ExternalTools.run(listOf(exe.path, "-d", dict.absolutePath, "-i", "utf-8", "-l", tmp.absolutePath), 30)
            if (r.timedOut || r.output.contains("Can't open affix")) throw IllegalArgumentException("The spell checker could not start.")
            return r.output.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        } finally { tmp.delete() }
    }
}
