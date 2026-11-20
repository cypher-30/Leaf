import os, sys, struct, zlib
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F033: a signature from a picture file (upload), placed on the page. The picture is made here: dark strokes on white paper.
def write_png(path, w=240, h=80):
    rows = []
    for y in range(h):
        row = bytearray([0])
        for x in range(w):
            ink = abs((y - 40) - int(25 * __import__("math").sin(x / 18.0))) < 3 and 20 < x < 220
            row += bytes((20, 30, 60) if ink else (255, 255, 255))
        rows.append(bytes(row))
    raw = zlib.compress(b"".join(rows))
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", raw) + chunk(b"IEND", b""))

with Leaf("F033 signature from a picture") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    png = os.path.join(os.path.dirname(rep), "my-signature.png"); write_png(png)
    L.open(rep); L.cmd("sign"); L.call("wait", ms=900)
    L.click("Picture", exact=True); L.call("wait", ms=400)
    L.call("answer_dialogs", paths=[png]); L.click("Choose a picture..."); L.call("wait", ms=1200)
    L.t("T-F033-07", "F033", "choosing a picture shows its preview with the background made see-through",
        lambda: (L.has("Preview of your picture") and L.has("Make the white background see-through"), str(L.state()["pickers_asked"][-1:])), "f033-upload-preview")
    def save_and_place():
        L.click("Save signature", exact=True); L.call("wait", ms=800)
        ready = L.has("Now click the page where it should go")
        L.call("click", x=700, y=400); L.call("wait", ms=1000)
        return ready and L.state()["unsaved"] is True and L.has("A signature on the page is picked"), "ready=%s unsaved=%s" % (ready, L.state()["unsaved"])
    L.t("T-F033-08", "F033", "the picture signature is kept and placed on the page as one change", save_and_place, "f033-upload-placed")
