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

with Leaf("F063 read words in a box") as L:
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("readbox"); L.call("wait", ms=800)
    L.check("T-F063-01", "F063", L.state()["panel"] == "Read words in a box" and L.has("Drag a box on the page to begin."), "palette command opens the panel and asks for a drag", L.shot("f063-open"))
    L.call("drag", x1=430, y1=424, x2=730, y2=474); idle(L); L.call("wait", ms=800)  # 46 px higher: one-line toolbar
    L.check("T-F063-02", "F063", L.has("The Honey Bee") and L.has("the page's own words") and L.state()["unsaved"] is False, "a box over the title gives its words from the page's own text, and changes nothing", L.shot("f063-words"))
    L.click("Copy the words", exact=True); L.call("wait", ms=500)
    L.check("T-F063-03", "F063", L.has("Copied."), "Copy the words says it copied", L.shot("f063-copied"))

    L.open(L.copy("leaf-test-3-scan.pdf")); L.call("wait", ms=1500)
    L.cmd("readbox"); L.call("wait", ms=800)
    L.call("drag", x1=300, y1=180, x2=880, y2=420); idle(L); L.call("wait", ms=1500)
    L.check("T-F063-04", "F063", L.has("reading the picture of the page (OCR)") and L.has("Reading a picture can get letters wrong"), "on a scan Leaf reads the picture (OCR) and warns it can be wrong", L.shot("f063-ocr"))
