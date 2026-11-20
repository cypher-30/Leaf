import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F047: add pages from another PDF at a chosen place, or after every few pages, in one undoable step.
with Leaf("F047 insert pages") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf")
    L.open(rep); L.cmd("organise"); L.call("wait", ms=1000)
    L.call("answer_dialogs", paths=[frm]); L.click("Add pages from another PDF"); L.call("wait", ms=1500)
    L.t("T-F047-01", "F047", "choosing the PDF asks which pages and where",
        lambda: (any(d.startswith("insert:") for d in L.state()["dialogs"]) and L.has("Add pages from leaf-test-2-form.pdf") and L.has("After every few pages"), str(L.state()["dialogs"])), "f047-ask")
    def every():
        L.click("After every few pages"); L.call("wait", ms=400)
        box = [n for n in L.tree(limit=400) if n["editable"]][-1]
        L.call("click", x=box["x"], y=box["y"]); L.type("4"); L.call("wait", ms=400)
        ok_text = L.has("will be added 2 times")
        L.click("Add the pages"); L.call("wait", ms=2500)
        st = L.state()
        return ok_text and st["pages"] == 15 and not st["dialogs"] and st["unsaved"] is True, "pages=%s dialogs=%s" % (st["pages"], st["dialogs"])
    L.t("T-F047-02", "F047", "after every 4 pages adds both form pages twice (11 -> 15) as one step", every, "f047-every")
    def undo():
        L.key("ctrl+z"); L.call("wait", ms=1500)
        return L.state()["pages"] == 11, "pages=%s" % L.state()["pages"]
    L.t("T-F047-03", "F047", "one Undo takes all the added pages away", undo)
