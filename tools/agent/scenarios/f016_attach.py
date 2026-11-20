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

with Leaf("F016 attached files") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    extra = L.copy("leaf-test-2-form.pdf")
    L.open(rep)
    L.cmd("attachments"); L.call("wait", ms=1200)
    L.check("T-F016-01", "F016", L.state()["panel"] == "Attached files" and L.has("This PDF has no attached files."), "palette opens Attached files and says there are none", L.shot("f016-empty"))
    L.call("answer_dialogs", paths=[extra])
    L.click("Attach a file...", exact=True); idle(L); L.call("wait", ms=1200)
    st = L.state()
    L.check("T-F016-02", "F016", L.has("1 attached file") and L.has("leaf-test-2-form.pdf") and st["unsaved"] is True and st["can_undo"] is True, "attaching lists the file and is one undo step", L.shot("f016-attached"))
    L.click("Take it out of the PDF", exact=True); idle(L); L.call("wait", ms=1200)
    L.check("T-F016-03", "F016", L.has("This PDF has no attached files."), "taking it out empties the list", L.shot("f016-removed"))
    L.call("answer_dialogs", paths=[extra])
    L.click("Pin a file to page 1...", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F016-04", "F016", L.has("1 attached file") and L.has("pinned to page 1") and L.state()["can_undo"] is True,
            "pinning a file lists it and says it is a paperclip on page 1 (the clip itself is checked by AttachmentsTest)", L.shot("f016-pinned"))
