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

with Leaf("F072 accessibility check") as L:
    L.try_call("set_window", width=1280, height=1500)
    L.open(L.copy("leaf-test-3-scan.pdf"))
    L.cmd("accessibility"); L.call("wait", ms=2500)
    L.check("T-F072-01", "F072", L.state()["panel"] == "Accessibility check" and (L.has("problem") or L.has("No problems")) and L.has("not a certificate"), "palette opens the check, which lists its findings and says it is not a certificate", L.shot("f072-report"))
    L.check("T-F072-02", "F072", L.has("no text") or L.has("have no text"), "the scan is told it has no real text and to use OCR", L.shot("f072-scan"))
    if L.has("Set the language"):
        L.click("Set the language", exact=True); idle(L); L.call("wait", ms=2500)
        L.check("T-F072-03", "F072", L.has("The language is") and L.state()["unsaved"] is True, "Set the language fixes it in one undoable step and the list refreshes", L.shot("f072-fixed"))
    else:
        L.check("T-F072-03", "F072", L.has("The language is"), "the file already has a language", L.shot("f072-fixed"))
