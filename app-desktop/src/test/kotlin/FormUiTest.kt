import kotlinx.coroutines.runBlocking
import leaf.app.AppState
import leaf.app.FormEdit
import leaf.app.orderedFields
import leaf.app.shownName
import leaf.app.summary
import leaf.pdf.FieldKind
import leaf.pdf.FormField
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Fill in form panel's behaviour on testdata/leaf-test-2-form.pdf: opening, typing, ticking, choosing, Tab, refusals and undo. */
class FormUiTest {
    private val form = File("../testdata/leaf-test-2-form.pdf")
    private val report = File("../testdata/leaf-test-1-report.pdf")
    private fun idle(s: AppState) { val end = System.nanoTime() + 30_000_000_000L; while (s.busy != null && System.nanoTime() < end) Thread.sleep(5) }
    private fun ready(f: File = form) = AppState().also { it.open(f, wait = true); it.openForm(); runBlocking { it.loadForm(it.active!!) } }
    private fun done(s: AppState) = s.tabs.toList().forEach { it.close() }
    private fun reload(s: AppState) = runBlocking { s.loadForm(s.active!!) }
    private fun AppState.field(n: String): FormField = active!!.formFields!!.first { it.name == n }

    @Test fun theFormPanelClosesTheOthersAndTheOtherWayRound() {
        val s = ready()
        assertTrue(s.formOpen)
        s.openNotes(); assertFalse(s.formOpen); assertTrue(s.notesOpen)
        s.openForm(); assertTrue(s.formOpen); assertFalse(s.notesOpen)
        s.openSearch(); assertFalse(s.formOpen); assertTrue(s.searchOpen)
        done(s)
    }

    @Test fun withNoFileTheCardAsksForOneAndOpensWhenChosen() {
        val s = AppState()
        assertFalse(s.openForm())
        s.open(form, wait = true)
        assertTrue(s.formOpen)
        done(s)
    }

    @Test fun aFlatPdfHasNoFields() {
        val s = ready(report)
        assertEquals(emptyList(), s.active!!.formFields)
        done(s)
    }

    @Test fun clickingATextFieldOpensItAndEnterWritesIt() {
        val s = ready()
        s.clickField(s.field("email"), 0)
        assertNotNull(s.active!!.formEdit); assertTrue(s.formEditing)
        s.saveField(s.active!!.formEdit!!, "  a@b.org  "); idle(s); reload(s)
        assertNull(s.active!!.formEdit); assertFalse(s.formEditing)
        assertEquals(listOf("a@b.org"), s.field("email").values)
        assertTrue(s.doc!!.dirty)
        s.undo(); idle(s); reload(s); assertEquals(emptyList(), s.field("email").values)
        done(s)
    }

    @Test fun anUnchangedOrEmptyFieldWritesNothing() {
        val s = ready()
        s.clickField(s.field("full_name"), 0); s.saveField(s.active!!.formEdit!!, "Amina Wanjiru"); idle(s)
        s.clickField(s.field("email"), 0); s.saveField(s.active!!.formEdit!!, "   "); idle(s)
        assertFalse(s.doc!!.dirty); assertFalse(s.doc!!.canUndo)
        s.clickField(s.field("email"), 0); s.cancelField(); assertNull(s.active!!.formEdit)
        done(s)
    }

    @Test fun escapeLeavesAnEditWithoutSaving() {
        val s = ready()
        s.clickField(s.field("email"), 0); val e = s.active!!.formEdit!!
        s.cancelField(); s.saveField(e, "stale"); idle(s)
        assertFalse(s.doc!!.dirty, "a save from a box that was already closed does nothing")
        done(s)
    }

    @Test fun boxesAndRadiosAreToggledByAClick() {
        val s = ready()
        s.clickField(s.field("fruit"), 0); idle(s); reload(s)
        assertEquals(listOf("Yes"), s.field("fruit").values)
        s.clickField(s.field("veg"), 0); idle(s); reload(s)
        assertEquals(emptyList(), s.field("veg").values, "a ticked box clears when clicked")
        val radio = s.field("heard")
        val other = radio.spots.indexOfFirst { it.choice != "A poster" }
        s.clickField(radio, other); idle(s); reload(s)
        assertEquals(listOf(radio.spots[other].choice), s.field("heard").values)
        done(s)
    }

    @Test fun aDropdownOpensItsListAndAChoiceFillsItInAndCloses() {
        val s = ready()
        val f = s.field("plot_size")
        s.clickField(f, 0); assertNotNull(s.active!!.formChoice); assertTrue(s.formEditing)
        val pick = f.options.first { it !in f.values }
        s.chooseOption(f, pick); idle(s); reload(s)
        assertNull(s.active!!.formChoice); assertEquals(listOf(pick), s.field("plot_size").values)
        s.clickField(s.field("plot_size"), 0); s.closeChoice(); assertNull(s.active!!.formChoice)
        done(s)
    }

    @Test fun tabGoesToTheNextFieldInReadingOrder() {
        val s = ready()
        val order = orderedFields(s.active!!.formFields!!)
        assertEquals("full_name", order.first().name, "the top of page one comes first")
        assertTrue(order.indexOfFirst { it.name == "email" } > order.indexOfFirst { it.name == "full_name" })
        assertTrue(order.indexOfFirst { it.name == "agree_rules" } > order.indexOfFirst { it.name == "city" }, "page two comes after page one")
        s.clickField(s.field("full_name"), 0)
        s.saveField(s.active!!.formEdit!!, "Amina W", moveBy = 1); idle(s)
        assertEquals("email", s.active!!.formEdit!!.name, "Tab opens the next field for typing")
        s.saveField(s.active!!.formEdit!!, "", moveBy = -1)
        assertEquals("full_name", s.active!!.formEdit!!.name, "Shift+Tab goes back")
        done(s)
    }

    @Test fun textTheFieldCannotDrawKeepsTheBoxOpenAndSaysWhy() {
        val s = ready()
        s.clickField(s.field("email"), 0); val e = s.active!!.formEdit!!
        s.saveField(e, "Привет"); idle(s)
        assertTrue(s.formEditing || s.message != null, "nothing is silently dropped")
        assertFalse(s.doc!!.dirty)
        done(s)
    }

    @Test fun aListedNameReadsAsWords() {
        assertEquals("Full name", s0("full_name").shownName())
        assertEquals("Start date", s0("start_date").shownName())
        assertEquals("Empty", s0("email").summary()); assertEquals("Ticked", s0("veg").summary()); assertEquals("Not ticked", s0("fruit").summary())
        assertEquals(FieldKind.Radio, s0("heard").kind)
    }

    private fun s0(n: String): FormField = ready().let { s -> s.field(n).also { done(s) } }

    @Test fun closingThePanelPutsEverythingDown() {
        val s = ready()
        s.clickField(s.field("email"), 0); assertTrue(s.formEditing)
        s.closeForm(); assertFalse(s.formOpen); assertFalse(s.formEditing); assertNull(s.active!!.chosenField)
        done(s)
    }

    @Suppress("unused") private val keep = FormEdit("x", 0)
}
