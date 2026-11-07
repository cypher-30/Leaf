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

with Leaf("F061 colours") as L:
    L.try_call("set_window", width=1280, height=1500)
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("marks"); L.call("wait", ms=800)
    L.click("Colours", exact=True); L.call("wait", ms=400)
    L.check("T-F061-01", "F061", L.has("Change how the colours of the chosen pages look") and L.has("Greys only") and L.has("Opposite colours"), "the Colours part explains both choices in plain words", L.shot("f061-open"))
    L.click("Opposite colours", exact=True); L.click("Change the colours", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F061-02", "F061", L.has("Colours changed (opposite colours) on 11 pages") and L.state()["unsaved"] is True and L.state()["can_undo"] is True, "one press changes every page, one undoable step", L.shot("f061-invert"))
    L.key("ctrl+z"); idle(L); L.call("wait", ms=800)
    L.click("Greys only", exact=True); L.click("Change the colours", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F061-03", "F061", L.has("Colours changed (greys only) on 11 pages"), "greys only works too", L.shot("f061-grey"))
