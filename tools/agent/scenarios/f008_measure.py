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

with Leaf("F008 snapshot and measure") as L:
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("measure"); L.call("wait", ms=800)
    L.check("T-F008-01", "F008", L.state()["panel"] == "Snapshot and measure" and L.has("Drag on a page to begin."), "palette opens the panel and asks for a drag", L.shot("f008-open"))
    L.call("drag", x1=400, y1=300, x2=700, y2=500); idle(L); L.call("wait", ms=1500)
    L.check("T-F008-02", "F008", L.has("Copy the picture") and L.has("Save as a file...") and L.state()["unsaved"] is False, "Snapshot shows the picture with copy and save, and changes nothing", L.shot("f008-snapshot"))
    L.click("Magnify", exact=True); L.call("drag", x1=400, y1=300, x2=600, y2=400); idle(L); L.call("wait", ms=1500)
    L.check("T-F008-03", "F008", not L.has("Copy the picture"), "Magnify shows it bigger without copy buttons", L.shot("f008-magnify"))
    L.click("Distance", exact=True); L.call("drag", x1=300, y1=300, x2=600, y2=300); L.call("wait", ms=600)
    L.check("T-F008-04", "F008", L.has("Distance: ") and L.has("mm"), "Distance gives a length in millimetres", L.shot("f008-distance"))
    L.click("in", exact=True); L.call("wait", ms=500)
    L.check("T-F008-05", "F008", L.has("Distance: ") and L.has(" in"), "switching the unit rewrites the same reading in inches", L.shot("f008-inches"))
    L.click("Area", exact=True); L.call("drag", x1=300, y1=300, x2=500, y2=450); L.call("wait", ms=600)
    L.check("T-F008-06", "F008", L.has("Width ") and L.has("area "), "Area gives width, height and area", L.shot("f008-area"))
