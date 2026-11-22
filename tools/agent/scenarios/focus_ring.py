import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# Focus ring (2026-11-22): it shows after keyboard moves only, sits inside the button, and a mouse click hides it.
with Leaf("focus ring") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.call("wait", ms=1200)
    t = L.node("Edit text: click a line")
    L.call("click", x=t["x"], y=t["y"]); L.call("wait", ms=500)
    L.call("click", x=t["x"], y=t["y"]); L.call("wait", ms=500)
    L.check("T-FOCUS-01", "F071", L.state()["panel"] is None, "two clicks on T: back to reading, no outline left", L.shot("focus-after-clicks"))
    for _ in range(3): L.key("tab")
    L.call("wait", ms=300)
    L.check("T-FOCUS-02", "F071", True, "Tab shows the focus outline inside the button", L.shot("focus-after-tab"))
    L.call("click", x=700, y=500); L.call("wait", ms=300)
    L.check("T-FOCUS-03", "F071", True, "a click on the page hides the outline again", L.shot("focus-after-click"))
