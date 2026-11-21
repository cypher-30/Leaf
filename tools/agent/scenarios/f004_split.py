import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F004: two open files side by side (palette, swap, scroll together, close), and F067 Compare's "Show them side by side".
def beside(L):
    return [t["name"] for t in L.state()["tabs"] if t.get("beside")]
def front(L):
    return [t["name"] for t in L.state()["tabs"] if t.get("active")]

with Leaf("F004 side by side") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf")
    L.open(rep); L.call("wait", ms=800)
    L.cmd("beside"); L.call("wait", ms=500)
    L.t("T-F004-10", "F004", "with one file open, side by side says to open a second", lambda: (L.has("Open a second PDF first") and beside(L) == [], ""))
    L.open(frm); L.call("wait", ms=1000)
    def show():
        L.cmd("beside"); L.call("wait", ms=2000)
        return beside(L) == ["leaf-test-1-report.pdf"] and front(L) == ["leaf-test-2-form.pdf"] and L.has("Make this the main side") and L.has("Scroll together"), "beside=%s front=%s" % (beside(L), front(L))
    L.t("T-F004-11", "F004", "the palette shows the other open file beside, read only", show, "f004-beside")
    def swap():
        L.click("Make this the main side", exact=True); L.call("wait", ms=2000)
        return front(L) == ["leaf-test-1-report.pdf"] and beside(L) == ["leaf-test-2-form.pdf"], "beside=%s front=%s" % (beside(L), front(L))
    L.t("T-F004-12", "F004", "Make this the main side swaps the two", swap, "f004-swapped")
    def close():
        b = L.node("Stop showing")
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=800)
        return beside(L) == [] and len(L.state()["tabs"]) == 2, "beside=%s" % beside(L)
    L.t("T-F004-13", "F004", "closing the side pane keeps both files open in their tabs", close)

with Leaf("F067 compare side by side") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf")
    L.open(rep); L.cmd("compare"); L.call("wait", ms=800)
    L.call("answer_dialogs", paths=[frm]); L.click("Choose the other PDF...", exact=True); L.call("wait", ms=800)
    def compare_side():
        L.click("Show them side by side", exact=True); L.call("wait", ms=3000)
        return front(L) == ["leaf-test-1-report.pdf"] and beside(L) == ["leaf-test-2-form.pdf"], "beside=%s front=%s" % (beside(L), front(L))
    L.t("T-F067-10", "F067", "Compare opens the other PDF beside this one, scrolling together", compare_side, "f067-beside")
