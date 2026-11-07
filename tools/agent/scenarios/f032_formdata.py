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

with Leaf("F032 form answers files") as L:
    L.try_call("set_window", width=1280, height=1300)
    work = L.state()["scratch_folder"]
    form = L.copy("leaf-test-2-form.pdf")
    L.open(form)
    L.cmd("form"); L.call("wait", ms=1200)
    out = os.path.join(work, "my answers.xfdf")
    L.call("answer_dialogs", paths=[out])
    L.click("Save the answers to a file...", exact=True); idle(L); L.call("wait", ms=800)
    ok = os.path.isfile(out) and "<xfdf" in open(out, encoding="utf-8", errors="replace").read()
    L.check("T-F032-01", "F032", ok and L.has("Saved the answers to \"my answers.xfdf\""), "Save the answers writes an XFDF file and says so", L.shot("f032-saved"))

    # a second copy of the form: fill it from that file
    other = L.copy("leaf-test-2-form.pdf", as_name="second copy.pdf")
    L.open(other); L.call("wait", ms=800)
    L.cmd("form"); L.call("wait", ms=1000)
    L.call("answer_dialogs", paths=[out])
    L.click("Fill in from a file...", exact=True); idle(L); L.call("wait", ms=1200)
    st = L.state()
    L.check("T-F032-02", "F032", L.has("Filled in") and L.has("answers from \"my answers.xfdf\"") and st["unsaved"] is True and st["can_undo"] is True, "Fill in from a file puts the answers in, unsaved and undoable", L.shot("f032-filled"))

    # a file that is not an answers file is refused in plain words
    junk = os.path.join(work, "notes.txt"); open(junk, "w").write("not an answers file")
    L.call("answer_dialogs", paths=[junk])
    L.click("Fill in from a file...", exact=True); idle(L); L.call("wait", ms=1000)
    L.check("T-F032-03", "F032", L.has("could not read that file") or L.has("Could not fill in"), "a wrong file is refused in plain words", L.shot("f032-bad"))
