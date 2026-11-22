import os, re, sys, struct, zlib
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F020: crop a placed picture by dragging the handles on the page (the sliders follow), then Crop as one step.
def write_png(path, w=160, h=90):
    rows = [b"\x00" + bytes((40, 120, 80)) * w for _ in range(h)]
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(b"".join(rows))) + chunk(b"IEND", b""))

def percent(L, label):
    n = L.node(label + ":")
    m = re.search(r"(\d+)%", (n or {}).get("text") or "")
    return int(m.group(1)) if m else None

with Leaf("F020 crop by dragging handles") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    png = os.path.join(os.path.dirname(rep), "photo.png"); write_png(png)
    L.open(rep); L.cmd("addpicture"); L.call("wait", ms=600)
    L.call("answer_dialogs", paths=[png]); b = L.node("Choose a picture...", exact=True)
    L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=1500)
    L.call("click", x=580, y=500); L.call("wait", ms=2500)

    def handles_show():
        L.click("Crop...", exact=True); L.call("wait", ms=600)
        found = [h for h in ("left edge", "right edge", "top edge", "bottom edge", "top left corner", "bottom right corner") if L.node("Crop from the " + h, exact=True)]
        return len(found) == 6, "handles found: %s" % found
    L.t("T-F020-14", "F020", "Crop... shows a handle on each edge and corner of the picked picture", handles_show, "f020-crop-handles")

    def drag_edges():
        r = L.node("Crop from the right edge", exact=True); l = L.node("Crop from the left edge", exact=True)
        width = r["x"] - l["x"]
        L.call("drag", x1=r["x"], y1=r["y"], x2=r["x"] - int(width * 0.4), y2=r["y"]); L.call("wait", ms=500)
        c = L.node("Crop from the bottom right corner", exact=True); top = L.node("Crop from the top edge", exact=True)
        height = c["y"] - top["y"]
        L.call("drag", x1=c["x"], y1=c["y"], x2=c["x"], y2=c["y"] - int(height * 0.25)); L.call("wait", ms=500)
        right, bottom = percent(L, "From the right"), percent(L, "From the bottom")
        return right is not None and 30 <= right <= 50 and bottom is not None and 15 <= bottom <= 35, "sliders read: right %s%%, bottom %s%%" % (right, bottom)
    L.t("T-F020-15", "F020", "dragging the right edge and a corner handle sets how much is cut (the sliders follow)", drag_edges, "f020-crop-dragged")

    def apply():
        rev = L.state()["revision"]
        L.click("Crop", exact=True); L.call("wait", ms=2500)
        k = L.call("read_open_document")["notes_by_kind"]
        return L.state()["revision"] == rev + 1 and k.get("Picture", 0) == 1 and L.node("Crop from the right edge", exact=True) is None, "revision %s -> %s, %s" % (rev, L.state()["revision"], k)
    L.t("T-F020-16", "F020", "Crop cuts the picture to the dragged outline as one step, and the handles go", apply, "f020-cropped")
