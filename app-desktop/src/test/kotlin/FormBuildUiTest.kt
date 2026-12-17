import leaf.app.AppState
import leaf.pdf.FieldKind
import java.io.File
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Build a form panel's behaviour: opening, choosing a kind, making fields from dragged boxes, refusals shown in the panel, choosing, changing, moving, taking out, tab order, Undo. */
class FormBuildUiTest {
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun copy(): File = File(Files.createTempDirectory("leaf-formbuild-ui").toFile().also { it.deleteOnExit() }, "Allotment plan.pdf").also { report.copyTo(it) }
    private fun idle(s: AppState) { val end = System.nanoTime() + 120_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun opened() = AppState().also { it.open(copy(), wait = true); it.openFormBuild() }
    private fun load(s: AppState) = kotlinx.coroutines.runBlocking { s.loadBuild(s.active!!, 0) }
    private fun close(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun make(s: AppState, kind: FieldKind, name: String, y: Float) {
        if (s.active!!.buildKind != kind) s.chooseBuildKind(kind)
        s.active!!.buildName = name
        s.placeField(0, 0.2f, y, 0.6f, y + 0.04f); idle(s); load(s)
    }

    @BeforeTest fun dataFolder() { leaf.pdf.jvm.PdfBoxTools.dataDir = Files.createTempDirectory("leaf-formbuild-ui-data").toFile() }

    @Test fun withNoFileItAsksForOneAndOpensThePanelAfterwards() {
        val s = AppState(); assertFalse(s.openFormBuild()); assertTrue(s.formBuildAfterOpen)
        s.open(copy(), wait = true); assertTrue(s.formBuildOpen); assertFalse(s.formBuildAfterOpen); close(s)
    }

    @Test fun theDragIsOnlyLiveWhileThePanelIsShownAndEscStepsBackInThreeSteps() {
        val s = opened(); val t = s.active!!
        assertTrue(s.formBuilding)
        s.hidePanel(); assertFalse(s.formBuilding); s.showPanelAgain(); assertTrue(s.formBuilding)
        s.chooseBuildKind(FieldKind.Text); assertEquals(FieldKind.Text, t.buildKind)
        assertTrue(s.escapePanel()); assertNull(t.buildKind, "first Esc puts the tool down")
        make(s, FieldKind.Text, "Name", 0.6f); s.pickBuildField("Name"); assertNotNull(t.buildPicked)
        assertTrue(s.escapePanel()); assertNull(t.buildPicked, "next Esc lets go of the box")
        assertTrue(s.escapePanel()); assertFalse(s.formBuildOpen, "then the panel closes"); close(s)
    }

    @Test fun choosingAKindSuggestsANameThatIsNotTaken() {
        val s = opened(); val t = s.active!!
        s.chooseBuildKind(FieldKind.Text); assertEquals("Text 1", t.buildName)
        make(s, FieldKind.Text, "Text 1", 0.6f)
        assertEquals(FieldKind.Text, t.buildKind, "the tool stays chosen so the next box can be dragged straight away")
        assertEquals("Text 2", t.buildName, "and the next name is ready")
        s.chooseBuildKind(FieldKind.Text); assertNull(t.buildKind, "choosing the same kind again puts it down"); close(s)
    }

    @Test fun anEmptySignatureBoxIsMadeAndThenSignedFromTheSigningPanel() {
        val s = opened(); val t = s.active!!
        make(s, FieldKind.Signature, "Signature 1".also { s.chooseBuildKind(FieldKind.Signature); assertEquals(it, t.buildName, "a name is suggested") }, 0.7f)
        assertEquals(FieldKind.Signature, t.formFields!!.single().kind, "the form builder lists the box so it can be moved or taken out")
        // a click on the box in Fill in form opens signing with the box chosen
        s.openForm(); kotlinx.coroutines.runBlocking { s.loadForm(t) }
        assertTrue(t.formFields!!.isEmpty(), "nothing to fill in"); val box = t.signatureBoxes!!.single()
        s.clickField(box, 0)
        assertTrue(s.certOpen); assertEquals(2, t.certWhere); assertEquals("Signature 1", t.certField)
        val end = System.nanoTime() + 20_000_000_000L; while (t.certChecks == null && System.nanoTime() < end) { Thread.sleep(20); javax.swing.SwingUtilities.invokeAndWait { } }
        assertEquals("Signature 1", t.certField, "the chosen box is still empty, so it stays chosen")
        s.chooseCertFile(File("../testdata/leaf-test-6-signer.pfx")); t.certPassword = "test1234"; s.readCertOwner()
        s.signWithCert(wait = true)
        val done = t.certDone; kotlin.test.assertNotNull(done, t.certError)
        assertTrue(leaf.pdf.jvm.PdfBoxTools.checkSignatures(done).single().valid)
        leaf.pdf.jvm.Pdf.open(done).use { d -> assertEquals(listOf("Leaf Test Signer"), d.view.signatureBoxes().single().values, "signed in that box, not a new one") }
        // with no box chosen it asks for one
        t.certField = null; t.certPassword = "test1234"; s.signWithCert(wait = true); assertTrue(t.certError!!.contains("Choose which signature box"), t.certError)
        close(s)
    }

    @Test fun aDraggedBoxMakesAFieldAndSaysSoAndUndoTakesItOff() {
        val s = opened(); val t = s.active!!
        make(s, FieldKind.Text, "Full name", 0.62f)
        assertEquals(listOf("Full name"), t.formFields!!.map { it.name })
        assertTrue(t.buildNote!!.contains("Added \"Full name\""), t.buildNote); assertEquals(null, t.buildError)
        assertEquals(listOf("Full name"), t.buildOrder)
        assertTrue(t.doc.canUndo); s.undo(); idle(s); load(s); assertTrue(t.formFields!!.isEmpty()); close(s)
    }

    @Test fun aClashingNameIsRefusedInThePanelAndIsNotAStep() {
        val s = opened(); val t = s.active!!
        make(s, FieldKind.Text, "Name", 0.6f)
        t.doc.let { }
        val before = t.doc.revision
        make(s, FieldKind.Text, "Name", 0.7f)
        assertNotNull(t.buildError); assertTrue(t.buildError!!.contains("already exists"), t.buildError)
        assertEquals(before, t.doc.revision); assertEquals(1, t.formFields!!.size); close(s)
    }

    @Test fun aDropDownTakesItsChoicesFromTheLines() {
        val s = opened(); val t = s.active!!
        s.chooseBuildKind(FieldKind.Dropdown); t.buildName = "Colour"; t.buildOptions = "Red\n\n  Green \nBlue"
        s.placeField(0, 0.2f, 0.6f, 0.6f, 0.64f); idle(s); load(s)
        assertEquals(listOf("Red", "Green", "Blue"), t.formFields!!.single().options); close(s)
    }

    @Test fun radioButtonsJoinOneGroup() {
        val s = opened(); val t = s.active!!
        for ((i, c) in listOf("Small", "Large").withIndex()) { if (t.buildKind != FieldKind.Radio) s.chooseBuildKind(FieldKind.Radio); t.buildName = "Size"; t.buildChoice = c; s.placeField(0, 0.2f, 0.6f + i * 0.05f, 0.24f, 0.63f + i * 0.05f); idle(s); load(s) }
        val f = t.formFields!!.single(); assertEquals("Size", f.name); assertEquals(2, f.spots.size); assertEquals(listOf("Small", "Large"), f.options); close(s)
    }

    @Test fun changingRenamingMovingAndTakingOutAFieldAreSteps() {
        val s = opened(); val t = s.active!!
        make(s, FieldKind.Text, "Name", 0.6f)
        s.pickBuildField("Name"); assertEquals("Name" to 0, t.buildPicked); assertEquals("Name", t.buildName)
        t.buildName = "Full name"; t.buildRequired = true; s.applyBuildChange(); idle(s); load(s)
        assertEquals("Full name", t.formFields!!.single().name); assertTrue(t.formFields!!.single().required)
        assertEquals("Full name" to 0, t.buildPicked, "the field stays chosen under its new name")
        s.moveBuildField(leaf.pdf.PageRect(0.3f, 0.3f, 0.7f, 0.34f)); idle(s); load(s)
        val b = t.formFields!!.single().spots.single().bounds; assertTrue(kotlin.math.abs(b.left - 0.3f) < 0.004f && kotlin.math.abs(b.top - 0.3f) < 0.004f, "${b.left},${b.top}")
        s.deleteBuildField(); idle(s); load(s)
        assertTrue(t.formFields!!.isEmpty()); assertNull(t.buildPicked); assertTrue(t.buildNote!!.contains("Took"), t.buildNote)
        s.undo(); idle(s); load(s); assertEquals(1, t.formFields!!.size); close(s)
    }

    @Test fun theTabOrderCanBeChangedWithTheArrows() {
        val s = opened(); val t = s.active!!
        make(s, FieldKind.Text, "One", 0.5f); make(s, FieldKind.Text, "Two", 0.6f); make(s, FieldKind.Text, "Three", 0.7f)
        assertEquals(listOf("One", "Two", "Three"), t.buildOrder)
        s.moveBuildOrder("Three", -1); idle(s); load(s)
        assertEquals(listOf("One", "Three", "Two"), t.buildOrder)
        s.moveBuildOrder("One", -1); idle(s); load(s)
        assertEquals(listOf("One", "Three", "Two"), t.buildOrder, "the first one cannot go earlier"); close(s)
    }

    @Test fun lettersTheFormFontCannotDrawAreRefusedInThePanel() {
        val s = opened(); val t = s.active!!
        make(s, FieldKind.Text, "Имя", 0.6f)
        assertNotNull(t.buildError); assertTrue(t.buildError!!.contains("Latin letters"), t.buildError); assertTrue(t.formFields!!.isEmpty()); close(s)
    }
}
