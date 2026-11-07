import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=120):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F067 compare") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    same = L.copy("leaf-test-1-report (merged).pdf")
    other = L.copy("leaf-test-2-form.pdf")
    L.open(rep)
    L.cmd("compare"); L.call("wait", ms=800)
    L.check("T-F067-01", "F067", L.state()["panel"] == "Compare with another PDF" and L.has("None chosen yet"), "palette opens Compare asking for the other PDF", L.shot("f067-open"))
    L.call("answer_dialogs", paths=[other])
    L.click("Choose the other PDF...", exact=True); L.call("wait", ms=600)
    L.click("Compare them", exact=True); idle(L); L.call("wait", ms=1000)
    L.check("T-F067-02", "F067", L.has("differ") and L.has("Go to page 1") and L.state()["unsaved"] is False, "two different files list the pages that differ with their words, and nothing changes", L.shot("f067-diff"))
    L.call("answer_dialogs", paths=[same])
    L.click("Choose a different PDF...", exact=True); L.call("wait", ms=600)
    L.click("Compare them", exact=True); idle(L); L.call("wait", ms=1000)
    L.check("T-F067-03", "F067", L.has("pages differ") or L.has("page differs") or L.has("They match"), "the report against its merged copy gives a plain verdict", L.shot("f067-merged"))
