import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def nodes(L, f=lambda x: True): return [x for x in L.tree(limit=600) if (x["text"] or x["description"]) and f(x)]
def lab(x): return x["text"] or x["description"]
def right(L): return nodes(L, lambda x: x["x"] > 900 and x["y"] > 100)

with Leaf("F083 default app, F010 print states, F033 signature, F042 blank pages") as L:
    # ---- F083: the pretend registry and a pretend Windows page; the real registry is never touched ----
    L.call("reset"); L.cmd("settings"); L.call("wait", ms=700)
    L.check("T-F083-01", "F083", L.has("Open PDFs with Leaf") and L.has("Make Leaf open PDFs"), "Settings offers to make Leaf open PDFs", L.shot("f083-settings"))
    L.click("Make Leaf open PDFs", exact=True); L.call("wait", ms=900)
    asked = L.state()["pickers_asked"]
    L.check("T-F083-02", "F083", any("ms-settings:defaultapps" in a for a in asked), "pressing it opens Windows' default-apps page (pretend: recorded, not opened); asked=%s" % asked, L.shot("f083-done"))
    L.check("T-F083-03", "F083", L.has("Set default"), "the screen tells the person to press Set default in Windows", "")

    # ---- F010: print screen states (the Print button itself is never pressed) ----
    L.call("reset"); L.try_call("set_window", width=1280, height=1500); L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("print"); L.call("wait", ms=1500)
    L.check("T-F010-01", "F010", L.has("Which pages?") and L.has("11 pages will be printed.") and L.has("Printer") and L.has("Copies"), "the print screen shows printers, page choice and copies for the open file", L.shot("f010-open"))
    L.click("Choose pages", exact=True); L.call("wait", ms=500)
    box = next((x for x in L.tree(limit=600) if x["editable"] and x["w"] > 250 and x["y"] > 700), None)
    if box:
        L.call("click", x=box["x"], y=box["y"]); L.type("1-3, 5"); L.call("wait", ms=500)
    L.check("T-F010-02", "F010", L.has("4 pages will be printed."), "'1-3, 5' counts as 4 pages", L.shot("f010-range"))
    if box:
        L.key("ctrl+a"); L.type("abc"); L.call("wait", ms=500)
    L.check("T-F010-03", "F010", not L.has("pages will be printed.") and any(t in " ".join(lab(x) for x in nodes(L)).lower() for t in ("not a page", "write pages", "like 1-3")), "a nonsense range is refused and nothing is counted", L.shot("f010-badrange"))
    L.click("This page", exact=True); L.call("wait", ms=400)
    L.check("T-F010-04", "F010", L.has("1 page will be printed."), "'This page' counts as one page", "")
    L.click("+", exact=True); L.call("wait", ms=400)
    L.check("T-F010-05", "F010", L.has("Copies come out in order"), "two copies explains how they come out", L.shot("f010-copies"))

    # ---- F033: draw a signature, keep it, place it on the page, move on, undo ----
    L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("sign"); L.call("wait", ms=900)
    d = next(x for x in nodes(L) if "Draw your signature" in lab(x))
    L.call("drag", x1=d["x"] - 90, y1=d["y"] - 30, x2=d["x"] + 20, y2=d["y"] + 30); L.call("drag", x1=d["x"] + 20, y1=d["y"] + 30, x2=d["x"] + 90, y2=d["y"] - 20)
    L.click("Save signature", exact=True); L.call("wait", ms=800)
    L.check("T-F033-03", "F033", L.has("A saved signature") and L.has("Now click the page where it should go"), "a drawn signature is saved, ready to place", L.shot("f033-saved"))
    L.call("click", x=700, y=400); L.call("wait", ms=900)
    L.check("T-F033-04", "F033", L.state()["unsaved"] and L.has("A signature on the page is picked"), "clicking the page places it and marks the file changed", L.shot("f033-placed"))
    L.key("ctrl+s"); L.call("wait", ms=2500)
    pdf = L.state()["file"]; data = open(pdf, "rb").read()
    L.check("T-F033-05", "F033", not L.state()["unsaved"] and b"/Subtype /Image" in data or b"/Subtype/Image" in data, "saving writes the signature into the file as a picture", "")
    L.key("ctrl+z"); L.call("wait", ms=900)
    L.check("T-F033-06", "F033", L.state()["can_redo"] is True, "the placement can be undone", "")

    # ---- F042: a page that is really blank is found and can be removed ----
    L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("organise"); L.call("wait", ms=1200)
    L.click("Add a blank page", exact=True); L.call("wait", ms=800)
    n = L.state()["pages"]
    L.click("Find blank pages", exact=True); L.call("wait", ms=3000)
    txt = " | ".join(lab(x) for x in nodes(L))
    L.check("T-F042-02", "F042", n == 12 and "Found 1 blank page" in txt, "after adding a blank page, Find blank pages reports it (pages=%s)" % n, L.shot("f042-found"))
    L.click("Delete", exact=True); L.call("wait", ms=800)
    L.check("T-F042-03", "F042", L.state()["pages"] == 11, "Delete removes the found blank page, back to 11 (pages=%s)" % L.state()["pages"], L.shot("f042-deleted"))
