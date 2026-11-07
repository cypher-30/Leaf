import os, re, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=90):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F060 repair") as L:
    L.try_call("set_window", width=1280, height=1500)
    good = L.copy("leaf-test-1-report.pdf")
    broken = os.path.join(os.path.dirname(good), "broken-report.pdf")
    data = open(good, "rb").read().decode("latin-1")
    open(broken, "wb").write(re.sub(r"startxref\s+\d+", "startxref\n1", data).encode("latin-1"))
    L.open(good)
    L.cmd("repair"); L.call("wait", ms=800)
    L.check("T-F060-01", "F060", L.has("Repair a damaged PDF") and L.has("No damaged file chosen yet"), "the repair command opens its page asking for the damaged file", L.shot("f060-open"))
    L.call("answer_dialogs", paths=[broken])
    L.click("Choose the damaged PDF", exact=True); L.call("wait", ms=600)
    L.click("Make a repaired copy", exact=True); idle(L); L.call("wait", ms=1200)
    L.check("T-F060-02", "F060", L.has("Rebuilt: 11 of 11 pages kept") and L.has("broken-report (repaired).pdf") and L.has("Open the repaired copy"), "a file with a broken index is rebuilt with all 11 pages into a copy next to it", L.shot("f060-done"))
    L.check("T-F060-03", "F060", os.path.exists(broken) and os.path.exists(os.path.join(os.path.dirname(broken), "broken-report (repaired).pdf")), "both the original and the repaired copy exist")
    L.click("Open the repaired copy", exact=True); L.call("wait", ms=2000)
    L.check("T-F060-04", "F060", "repaired" in (L.state().get("title") or L.state().get("file") or "") or L.has("broken-report (repaired).pdf"), "the repaired copy opens in a tab", L.shot("f060-opened"))
