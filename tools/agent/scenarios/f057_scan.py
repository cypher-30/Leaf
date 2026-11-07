import os, sys, time, tempfile, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
os.environ["LEAF_SCAN_DIR"] = tempfile.mkdtemp(prefix="leaf-scan-scn-")   # the pretend scanner writes here, never into Documents
from leafdrive import Leaf

def idle(L, secs=60):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

folder = os.environ["LEAF_SCAN_DIR"]
with Leaf("F057 scanner") as L:
    L.try_call("set_window", width=1280, height=1500)
    L.cmd("scan"); L.call("wait", ms=800)
    L.check("T-F057-01", "F057", L.has("Pictures to PDF") and L.has("Scan a page") and L.has("Scanning opens Windows"), "palette command opens Pictures to PDF with a Scan a page button and a plain explanation", L.shot("f057-empty"))

    L.click("Scan a page", exact=True); idle(L); L.call("wait", ms=800)
    L.check("T-F057-02", "F057", L.has("Scanned page 1") and L.has("Scan another page"), "one scan adds a page to the list", L.shot("f057-one"))
    L.click("Scan another page", exact=True); idle(L); L.call("wait", ms=800)
    pngs = sorted(glob.glob(os.path.join(folder, "Scan *.png")))
    L.check("T-F057-03", "F057", L.has("Scanned page 2") and len(pngs) == 2, "a second scan adds a second page; both are kept as pictures in the scans folder", L.shot("f057-two"))

    L.click("Make the PDF", exact=True); idle(L); L.call("wait", ms=1500)
    pdfs = glob.glob(os.path.join(folder, "*.pdf"))
    L.check("T-F057-04", "F057", len(pdfs) == 1 and L.has("Done: a PDF with 2 pages") and open(pdfs[0], "rb").read(4) == b"%PDF", "Make the PDF writes a two-page PDF next to the scans", L.shot("f057-done"))
