package leaf.pdf.jvm

import leaf.pdf.PdfPermissions
import leaf.pdf.Protection
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.RandomAccessReadBufferedFile
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Passwords and limits on PDFBox (AES-256). Files are written through a temporary file and renamed. */
internal object PdfProtect {
    const val WRONG = "That password is not right."
    private const val KEY_BITS = 256

    private fun load(file: File, password: String): PDDocument = try {
        Loader.loadPDF(RandomAccessReadBufferedFile(file), password)
    } catch (e: InvalidPasswordException) {
        throw IllegalArgumentException(WRONG)
    }

    private fun limited(p: AccessPermission) = !(p.canPrint() && p.canExtractContent() && p.canModify() && p.canFillInForm() && p.canModifyAnnotations() && p.canAssembleDocument())

    fun protection(file: File): Protection {
        try { Loader.loadPDF(RandomAccessReadBufferedFile(file), "").use { d ->
            return if (d.isEncrypted) Protection.Restricted else Protection.None
        } } catch (_: InvalidPasswordException) { return Protection.NeedsPassword }
    }

    const val COPY_LIMITED = "The person who made this file turned off copying its words and pictures. Type its owner password to continue."

    /** See [leaf.pdf.PdfTools.copyLimited]. */
    fun copyLimited(file: File, ownerPassword: String = ""): Boolean = try {
        Loader.loadPDF(RandomAccessReadBufferedFile(file), ownerPassword).use { d ->
            d.isEncrypted && !d.currentAccessPermission.isOwnerPermission && !d.currentAccessPermission.canExtractContent()
        }
    } catch (_: InvalidPasswordException) { ownerPassword.isNotEmpty() && copyLimited(file, "") } // a wrong owner password leaves the limit in place

    /**
     * The one gate for every tool that copies a file's pages, words or pictures into something new: a file whose owner turned off copying
     * needs its owner password. Throws [COPY_LIMITED] when none was typed and [WRONG] when the typed one is not the owner's.
     */
    fun requireMayCopy(file: File, ownerPassword: String?): String {
        if (!copyLimited(file, "")) return ""
        val typed = ownerPassword.orEmpty()
        require(typed.isNotEmpty()) { COPY_LIMITED }
        require(mayCopy(file, typed)) { WRONG }
        return typed
    }

    /**
     * Before saving [d], a document read from a file with limits: PDFBox will not save it as it is, so the same limits are put back with
     * AES-256. [ownerPassword] (typed by the person) stays the owner password; when none was typed (a file whose limits do not cover copying)
     * a random one is used, so the new file keeps exactly the limits the original had. Files with a password to open never reach here.
     */
    fun keepLimits(d: org.apache.pdfbox.pdmodel.PDDocument, ownerPassword: String?) {
        if (!d.isEncrypted) return
        keepLimits(d, d.encryption.permissions, ownerPassword)
    }

    /** Puts the limits [permissions] (the /P value of a source file) on the new document [d]. */
    fun keepLimits(d: org.apache.pdfbox.pdmodel.PDDocument, permissions: Int, ownerPassword: String?) {
        val owner = ownerPassword?.takeIf { it.isNotEmpty() } ?: java.util.UUID.randomUUID().toString()
        val policy = org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy(owner, "", org.apache.pdfbox.pdmodel.encryption.AccessPermission(permissions))
        policy.encryptionKeyLength = 256
        d.protect(policy)
    }

    /** True when [password] opens [file] with the owner's rights, or the file does not limit copying. */
    fun mayCopy(file: File, password: String): Boolean = !copyLimited(file, password)

    fun works(file: File, password: String): Boolean = try { load(file, password).close(); true } catch (_: IllegalArgumentException) { false }

    /** Opens the file with its password and returns an unprotected copy of its bytes (used to read a protected file; the file itself is not changed). */
    fun unlockedBytes(file: File, password: String): ByteArray = load(file, password).use { d ->
        d.isAllSecurityToBeRemoved = true
        ByteArrayOutputStream().also { d.save(it) }.toByteArray()
    }

    fun add(source: File, openPassword: String, ownerPassword: String, permissions: PdfPermissions, target: File) {
        require(!target.exists()) { "${target.name} already exists. Choose a different name." }
        require(source.canonicalFile != target.canonicalFile) { "The protected copy cannot replace the original. Choose a different name." }
        val limits = permissions.limited
        require(openPassword.isNotEmpty() || limits) { "Type a password, or limit what people can do." }
        require(!limits || ownerPassword.isNotEmpty()) { "To limit what people can do, choose a second password for changing the limits." }
        require(!limits || ownerPassword != openPassword) { "The password for changing the limits must be different from the password to open the file." }
        require(protection(source) == Protection.None) { "This file already has a password or limits. Remove them first, then add the new ones." }
        val tmp = File(target.path + ".leaf-tmp")
        try {
            var pages: Int
            Loader.loadPDF(RandomAccessReadBufferedFile(source)).use { d ->
                pages = d.numberOfPages
                val access = AccessPermission().apply {
                    setCanPrint(permissions.print); setCanPrintFaithful(permissions.print)
                    setCanExtractContent(permissions.copyText)
                    setCanModify(permissions.edit); setCanModifyAnnotations(permissions.edit); setCanAssembleDocument(permissions.edit)
                    setCanFillInForm(permissions.fillForms)
                    setCanExtractForAccessibility(true) // screen readers are always allowed
                }
                val policy = StandardProtectionPolicy(if (limits) ownerPassword else openPassword, openPassword, access).apply { encryptionKeyLength = KEY_BITS; isPreferAES = true }
                d.protect(policy)
                d.save(tmp)
            }
            // prove the result before keeping it: it needs the password, the password works, and no page was lost
            val needs = openPassword.isNotEmpty()
            check(!needs || protection(tmp) == Protection.NeedsPassword) { "Leaf could not protect the copy, so it did not keep it." }
            load(tmp, openPassword).use { check(it.numberOfPages == pages) { "The protected copy lost pages, so Leaf did not keep it." } }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally { if (tmp.exists()) tmp.delete() }
    }

    fun remove(source: File, password: String, target: File) {
        require(!target.exists()) { "${target.name} already exists. Choose a different name." }
        require(source.canonicalFile != target.canonicalFile) { "The unprotected copy cannot replace the original. Choose a different name." }
        val tmp = File(target.path + ".leaf-tmp")
        try {
            load(source, password).use { d ->
                require(d.isEncrypted) { "This file has no password or limits, so there is nothing to remove." }
                require(d.currentAccessPermission.isOwnerPermission || !limited(d.currentAccessPermission)) {
                    "That password opens the file, but this file also limits what people can do (printing, copying or changing). Only its owner password can remove those limits."
                }
                val pages = d.numberOfPages
                d.isAllSecurityToBeRemoved = true
                d.save(tmp)
                check(Loader.loadPDF(RandomAccessReadBufferedFile(tmp)).use { it.numberOfPages == pages && !it.isEncrypted }) { "Leaf could not remove the protection, so it did not keep the copy." }
            }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally { if (tmp.exists()) tmp.delete() }
    }
}
