import os, shutil, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

DATA = "C:/Users/Alvin/DEV/Leaf/testdata/"

def idle(L, secs=240):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=500)
    return False

def right(L):
    return [(x["role"], x["x"], x["y"], x["editable"], x["enabled"], (x["text"] or x["description"])[:70]) for x in L.tree(limit=400) if x["x"] > 900 and x["y"] > 100 and (x["text"] or x["description"])]

with Leaf("helpers: other files, fast web, PDF/A, spelling") as L:
    L.try_call("set_window", width=1280, height=1500)
    work = os.path.join(L.state()["scratch_folder"], "helpers"); shutil.rmtree(work, ignore_errors=True); os.makedirs(work)

    # ---- F056 / F009: other files to PDF ----
    xps = shutil.copy(DATA + "leaf-test-8.xps", work); djvu = shutil.copy(DATA + "leaf-test-9.djvu", work); epub = shutil.copy(DATA + "leaf-test-10.epub", work)
    txt = os.path.join(work, "memo.txt"); open(txt, "w").write("The honey bee visits many flowers.\nSecond line.")
    L.cmd("officetopdf"); L.call("wait", ms=900)
    L.check("T-F056-01", "F056", L.has("Other files to PDF") and L.has("No file chosen yet"), "palette opens Other files to PDF asking for a file", L.shot("f056-open"))
    L.check("T-F056-02", "F056", L.has("What Leaf can turn into PDF") and L.has("LibreOffice") and L.has("Ghostscript XPS") and L.has("DjVuLibre") and L.has("Calibre"), "the page lists each kind of file and the program that reads it", L.shot("f056-kinds"))
    L.call("answer_dialogs", paths=[txt]); L.click("Choose a file", exact=True); L.call("wait", ms=700)
    L.check("T-F056-03", "F056", L.has("memo.txt") and L.has("made with LibreOffice"), "a text file is shown with its target name and the program that will be used", L.shot("f056-chosen"))
    L.click("Make the PDF", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F056-04", "F056", L.has("Done: memo.pdf") and os.path.exists(os.path.join(work, "memo.pdf")), "LibreOffice makes memo.pdf next to the text file", L.shot("f056-done"))
    for name, f, tool, tid, feat in (("XPS", xps, "Ghostscript XPS", "T-F009-04", "F009"), ("DjVu", djvu, "DjVuLibre", "T-F009-05", "F009"), ("ePub", epub, "Calibre", "T-F009-06", "F009")):
        L.call("answer_dialogs", paths=[f]); L.click("Choose another", exact=True); L.call("wait", ms=600)
        L.click("Make the PDF", exact=True); idle(L); L.call("wait", ms=1500)
        out = os.path.splitext(f)[0] + ".pdf"
        L.check(tid, feat, L.has("Done: ") and L.has("Made with " + tool) and os.path.exists(out), name + " is turned into a PDF by " + tool, L.shot("f009-" + name.lower()))

    # ---- F060 fast web view and F058 PDF/A ----
    rep = shutil.copy(DATA + "leaf-test-1-report.pdf", work)
    L.open(rep); L.cmd("pdfa"); L.call("wait", ms=900)
    L.check("T-F058-01", "F058", L.has("Archive copy (PDF/A)") and L.has("Fast web view") and L.has("PDF/A-2 (recommended)"), "the Compress page offers the fast web copy and PDF/A copies for the open file", L.shot("f058-open"))
    L.click("Make a fast web copy", exact=True); idle(L); L.call("wait", ms=1500)
    fw = os.path.join(work, "leaf-test-1-report (fast web).pdf")
    head = open(fw, "rb").read(2048) if os.path.exists(fw) else b""
    L.check("T-F060-05", "F060", L.has("Fast web copy made") and b"/Linearized" in head, "the fast web copy is written and is in linearized form", L.shot("f060-fastweb"))
    L.click("Make an archive copy", exact=True); idle(L); L.call("wait", ms=2000)
    pa = os.path.join(work, "leaf-test-1-report (PDF-A).pdf")
    data = open(pa, "rb").read() if os.path.exists(pa) else b""
    L.check("T-F058-02", "F058", L.has("Archive copy made (PDF/A-2b)") and b"pdfaid:part" in data and b"/OutputIntent" in data and L.has("does not check each copy"), "the PDF/A copy is marked PDF/A-2b with an output intent, and says each copy is not checked as it is made", L.shot("f058-done"))

    # ---- F026 spelling in Edit text ----
    L.open(os.path.join(work, "leaf-test-1-report.pdf")); L.call("go_to_page", page=3); L.cmd("edittext"); L.call("wait", ms=600)
    n = L.node("Show the Edit text panel again")
    if n: L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=500)
    e = []
    for attempt in range(4):
        L.call("wait", ms=2000); L.call("click", x=397, y=252); L.call("wait", ms=1500)
        e = [r for r in right(L) if r[3]]
        if e: break
    L.check("T-F026-01", "F026", bool(e) and L.has("Check spelling as I type"), "picking a line shows the spelling box under the text", L.shot("f026-picked"))
    if e:
        L.call("click", x=e[0][1], y=e[0][2]); L.key("ctrl+a"); L.type("Getting started with the honey bee recieve"); L.call("wait", ms=2500)
        L.check("T-F026-02", "F026", L.has("Check the spelling of: recieve") and L.state()["unsaved"] is not None, "a misspelt word is pointed out under the box and not changed", L.shot("f026-flagged"))

# ---- 2026-11-20: an XPS or DjVu file opened like a PDF becomes a new working copy in a tab (F009) ----
with Leaf("open other kinds as a tab") as L:
    for n in ("leaf-test-8.xps", "leaf-test-9.djvu"):
        f = L.copy(n)
        L.open(f)
        for _ in range(30):
            if L.state()["busy"] is None: break
            L.call("wait", ms=1000)
        st = L.state()
        tab = next((t for t in st["tabs"] if t["active"]), {})
        L.check("T-F009-%s" % n.split(".")[-1].upper(), "F009", tab.get("name") == os.path.splitext(n)[0] + ".pdf" and (st["pages"] or 0) >= 1 and st["file"] is None,
                "opening %s shows it as a new PDF in a tab [%s, %s pages]" % (n, tab.get("name"), st["pages"]), L.shot("f009-open-" + n.split(".")[-1]))
