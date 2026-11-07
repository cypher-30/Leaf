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

with Leaf("F007 read aloud") as L:
    L.try_call("set_window", width=1280, height=1100)
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("readaloud"); L.call("wait", ms=1500)
    L.check("T-F007-01", "F007", L.state()["panel"] == "Read aloud" and L.has("Pretend Voice One") and L.has("Read page 1"), "palette opens Read aloud and lists the installed voices (pretend ones under the driver, so no sound)", L.shot("f007-open"))
    L.click("Fast", exact=True)
    L.click("Read page 1", exact=True); idle(L); L.call("wait", ms=800)
    L.check("T-F007-02", "F007", L.has("Reading page 1 aloud") and L.has("Stop") and L.state()["unsaved"] is False, "reading shows what is being read with a Stop button and changes nothing", L.shot("f007-reading"))
    L.click("Stop", exact=True); L.call("wait", ms=600)
    L.check("T-F007-03", "F007", not L.has("Reading page 1 aloud"), "Stop ends it", L.shot("f007-stopped"))
    L.open(L.copy("leaf-test-3-scan.pdf")); L.call("wait", ms=1200)
    L.cmd("readaloud"); L.call("wait", ms=1200)
    L.click("Read page 1", exact=True); idle(L); L.call("wait", ms=1000)
    L.check("T-F007-04", "F007", L.has("no real words to read"), "a scan says it has no words to read and points to OCR", L.shot("f007-scan"))
