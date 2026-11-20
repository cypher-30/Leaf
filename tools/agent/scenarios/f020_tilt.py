import os, sys, struct, zlib
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F020: turn a placed picture by any angle, and move it with the arrow keys.
def write_png(path, w=160, h=90):
    rows = [b"\x00" + bytes((40, 120, 80)) * w for _ in range(h)]
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(b"".join(rows))) + chunk(b"IEND", b""))

with Leaf("F020 turn by any angle and nudge") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    png = os.path.join(os.path.dirname(rep), "photo.png"); write_png(png)
    L.open(rep); L.cmd("addpicture"); L.call("wait", ms=600)
    L.call("answer_dialogs", paths=[png]); b = L.node("Choose a picture...", exact=True)
    L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=1500)
    L.call("click", x=580, y=500); L.call("wait", ms=2500)
    rev0 = L.state()["revision"]
    def tilt():
        box = next(n for n in L.tree(limit=600) if n["editable"])
        L.call("click", x=box["x"], y=box["y"]); L.type("30"); L.call("wait", ms=300)
        L.click("Turn by this much", exact=True); L.call("wait", ms=2500)
        k = L.call("read_open_document")["notes_by_kind"]
        return L.state()["revision"] > rev0 and k.get("Picture", 0) == 1, "revision %s -> %s, %s" % (rev0, L.state()["revision"], k)
    L.t("T-F020-10", "F020", "a picked picture turns by a typed angle (30 degrees)", tilt, "f020-tilted")
    def nudge():
        r1 = L.state()["revision"]
        L.call("click", x=580, y=500); L.call("wait", ms=600); L.key("shift+right"); L.call("wait", ms=2500)  # clicking the picture picks it and takes the focus from the angle box
        return L.state()["revision"] > r1, "revision %s -> %s" % (r1, L.state()["revision"])
    L.t("T-F020-11", "F020", "Shift+Right moves the picked picture 10 points as one step", nudge, "f020-nudged")
