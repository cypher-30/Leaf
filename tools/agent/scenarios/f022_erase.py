import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def text(L, page=1):
    return L.call("read_open_document", page=page)["text"] or ""

with Leaf("F022 erase") as L:
    path = L.copy("leaf-test-1-report.pdf")
    L.open(path)
    L.cmd("erase")
    L.call("wait", ms=800)
    st = L.state()
    L.check("T-F022-01", "F022", st["panel"] == "Erase text or whiteout", f"palette command opens the panel (panel={st['panel']})", L.shot("f022-open"))
    L.check("T-F022-02", "F022", "Honey" in text(L), "the title words are in the page before erasing")

    # drag over "Honey" in the title of page 1 (the title is at about y 490 once the tab strip is counted in a 1280x860 window)
    L.call("drag", x1=515, y1=422, x2=645, y2=469)  # 46 px higher since the toolbar became one line (2026-11-22)
    L.call("wait", ms=1500)
    st = L.state()
    t = text(L)
    L.check("T-F022-03", "F022", "Honey" not in t and "Bee" in t, f"a dragged box takes out the words under it and keeps the rest (page text now starts: {t[:40]!r})", L.shot("f022-erased"))
    L.check("T-F022-04", "F022", st["unsaved"] is True and st["can_undo"] is True, "the change is unsaved and undoable")
    L.check("T-F022-05", "F022", L.has("Took out"), "the panel says what was taken out")

    # Ctrl+Z brings it back
    L.key("ctrl+z"); L.call("wait", ms=1200)
    L.check("T-F022-06", "F022", "Honey" in text(L), "Ctrl+Z puts the words back")

    # a box over paper with no words is refused and is not a step
    L.call("drag", x1=300, y1=585, x2=700, y2=640)
    L.call("wait", ms=1200)
    L.check("T-F022-07", "F022", L.has("no words of the page"), "a box with no words under it is refused in plain words", L.shot("f022-refused"))

    # cover with a box: the words stay in the file
    L.click("Cover with a box"); L.call("wait", ms=400)
    L.check("T-F022-08", "F022", L.has("Open Redact instead") and L.has("still in the file"), "cover mode explains that the words stay in the file and points to Redact", L.shot("f022-cover"))
    L.call("drag", x1=515, y1=422, x2=645, y2=469)  # 46 px higher since the toolbar became one line (2026-11-22)
    L.call("wait", ms=1500)
    L.check("T-F022-09", "F022", "Honey" in text(L) and L.has("Covered a box"), "a box covers the words but they are still in the file")

    # Esc closes the panel
    L.key("escape")
    L.check("T-F022-10", "F022", L.state()["panel"] is None, "Esc closes the panel")
