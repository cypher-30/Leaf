import leaf.pdf.PageRect
import leaf.pdf.jvm.PdfBoxTools
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CertSignTest {
    private val tools = PdfBoxTools
    private val dir = Files.createTempDirectory("leaf-cert").toFile().also { it.deleteOnExit() }
    private fun flat(name: String = "plain.pdf"): File = File(dir, name).also { f -> PDDocument().use { d -> d.addPage(PDPage(PDRectangle.LETTER)); d.addPage(PDPage(PDRectangle.LETTER)); d.save(f) } }
    private fun pfx(name: String = "Wanjiru Kamau", pw: String = "secret1"): File = File(dir, "$name.pfx").also { tools.makeCertificate(name, pw, it) }

    @Test fun aCertificateCanBeMadeAndItsOwnerRead() {
        val c = pfx()
        assertEquals("Wanjiru Kamau", tools.certificateOwner(c, "secret1"))
        assertTrue(assertFailsWith<IllegalArgumentException> { tools.certificateOwner(c, "wrong") }.message!!.contains("password is right"))
        assertTrue(assertFailsWith<IllegalArgumentException> { tools.certificateOwner(flat(), "x") }.message!!.contains("could not open"))
        assertFailsWith<IllegalArgumentException> { tools.makeCertificate("", "secret1", File(dir, "a.pfx")) }
        assertFailsWith<IllegalArgumentException> { tools.makeCertificate("A,B", "secret1", File(dir, "a.pfx")) }
        assertFailsWith<IllegalArgumentException> { tools.makeCertificate("Ann", "ab", File(dir, "a.pfx")) }
    }

    @Test fun anInvisibleSignatureChecksOutAndKeepsEveryOriginalByte() {
        val src = flat(); val out = File(dir, "signed.pdf")
        tools.signFile(src, out, pfx(), "secret1", 0, null, "I agree", "Nairobi")
        val before = src.readBytes(); val after = out.readBytes()
        assertTrue(after.size > before.size); assertTrue(before.indices.all { before[it] == after[it] }, "the original bytes are untouched, the signature follows them")
        val c = tools.checkSignatures(out).single()
        assertTrue(c.valid, c.problem); assertTrue(c.coversWholeFile); assertEquals("Wanjiru Kamau", c.signer); assertEquals("I agree", c.reason); assertEquals("Nairobi", c.location)
        assertFalse(c.issuerKnown, "a certificate Leaf made is not known to Windows")
        assertTrue(tools.checkSignatures(src).isEmpty())
    }

    @Test fun aVisibleSignatureHasABoxOnThePageAndStillChecksOut() {
        val src = flat(); val out = File(dir, "visible.pdf")
        tools.signFile(src, out, pfx(), "secret1", 1, PageRect(0.5f, 0.8f, 0.9f, 0.9f), "Approved", "")
        val vc = tools.checkSignatures(out).single(); assertTrue(vc.valid, vc.problem)
        Loader.loadPDF(out).use { d ->
            val w = d.getPage(1).annotations.filterIsInstance<org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget>().single()
            assertTrue(w.rectangle.width > 100f && w.rectangle.lowerLeftX > 300f, "${w.rectangle}")
            assertEquals(0, d.getPage(0).annotations.size)
        }
        assertFailsWith<IllegalArgumentException> { tools.signFile(src, File(dir, "tiny.pdf"), pfx(), "secret1", 0, PageRect(0.5f, 0.5f, 0.51f, 0.51f), "", "") }
    }

    /** A two-page file with an empty signature box on page 2, made the way Build a form makes it. */
    private fun withBox(name: String = "boxed.pdf"): File {
        val f = File(dir, name)
        leaf.pdf.jvm.Pdf.open(flat()).use { doc ->
            doc.addFormField(leaf.pdf.FieldSpec(leaf.pdf.FieldKind.Signature, "Approver", 1, PageRect(0.1f, 0.7f, 0.5f, 0.8f)))
            doc.saveCopy(f)
        }
        return f
    }

    @Test fun signingIntoAnEmptyBoxUsesThatBoxAndChecksOut() {
        val src = withBox(); val out = File(dir, "boxed-signed.pdf")
        val before = Loader.loadPDF(src).use { d -> d.documentCatalog.acroForm!!.fields.size to d.getPage(1).annotations.single().rectangle }
        tools.signFile(src, out, pfx(), "secret1", 0, null, "Approved", "", field = "Approver")
        val c = tools.checkSignatures(out).single(); assertTrue(c.valid, c.problem); assertTrue(c.coversWholeFile)
        Loader.loadPDF(out).use { d ->
            assertEquals(before.first, d.documentCatalog.acroForm!!.fields.size, "no new field: the box itself was signed")
            val f = d.documentCatalog.acroForm!!.getField("Approver") as org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField
            assertTrue(f.signature != null)
            assertEquals(0, d.getPage(0).annotations.size, "the box stays on its own page")
            val r = d.getPage(1).annotations.single().rectangle
            assertEquals(before.second.lowerLeftX, r.lowerLeftX, 0.01f); assertEquals(before.second.width, r.width, 0.01f)
        }
        leaf.pdf.jvm.Pdf.open(out).use { doc ->
            assertEquals(listOf("Wanjiru Kamau"), doc.view.signatureBoxes().single().values)
            assertFailsWith<IllegalArgumentException> { doc.moveFormField("Approver", 0, PageRect(0.1f, 0.1f, 0.4f, 0.2f)) }
            assertFailsWith<IllegalArgumentException> { doc.deleteFormField("Approver") }
        }
        assertTrue(assertFailsWith<IllegalArgumentException> { tools.signFile(out, File(dir, "twice.pdf"), pfx(), "secret1", 0, null, "", "", field = "Approver") }.message!!.contains("already signed"))
        assertFailsWith<IllegalArgumentException> { tools.signFile(src, File(dir, "none.pdf"), pfx(), "secret1", 0, null, "", "", field = "Nobody") }
    }

    @Test fun changingASignedByteBreaksTheSignature() {
        val src = flat(); val out = File(dir, "tamper.pdf"); tools.signFile(src, out, pfx(), "secret1", 0, null, "", "")
        val b = out.readBytes(); b[20] = (b[20] + 1).toByte(); File(dir, "tamper2.pdf").writeBytes(b)
        val c = tools.checkSignatures(File(dir, "tamper2.pdf")).single()
        assertFalse(c.valid); assertTrue(c.problem!!.contains("changed after signing"), c.problem); assertEquals("Wanjiru Kamau", c.signer)
    }

    @Test fun somethingAddedAfterwardsIsReportedAsChangedAfterSigning() {
        val src = flat(); val out = File(dir, "later.pdf"); tools.signFile(src, out, pfx(), "secret1", 0, null, "", "")
        val ext = File(dir, "later2.pdf"); out.copyTo(ext, overwrite = true)
        Loader.loadPDF(ext).use { d -> d.getPage(0).cosObject.setString("Note", "added"); d.getPage(0).cosObject.isNeedToBeUpdated = true; File(dir, "later3.pdf").outputStream().use { d.saveIncremental(it) } }
        val c = tools.checkSignatures(File(dir, "later3.pdf")).single()
        assertTrue(c.valid, "the signed part is still genuine"); assertFalse(c.coversWholeFile); assertTrue(c.laterBytes > 0)
    }

    @Test fun aLeafRewriteOfASignedFileNoLongerCoversTheSignature() {
        val src = flat(); val out = File(dir, "rewrite.pdf"); tools.signFile(src, out, pfx(), "secret1", 0, null, "", "")
        val doc = leaf.pdf.jvm.Pdf.open(out)
        doc.use { it.rotatePage(0, 90); File(dir, "rewritten.pdf").also { f -> it.saveCopy(f) } }
        val checks = tools.checkSignatures(File(dir, "rewritten.pdf"))
        assertTrue(checks.isEmpty() || !checks.single().valid || !checks.single().coversWholeFile, "a whole-file rewrite cannot keep the signature meaningful")
    }

    @Test fun savingACopyOfASignedFileWithoutChangesKeepsTheSignatureValid() {
        val src = flat(); val out = File(dir, "keep.pdf"); tools.signFile(src, out, pfx(), "secret1", 0, null, "", "")
        val copy = File(dir, "keep-copy.pdf")
        leaf.pdf.jvm.Pdf.open(out).use { it.saveCopy(copy) }
        val c = tools.checkSignatures(copy)
        assertTrue(c.size == 1 && c.single().valid && c.single().coversWholeFile, "an unchanged signed file saved as a copy keeps its signature: ${c.map { it.problem }}")
    }

    /** A certificate for [name], signed by [issuer] (by itself when null). */
    private fun cert(name: String, issuer: Pair<java.security.KeyPair, java.security.cert.X509Certificate>?, ca: Boolean): Pair<java.security.KeyPair, java.security.cert.X509Certificate> {
        val keys = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = System.currentTimeMillis(); val day = 86_400_000L
        val own = org.bouncycastle.asn1.x500.X500Name("CN=$name")
        val by = issuer?.second?.let { org.bouncycastle.asn1.x500.X500Name(it.subjectX500Principal.name) } ?: own
        val b = org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder(by, java.math.BigInteger.valueOf(System.nanoTime()), java.util.Date(now - day), java.util.Date(now + 30 * day), own, keys.public)
        b.addExtension(org.bouncycastle.asn1.x509.Extension.basicConstraints, true, org.bouncycastle.asn1.x509.BasicConstraints(ca))
        val made = b.build(org.bouncycastle.operator.jcajce.JcaContentSignerBuilder("SHA256withRSA").build((issuer?.first ?: keys).private))
        return keys to org.bouncycastle.cert.jcajce.JcaX509CertificateConverter().getCertificate(made)
    }

    @Test fun onlyTheSignersOwnIssuersCanVouchForThem() {
        val root = cert("Test Root", null, ca = true); val middle = cert("Test Middle", root, ca = true)
        val signer = cert("Ann", middle, ca = false).second; val homeMade = cert("Ann", null, ca = false).second
        val notAnIssuer = cert("Shop", root, ca = false); val underShop = cert("Ann", notAnIssuer, ca = false).second
        val now = java.util.Date(); val roots = listOf(root.second)
        fun ok(s: java.security.cert.X509Certificate, others: List<java.security.cert.X509Certificate>, r: List<java.security.cert.X509Certificate> = roots, at: java.util.Date = now) = leaf.pdf.jvm.PdfCertSign.vouchedFor(s, others, r, at)
        assertTrue(ok(signer, listOf(signer, middle.second)), "signer, middle, trusted root")
        assertTrue(ok(cert("Ben", root, ca = false).second, emptyList()), "straight under the root")
        assertFalse(ok(signer, listOf(signer)), "the middle one is missing")
        assertFalse(ok(homeMade, listOf(homeMade, middle.second, root.second)), "real certificates packed beside a home-made one prove nothing")
        assertFalse(ok(underShop, listOf(underShop, notAnIssuer.second)), "a certificate that may not issue others cannot vouch")
        assertFalse(ok(signer, listOf(signer, middle.second), emptyList())); assertFalse(ok(signer, listOf(signer, middle.second), listOf(homeMade)))
        assertFalse(ok(signer, listOf(signer, middle.second), at = java.util.Date(now.time + 90L * 86_400_000L)), "out of date by then")
    }

    @Test fun thisDevicesOwnListOfIssuersCanBeRead() {
        val roots = leaf.pdf.jvm.trustedRoots(); assertTrue(roots.size > 5, "${roots.size} issuers")
    }

    @Test fun somethingHiddenBesideTheSignatureIsNotTrusted() {
        val out = File(dir, "gap.pdf"); tools.signFile(flat(), out, pfx(), "secret1", 0, null, "", "")
        val range = Loader.loadPDF(out).use { it.signatureDictionaries.single().byteRange }
        val b = out.readBytes(); "> /Extra <".toByteArray().copyInto(b, range[2] - 12) // in the empty padding, which no signature covers
        val bad = File(dir, "gap2.pdf").also { it.writeBytes(b) }
        val c = tools.checkSignatures(bad).single(); assertFalse(c.valid); assertTrue(c.problem!!.contains("does not cover"), c.problem)
    }

    @Test fun whetherAFileIsSignedCanBeAskedOnItsOwn() {
        val src = flat(); val out = File(dir, "has.pdf"); tools.signFile(src, out, pfx(), "secret1", 0, null, "", "")
        assertTrue(tools.hasSignatures(out)); assertFalse(tools.hasSignatures(src)); assertFalse(tools.hasSignatures(withBox()), "an empty box is not a signature")
    }

    @Test fun aWrongPasswordOrBoxOrSameFileIsRefusedInPlainWords() {
        val src = flat(); val c = pfx()
        assertTrue(assertFailsWith<IllegalArgumentException> { tools.signFile(src, File(dir, "x.pdf"), c, "nope", 0, null, "", "") }.message!!.contains("password"))
        assertTrue(assertFailsWith<IllegalArgumentException> { tools.signFile(src, src, c, "secret1", 0, null, "", "") }.message!!.contains("different file name"))
        assertTrue(assertFailsWith<IllegalArgumentException> { tools.signFile(src, File(dir, "y.pdf"), c, "secret1", 9, null, "", "") }.message!!.contains("does not exist"))
    }

    /** Writes testdata/leaf-test-6-signed.pdf (the report signed by "Leaf Test Signer", certificate password test1234, visible box on page 1) when LEAF_WRITE_SAMPLE_SIGNED names the file; the certificate goes beside it when LEAF_WRITE_SAMPLE_PFX names it. */
    @Test fun writeTheSignedSampleWhenAsked() {
        System.getenv("LEAF_WRITE_SAMPLE_SIGNED")?.let { out ->
            val cert = File(System.getenv("LEAF_WRITE_SAMPLE_PFX") ?: File(dir, "sample.pfx").path); cert.delete(); File(out).delete()
            tools.makeCertificate("Leaf Test Signer", "test1234", cert)
            tools.signFile(File("../testdata/leaf-test-1-report.pdf"), File(out), cert, "test1234", 0, PageRect(0.55f, 0.88f, 0.92f, 0.96f), "Approved for the test", "Nairobi")
        }
    }
}
