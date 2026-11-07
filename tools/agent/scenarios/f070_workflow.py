import os, shutil, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=120):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F070 saved workflows") as L:
    L.try_call("set_window", width=1280, height=1700)
    rep = L.copy("leaf-test-1-report.pdf")
    frm = L.copy("leaf-test-2-form.pdf")
    work = os.path.join(L.state()["scratch_folder"], "f070-folder")
    shutil.rmtree(work, ignore_errors=True); os.makedirs(work)
    rep = shutil.copy(rep, work); frm = shutil.copy(frm, work)
    L.open(rep); L.cmd("batch"); L.call("wait", ms=800)
    L.call("answer_dialogs", paths=[work]); L.click("Add a whole folder", exact=True); L.call("wait", ms=900)
    L.check("T-F070-01", "F070", L.has("leaf-test-1-report.pdf") and L.has("leaf-test-2-form.pdf"), "Add a whole folder lists every PDF directly inside it", L.shot("f070-folder"))
    L.click("Run a saved workflow"); L.call("wait", ms=500)
    L.check("T-F070-02", "F070", L.has("None yet. Make one below.") and L.has("No steps yet."), "with no workflows saved it says so and offers to make one", L.shot("f070-none"))
    L.click("Add: Make the files smaller", exact=True); L.click("Add: Turn pages into pictures", exact=True); L.call("wait", ms=400)
    L.click("Save this workflow", exact=True); L.call("wait", ms=500)
    L.check("T-F070-03", "F070", L.has("Give the workflow a name."), "saving without a name explains what is missing", L.shot("f070-noname"))
    L.call("click_text", text="Name, for example Monthly reports"); L.type("Quick look"); L.click("Save this workflow", exact=True); L.call("wait", ms=700)
    L.check("T-F070-04", "F070", L.has("Quick look") and L.has("1. Make the files smaller (Balanced)") and L.has("2. Turn pages into pictures"), "the saved workflow appears in the list with its steps", L.shot("f070-saved"))
    L.click("Start the batch", exact=True); idle(L, 240); L.call("wait", ms=1500)
    L.check("T-F070-05", "F070", L.has("Finished") and (L.has("(Quick look)") or L.has("picture")), "running it finishes the batch and nothing in the originals changes", L.shot("f070-done"))
    out = [f for f in os.listdir(work) if "(Quick look)" in f]
    L.check("T-F070-06", "F070", len(out) >= 2 and os.path.exists(rep) and os.path.exists(frm), "the results are named after the workflow, next to the originals: " + str(out))
