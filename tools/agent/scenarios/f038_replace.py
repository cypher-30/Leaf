import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F038: replace the chosen pages with pages from another PDF, in one undoable step.
with Leaf("F038 replace pages") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf")
    L.open(rep); L.cmd("organise"); L.call("wait", ms=1000)
    L.t("T-F038-01", "F038", "Organise has a Replace with pages from a PDF button",
        lambda: (L.has("Replace with pages from a PDF..."), "button shown"), "f038-none")
    def ask():
        p = L.node("Page 3", exact=True); L.call("click", x=p["x"], y=p["y"]); L.call("wait", ms=300)
        L.call("answer_dialogs", paths=[frm]); L.click("Replace with pages from a PDF..."); L.call("wait", ms=1500)
        return (any(d.startswith("insert:") for d in L.state()["dialogs"]) and L.has("Replace pages with pages from leaf-test-2-form.pdf")
                and L.has("Page 3 of this file comes out"), str(L.state()["dialogs"]))
    L.t("T-F038-02", "F038", "choosing a page and a PDF asks which of its pages go in", ask, "f038-ask")
    def replace():
        L.click("Replace the pages"); L.call("wait", ms=2500)
        st = L.state()
        return st["pages"] == 12 and not st["dialogs"] and st["unsaved"] is True and L.has("Replaced 1 page"), "pages=%s dialogs=%s" % (st["pages"], st["dialogs"])
    L.t("T-F038-03", "F038", "page 3 out, both form pages in (11 -> 12)", replace, "f038-done")
    def undo():
        L.key("ctrl+z"); L.call("wait", ms=1500)
        return L.state()["pages"] == 11, "pages=%s" % L.state()["pages"]
    L.t("T-F038-04", "F038", "one Undo puts the old page back", undo)
