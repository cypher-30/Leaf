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

with Leaf("F031 find blanks") as L:
    L.try_call("set_window", width=1280, height=1100)
    L.open(L.copy("leaf-test-7-flatform.pdf"))
    L.cmd("formbuild"); L.call("wait", ms=1000)
    L.click("Look for blanks", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F031-01", "F031", L.has("Found 2 text boxes and 2 tick boxes") and L.has("dashed outlines"), "Look for blanks finds the two lines and two squares and says they are only suggestions", L.shot("f031-found"))
    L.check("T-F031-02", "F031", L.state()["unsaved"] is False, "finding changes nothing in the file")
    L.click("Add all 4", exact=True); idle(L); L.call("wait", ms=1500)
    st = L.state()
    L.check("T-F031-03", "F031", L.has("Added 4 boxes") and st["unsaved"] is True and st["can_undo"] is True, "Add all puts the four boxes in, one undoable step", L.shot("f031-added"))
    L.cmd("form"); L.call("wait", ms=1200)
    L.check("T-F031-04", "F031", L.has("Full name") and L.has("I agree to the terms"), "Fill in form lists the new fields by their labels", L.shot("f031-fill"))
