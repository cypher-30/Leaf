import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=90):
    import time
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=500)
    return False

with Leaf("F021 images") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    work = L.state()["scratch_folder"]
    L.open(rep)
    L.cmd("images")
    L.call("wait", ms=800)
    L.call("go_to_page", page=3)
    L.call("wait", ms=1500)
    L.check("T-F021-01", "F021", L.state()["panel"] == "Pictures on the page" and L.has("Pictures on page 3 (1)"), "palette command opens the panel and lists the one picture on page 3", L.shot("f021-open"))

    # click the picture on the page (below the tab strip: the picture is in the lower half of page 3)
    L.call("click", x=580, y=770)
    L.call("wait", ms=600)
    L.check("T-F021-02", "F021", L.has("Chosen picture, page 3") and L.has("1400 x 700 pixels, JPEG"), "clicking the picture chooses it and says its size and kind", L.shot("f021-picked"))

    # save it as a file (the save dialog is answered by the driver)
    target = os.path.join(work, "bee-picture.jpg")
    L.call("answer_dialogs", paths=[target])
    L.click("Save this picture as a file"); idle(L); L.call("wait", ms=800)
    ok = os.path.isfile(target) and open(target, "rb").read(2) == b"\xff\xd8"
    L.check("T-F021-03", "F021", ok and L.has("Saved the picture"), "Save this picture writes the page's own JPEG to the chosen file", L.shot("f021-saved"))
    L.check("T-F021-04", "F021", L.state()["unsaved"] is False, "saving the picture does not change the PDF")

    # swap it for another picture (the saved JPEG is a picture file we can use)
    L.call("answer_dialogs", paths=[target])
    L.click("Swap for another picture"); idle(L); L.call("wait", ms=1500)
    st = L.state()
    L.check("T-F021-05", "F021", L.has("Swapped the picture") and st["unsaved"] is True and st["can_undo"] is True, "swapping changes the picture, is unsaved and can be undone", L.shot("f021-swapped"))

    # choose it again and take it off
    L.call("click", x=580, y=770); L.call("wait", ms=600)
    L.click("Take it off the page"); idle(L); L.call("wait", ms=1500)
    L.check("T-F021-06", "F021", L.has("Took the picture off") and L.has("no pictures on this page"), "Take it off removes the picture and the panel lists none", L.shot("f021-off"))
    L.key("ctrl+z"); idle(L); L.call("wait", ms=1500)
    L.key("ctrl+z"); idle(L); L.call("wait", ms=1500)
    L.check("T-F021-07", "F021", L.has("Pictures on page 3 (1)") and L.state()["unsaved"] is False, "two Ctrl+Z bring the original picture back and the file is as saved")

    # Esc: first lets go (nothing chosen here), then closes
    L.key("escape")
    L.check("T-F021-08", "F021", L.state()["panel"] is None, "Esc closes the panel")

    # words in a scanned page's picture
    scan = L.copy("leaf-test-3-scan.pdf")
    L.open(scan); L.cmd("images"); L.call("wait", ms=1500)
    L.call("click", x=580, y=500); L.call("wait", ms=600)
    L.click("Read the words in this picture"); idle(L, 120); L.call("wait", ms=800)
    L.check("T-F021-09", "F021", L.has("Words Leaf read") and L.has("Greenway"), "Read the words finds the words in a scanned page's picture", L.shot("f021-words"))
