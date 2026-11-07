import os, struct, sys, time, zipfile, zlib
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def png(w, h, rgb):
    raw = b"".join(b"\x00" + bytes(rgb) * w for _ in range(h))
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b"")

def idle(L, secs=60):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

with Leaf("F009 comic book") as L:
    L.try_call("set_window", width=1280, height=1500)
    folder = os.path.join(L.state()["scratch_folder"], "f009")
    os.makedirs(folder, exist_ok=True)
    cbz = os.path.join(folder, "Tiny Comic.cbz")
    with zipfile.ZipFile(cbz, "w") as z:
        for name, col in (("page10.png", (0, 0, 255)), ("page2.png", (0, 255, 0)), ("page1.png", (255, 0, 0))):
            z.writestr(name, png(120, 180, col))
        z.writestr("readme.txt", "not a page")
    L.cmd("scan"); L.call("wait", ms=800)
    L.check("T-F009-01", "F009", L.has("Add a comic book (.cbz)"), "Pictures to PDF offers adding a comic book", L.shot("f009-open"))
    L.call("answer_dialogs", paths=[cbz])
    L.click("Add a comic book (.cbz)", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F009-02", "F009", L.has("Added 3 pages from"), "its three pictures are added in reading order (the text file is left out)", L.shot("f009-added"))
    L.click("Make the PDF", exact=True); idle(L); L.call("wait", ms=1500)
    L.check("T-F009-03", "F009", L.has("Done: a PDF with 3 pages"), "Make the PDF writes a three-page PDF", L.shot("f009-done"))
