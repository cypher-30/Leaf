import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=90):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F043/F048 combine pages") as L:
    L.try_call("set_window", width=1280, height=1500)
    rep = L.copy("leaf-test-1-report.pdf")
    other = L.copy("leaf-test-2-form.pdf")
    L.open(rep)
    L.cmd("combine"); L.call("wait", ms=800)
    L.check("T-F043-01", "F043", L.state()["panel"] == "Combine pages" and L.has("11 pages will become 6 sheets"), "palette command opens the panel and says how many sheets 11 pages will make", L.shot("f043-open"))
    L.click("4 pages per sheet", exact=True); L.call("wait", ms=300)
    L.check("T-F043-02", "F043", L.has("11 pages will become 3 sheets"), "choosing 4 per sheet updates the sheet count")
    L.click("Put the pages on sheets", exact=True); idle(L); L.call("wait", ms=1800)
    st = L.state()
    L.check("T-F043-03", "F043", st["pages"] == 3 and st["unsaved"] is True and st["can_undo"] is True and L.has("11 pages are now 3 sheets of 4"), "11 pages become 3 sheets in one undoable step", L.shot("f043-4up"))
    L.key("ctrl+z"); idle(L); L.call("wait", ms=1200)
    L.check("T-F043-04", "F043", L.state()["pages"] == 11, "Ctrl+Z brings the 11 pages back")
    L.click("Booklet", exact=True); L.call("wait", ms=300)
    L.check("T-F043-05", "F043", L.has("booklet of 6 sides (3 sheets)") and L.has("flip on the short edge"), "the booklet part counts the sides (11 pages pad to 12 pages on 3 sheets) and says how to print")
    L.click("Make the booklet", exact=True); idle(L); L.call("wait", ms=1800)
    L.check("T-F043-06", "F043", L.state()["pages"] == 6 and L.has("booklet of 6 sides"), "11 pages become a booklet of 6 sides", L.shot("f043-booklet"))
    L.key("ctrl+z"); idle(L); L.call("wait", ms=1000)

    L.click("One page", exact=True); L.call("wait", ms=300)
    L.check("T-F043-07", "F043", L.has("11 pages will become 1 long page"), "the One page part says what will happen")
    L.click("Join into one page", exact=True); idle(L); L.call("wait", ms=1800)
    L.check("T-F043-08", "F043", L.state()["pages"] == 1 and L.has("are now one long page"), "11 pages become one long page (F043 'one large page')", L.shot("f043-onepage"))
    L.key("ctrl+z"); idle(L); L.call("wait", ms=1000)

    L.click("Over a PDF", exact=True); L.call("wait", ms=300)
    L.call("answer_dialogs", paths=[other])
    L.click("Choose the other PDF...", exact=True); L.call("wait", ms=600)
    L.click("Only the page I am on (page 1)", exact=False); L.call("wait", ms=200)
    L.click("Put it on the pages", exact=True); idle(L); L.call("wait", ms=1800)
    L.check("T-F048-01", "F048", L.has("Put \"leaf-test-2-form.pdf\" on top of page 1") and L.state()["unsaved"] is True, "another PDF goes on top of the chosen page, one undoable step", L.shot("f048-overlay"))
