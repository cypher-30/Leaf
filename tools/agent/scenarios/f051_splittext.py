import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=90):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F051 split by words") as L:
    L.try_call("set_window", width=1280, height=1500)
    rep = L.copy("leaf-test-1-report.pdf")
    L.open(rep)
    L.cmd("split"); L.call("wait", ms=1000)
    L.click("By words on the page", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F051-01", "F051", L.has("A new file starts on each page that has the words you type") and L.has("Type the words a page starts with"), "the new way explains itself and asks for words", L.shot("f051-open"))
    ed = sorted([n for n in L.tree(limit=400) if n["editable"]], key=lambda n: n["y"])
    box = next(n for n in ed if n["y"] > 300)
    L.call("click", x=box["x"], y=box["y"]); L.type("^\d+\. [A-Z]"); L.call("wait", ms=800)
    L.check("T-F051-02", "F051", L.has("files") and not L.has("Type the words a page starts with"), "a pattern for chapter headings makes a preview of new files", L.shot("f051-plan"))
    L.type("zzzz"); L.call("wait", ms=600)
    L.check("T-F051-03", "F051", L.has("No page has"), "words no page has are refused in plain words", L.shot("f051-none"))
