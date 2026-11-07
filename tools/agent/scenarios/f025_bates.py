import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=60):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F025 Bates numbers") as L:
    L.try_call("set_window", width=1280, height=1500)
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("marks"); L.call("wait", ms=800)
    L.click("Bates", exact=True); L.call("wait", ms=400)
    L.check("T-F025-01", "F025", L.has("Bates numbers give every page") and L.has("The first page will read: 000001"), "the Bates part explains itself and shows the first label", L.shot("f025-open"))
    ed = sorted([n for n in L.tree(limit=400) if n["editable"] and n["x"] > 940], key=lambda n: n["y"])
    prefix = ed[0]  # the words-before box is the first editable one (the page range box only shows for typed ranges)
    L.call("click", x=prefix["x"], y=prefix["y"]); L.type("ACME-")
    L.call("wait", ms=300)
    L.check("T-F025-02", "F025", L.has("The first page will read: ACME-000001"), "typing a prefix updates the preview label", L.shot("f025-prefix"))
    L.click("Add Bates numbers", exact=True); idle(L); L.call("wait", ms=1200)
    L.check("T-F025-03", "F025", L.has("Bates numbers ACME-000001 onwards added to 11 pages") and L.state()["can_undo"] is True and L.state()["unsaved"] is True, "adding stamps every page, one undoable step", L.shot("f025-done"))
    L.key("ctrl+z"); idle(L); L.call("wait", ms=800)
    L.check("T-F025-04", "F025", L.state()["unsaved"] is False and L.state()["can_undo"] is False, "Ctrl+Z takes them all off in one step")
