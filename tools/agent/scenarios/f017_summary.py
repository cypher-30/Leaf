import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

with Leaf("F017 notes summary") as L:
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("notessummary"); L.call("wait", ms=1500)
    L.check("T-F017-01", "F017", L.state()["panel"] == "Notes summary" and L.has("This PDF has no notes."), "a file with no notes says so", L.shot("f017-none"))
    L.cmd("notes"); L.call("wait", ms=800)
    L.click("Comment C", exact=True)
    L.call("click", x=500, y=540); L.call("wait", ms=500)
    edit = [n for n in L.tree() if n["editable"]]
    L.call("click", x=edit[0]["x"], y=edit[0]["y"]); L.type("Check this figure")
    btn = L.node("Add comment", exact=True)
    L.call("click", x=btn["x"], y=btn["y"]); L.call("wait", ms=800)
    L.cmd("notessummary"); L.call("wait", ms=1500)
    L.check("T-F017-02", "F017", L.has("Comment: Check this figure") and L.has("Page 1") and L.has("Copy"), "a comment just made shows in the summary with Copy available", L.shot("f017-filled"))
