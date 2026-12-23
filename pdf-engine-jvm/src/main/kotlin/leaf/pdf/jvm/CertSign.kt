package leaf.pdf.jvm

import leaf.pdf.PageRect
import leaf.pdf.SignatureCheck
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x500.style.IETFUtils
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import java.io.File
import java.io.InputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Security
import java.security.cert.CertPathBuilder
import java.security.cert.CertStore
import java.security.cert.CollectionCertStoreParameters
import java.security.cert.PKIXBuilderParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CertSelector
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Date

/**
 * Certificate signatures (F034) and checking them (F035). Signing appends the signature to the end of the file (an "incremental save"), so
 * everything already in the file stays byte for byte as it was. No time stamp is asked for: that needs the network, and Leaf works offline.
 */
internal object PdfCertSign {
    const val NOT_A_CERT = "Leaf could not open that certificate file. Check the file is a .pfx or .p12 certificate and that the password is right."
    private val bc by lazy { BouncyCastleProvider().also { if (Security.getProvider(it.name) == null) Security.addProvider(it) } }

    private class Identity(val key: PrivateKey, val chain: List<X509Certificate>)

    private fun load(pfx: File, password: String): Identity {
        val ks = try { KeyStore.getInstance("PKCS12").also { k -> pfx.inputStream().use { k.load(it, password.toCharArray()) } } }
        catch (e: Exception) { throw IllegalArgumentException(NOT_A_CERT) }
        val alias = ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) } ?: throw IllegalArgumentException("That certificate file holds no signing key, so it cannot sign.")
        val key = ks.getKey(alias, password.toCharArray()) as? PrivateKey ?: throw IllegalArgumentException(NOT_A_CERT)
        val chain = ks.getCertificateChain(alias).map { it as X509Certificate }
        return Identity(key, chain)
    }

    /** The common name of the certificate's owner, or its whole subject when it has none. */
    private fun nameOf(x: X509Certificate): String = nameOf(X500Name(x.subjectX500Principal.name))
    private fun nameOf(n: X500Name): String = n.getRDNs(BCStyle.CN).firstOrNull()?.let { IETFUtils.valueToString(it.first.value) } ?: n.toString()

    /** Who a certificate file belongs to, for showing next to the password box. Throws the plain refusal when the file or password is wrong. */
    fun owner(pfx: File, password: String): String = nameOf(load(pfx, password).chain.first())

    /** Makes a certificate for [name] that only Leaf vouches for (it is signed by itself), valid ten years, and saves it as [out] (a .pfx). */
    fun make(name: String, password: String, out: File) {
        require(name.isNotBlank()) { "Type the name to put on the certificate." }
        require(password.length >= 4) { "Choose a password of at least 4 characters. You will type it each time you sign." }
        require(!name.contains(',') && !name.contains('=') && !name.contains('+') && !name.contains('"') && !name.contains('\\')) { "A name for a certificate cannot hold , = + \" or \\. Take them out." }
        bc
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val dn = X500Name("CN=${name.trim()}")
        val now = System.currentTimeMillis()
        val b = JcaX509v3CertificateBuilder(dn, BigInteger.valueOf(now), Date(now - 60_000), Date(now + 3650L * 86_400_000), dn, kp.public)
        b.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        b.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature or KeyUsage.nonRepudiation))
        val cert = JcaX509CertificateConverter().setProvider(bc).getCertificate(b.build(JcaContentSignerBuilder("SHA256withRSA").setProvider(bc).build(kp.private)))
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null); setKeyEntry("leaf", kp.private, password.toCharArray(), arrayOf(cert)) }
        out.parentFile?.mkdirs()
        out.outputStream().use { ks.store(it, password.toCharArray()) }
    }

    /**
     * Signs [input] with the certificate in [pfx] and writes the result to [output] (never over [input]). [rect] puts a visible box on [page];
     * null makes an invisible signature. Everything in [input] is kept as it was and the signature is added after it.
     */
    fun sign(input: File, output: File, pfx: File, password: String, page: Int, rect: PageRect?, reason: String, location: String, field: String? = null) {
        require(input.canonicalFile != output.canonicalFile) { "The signed copy needs a different file name from the original." }
        val id = load(pfx, password)
        val name = nameOf(id.chain.first())
        Loader.loadPDF(input).use { d ->
            require(!d.isEncrypted) { "This file is protected. Remove its protection first, then sign it." }
            require(page in 0 until d.numberOfPages) { "Page ${page + 1} does not exist." }
            val sig = PDSignature().apply {
                setFilter(PDSignature.FILTER_ADOBE_PPKLITE); setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED)
                this.name = name
                if (reason.isNotBlank()) this.reason = reason.trim()
                if (location.isNotBlank()) this.location = location.trim()
                signDate = Calendar.getInstance()
            }
            val options = SignatureOptions().apply { preferredSignatureSize = 16_000 }
            if (field != null) intoBox(d, sig, field, name, reason, options, id)
            else if (rect != null) visibleField(d, sig, page, rect, name, reason, options, id)
            else d.addSignature(sig, signer(id), options)
            output.outputStream().use { d.saveIncremental(it) }
            options.close()
        }
    }

    private fun signer(id: Identity) = SignatureInterface { content: InputStream ->
        val gen = CMSSignedDataGenerator()
        val signer = JcaContentSignerBuilder("SHA256withRSA").setProvider(bc).build(id.key)
        gen.addSignerInfoGenerator(JcaSignerInfoGeneratorBuilder(JcaDigestCalculatorProviderBuilder().setProvider(bc).build()).build(signer, id.chain.first()))
        gen.addCertificates(JcaCertStore(id.chain))
        gen.generate(CMSProcessableByteArray(content.readAllBytes()), false).encoded
    }

    /** A signature field with a visible box: the signer's name, the reason and the date, or [look] (a picture of a handwritten signature) with them. */
    private fun visibleField(d: PDDocument, sig: PDSignature, page: Int, r: PageRect, name: String, reason: String, options: SignatureOptions, id: Identity) {
        // done by the old rule: the signature is added with the field made here, so the page gets the one widget
        val pg = d.getPage(page); val box = pg.cropBox
        val rot = pg.rotation
        require(rot == 0 || rot == 90 || rot == 180 || rot == 270) { "This page has an unusual turn, so the signature cannot be placed on it." }
        val w = box.width; val h = box.height
        // fractions of the page as shown -> user space (turned pages swap the axes)
        fun pt(fx: Float, fy: Float): Pair<Float, Float> = when (rot) {
            90 -> box.lowerLeftX + fy * w to box.lowerLeftY + fx * h
            180 -> box.lowerLeftX + (1 - fx) * w to box.lowerLeftY + fy * h
            270 -> box.lowerLeftX + (1 - fy) * w to box.lowerLeftY + (1 - fx) * h
            else -> box.lowerLeftX + fx * w to box.lowerLeftY + (1 - fy) * h
        }
        val (x1, y1) = pt(r.left, r.top); val (x2, y2) = pt(r.right, r.bottom)
        val rect = PDRectangle(minOf(x1, x2), minOf(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
        require(rect.width >= 20f && rect.height >= 12f) { "That box is too small to show a signature. Drag a bigger one." }

        // PDFBox makes the field and puts its widget on the first page; this moves it to [page] and gives it its box and look
        d.addSignature(sig, signer(id), options)
        val field = d.signatureFields.last()
        settle(d, field.widgets[0], page, rect, name, reason)
    }

    /**
     * Signs into the empty signature box [fieldName] that is already in the file (F034). PDFBox uses a field whose value is this signature, so the
     * signature is set as its value first; PDFBox then treats it as an invisible one, so the box, its page and a signed look are put back after.
     */
    private fun intoBox(d: PDDocument, sig: PDSignature, fieldName: String, name: String, reason: String, options: SignatureOptions, id: Identity) {
        val f = d.documentCatalog.acroForm?.getField(fieldName) as? PDSignatureField ?: throw IllegalArgumentException("That signature box is not in the file any more.")
        require(f.signature == null) { "That signature box is already signed. Choose another box, or sign on the page." }
        val widget = f.widgets.firstOrNull() ?: throw IllegalArgumentException("That signature box is not on a page.")
        val page = widget.page?.let { p -> d.pages.indexOf(p) }?.takeIf { it >= 0 } ?: (0 until d.numberOfPages).firstOrNull { i -> d.getPage(i).annotations.any { it.cosObject === widget.cosObject } }
            ?: throw IllegalArgumentException("That signature box is not on a page.")
        val rect = widget.rectangle ?: throw IllegalArgumentException("That signature box has no size, so it cannot show a signature.")
        f.cosObject.setItem(org.apache.pdfbox.cos.COSName.V, sig)
        f.cosObject.isNeedToBeUpdated = true
        d.addSignature(sig, signer(id), options)
        settle(d, widget, page, PDRectangle(rect.lowerLeftX, rect.lowerLeftY, rect.width, rect.height), name, reason)
    }

    /** Puts [widget] on page [page] alone (PDFBox may have added it to the first page) with box [rect] and the signed look. */
    private fun settle(d: PDDocument, widget: org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget, page: Int, rect: PDRectangle, name: String, reason: String) {
        val pg = d.getPage(page)
        for (p in 0 until d.numberOfPages) {
            // a fresh list: removing in place from PDFBox 2's list (on the phone) leaves the file's own list unchanged
            val pgn = d.getPage(p); val list = pgn.annotations
            val kept = list.filter { it.cosObject !== widget.cosObject }
            if (kept.size != list.size) { pgn.annotations = ArrayList(kept); pgn.cosObject.isNeedToBeUpdated = true }
        }
        widget.rectangle = rect; widget.page = pg; widget.setPrinted(true)
        pg.annotations = ArrayList(pg.annotations).also { it.add(widget) }
        pg.cosObject.isNeedToBeUpdated = true
        widget.cosObject.isNeedToBeUpdated = true
        d.documentCatalog.acroForm?.cosObject?.isNeedToBeUpdated = true
        val ap = PDAppearanceStream(d).apply {
            bBox = PDRectangle(rect.width, rect.height); resources = PDResources()
        }
        PDPageContentStream(d, ap, ap.stream.createOutputStream()).use { c ->
            c.setNonStrokingColor(0.97f, 0.99f, 0.97f); c.addRect(0f, 0f, rect.width, rect.height); c.fill()
            c.setStrokingColor(0.18f, 0.49f, 0.29f); c.setLineWidth(1f); c.addRect(0.5f, 0.5f, rect.width - 1f, rect.height - 1f); c.stroke()
            val font = helvetica()
            // each line steps down by its own size first, so a big name never runs into the small line above it
            var y = rect.height - 3f
            fun line(text: String, size: Float) { y -= size; if (y < 1f) return; c.beginText(); c.setFont(font, size); c.setNonStrokingColor(0.1f, 0.1f, 0.1f); c.newLineAtOffset(5f, y); c.showText(safe(text, font)); c.endText(); y -= 2f }
            line("Digitally signed by", 7f)
            line(name, minOf(12f, rect.height / 3f).coerceAtLeast(8f))
            if (reason.isNotBlank()) line("Reason: ${reason.trim()}", 7f)
            line("Date: ${java.time.LocalDate.now()}", 7f)
        }
        widget.appearance = PDAppearanceDictionary().apply { setNormalAppearance(ap) }
    }

    /** Leaves out letters Helvetica cannot draw so the visible box never fails to build (the signature itself is unaffected). */
    private fun safe(text: String, font: PDType1Font): String = text.map { ch -> try { font.encode(ch.toString()); ch } catch (_: Exception) { '?' } }.joinToString("")

    // ---------- checking ----------

    /** Every signature in [file], oldest first, checked as far as Leaf can offline. */
    fun check(file: File): List<SignatureCheck> {
        bc
        val bytes = file.readBytes()
        Loader.loadPDF(file).use { d ->
            val sigs = d.signatureDictionaries
            val out = ArrayList<SignatureCheck>()
            for (s in sigs) out += checkOne(d, s, bytes)
            return out
        }
    }

    fun hasSignatures(file: File): Boolean = try { Loader.loadPDF(file).use { it.signatureDictionaries.isNotEmpty() } } catch (_: Exception) { false }

    private fun checkOne(d: PDDocument, s: PDSignature, bytes: ByteArray): SignatureCheck {
        val reason = s.reason.orEmpty(); val loc = s.location.orEmpty()
        val range = s.byteRange
        val whenSigned = s.signDate?.time?.let { java.text.SimpleDateFormat("d MMMM yyyy, HH:mm").format(it) }
        var signer = s.name.orEmpty()
        fun bad(why: String) = SignatureCheck(signer.ifBlank { "Unknown signer" }, reason, loc, whenSigned, valid = false, coversWholeFile = false, laterBytes = 0, issuerKnown = false, problem = why)
        if (range.size != 4) return bad("This signature does not say which part of the file it covers, so it cannot be checked.")
        val end = range[2].toLong() + range[3]
        if (range[0] != 0 || end > bytes.size || range[1] < 0 || range[2] < range[1]) return bad("The file was saved again after it was signed (or it is damaged), so this signature no longer matches it.")
        if (!onlySignatureBetween(bytes, range[1], range[2])) return bad("There is something in the file next to this signature that the signature does not cover, so it cannot be trusted.")
        val signed = try { s.getSignedContent(bytes.inputStream()) } catch (e: Exception) { return bad("The signed part of the file could not be read.") }
        val contents = s.getContents(bytes)
        if (contents.isEmpty()) return bad("This signature has no content.")
        return try {
            val cms = CMSSignedData(CMSProcessableByteArray(signed), contents)
            val si = cms.signerInfos.signers.first()
            val certs = cms.certificates.getMatches(@Suppress("UNCHECKED_CAST") (si.sid as org.bouncycastle.util.Selector<X509CertificateHolder>))
            val holder = certs.firstOrNull() ?: return bad("The certificate of the signer is not in the file, so Leaf cannot check it.")
            val x = JcaX509CertificateConverter().setProvider(bc).getCertificate(holder)
            signer = nameOf(x)
            val ok = try { si.verify(JcaSimpleSignerInfoVerifierBuilder().setProvider(bc).build(x)) } catch (_: org.bouncycastle.cms.CMSSignerDigestMismatchException) { false } // thrown when the signed part was changed
            val within = try { x.checkValidity(s.signDate?.time ?: Date()); true } catch (_: Exception) { false }
            val later = (bytes.size - end).toInt().coerceAtLeast(0)
            val chain = cms.certificates.getMatches(null).map { JcaX509CertificateConverter().setProvider(bc).getCertificate(it as X509CertificateHolder) }
            val known = vouchedFor(x, chain, trustedRoots(), s.signDate?.time ?: Date())
            SignatureCheck(signer, reason, loc, whenSigned, valid = ok && within, coversWholeFile = later <= 2, laterBytes = later, issuerKnown = known,
                problem = when { !ok -> "The signature does not match the file: the signed part was changed after signing, or the signature is not genuine."; !within -> "The certificate was not in date when this was signed."; else -> null })
        } catch (e: Exception) { bad("Leaf could not check this signature (${e.message ?: e.javaClass.simpleName}).") }
    }

    /** Between the two signed parts there may only be the signature itself, `<` hex digits `>`: anything else there would be content nobody signed. */
    private fun onlySignatureBetween(bytes: ByteArray, from: Int, until: Int): Boolean {
        if (until - from < 2 || bytes[from] != '<'.code.toByte() || bytes[until - 1] != '>'.code.toByte()) return false
        for (i in from + 1 until until - 1) { val ch = bytes[i].toInt().toChar(); if (!(ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F' || ch.code in intArrayOf(0, 9, 10, 12, 13, 32))) return false }
        return true
    }

    /**
     * Whether one of [roots] vouches for [signer], directly or through issuers among [others] (the other certificates in the signature), on the
     * day [at]. The path starts at the signer itself: a trusted certificate that is merely packed beside a home-made one proves nothing.
     * Withdrawn certificates are not looked up (offline). False when it cannot be worked out.
     */
    internal fun vouchedFor(signer: X509Certificate, others: Collection<X509Certificate>, roots: Collection<X509Certificate>, at: Date): Boolean {
        if (roots.isEmpty()) return false
        if (signer in roots) return true
        return try {
            val want = PKIXBuilderParameters(roots.map { TrustAnchor(it, null) }.toSet(), X509CertSelector().apply { certificate = signer })
            want.isRevocationEnabled = false
            want.date = at
            want.addCertStore(CertStore.getInstance("Collection", CollectionCertStoreParameters(others + signer), bc))
            CertPathBuilder.getInstance("PKIX", bc).build(want)
            true
        } catch (_: Exception) { false }
    }
}
