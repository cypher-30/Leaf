import os, sys, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# A file whose owner switched off "Allow copying text" (owner password: owner-key-9) is made by
# PdfBoxTools in TextExportTest.writeTheLimitedSampleWhenAsked -> testdata/leaf-test-5-limited.pdf.

def save_button(L):
    L.call("scroll", x=640, y=600, dy=40)
    for n in L.tree(limit=500):
        if (n["text"] or n["description"] or "").startswith("Save the words"):
            return n
    return None

def type_password(L, pw):
    L.call("scroll", x=640, y=500, dy=-60)
    e = [n for n in L.tree(limit=300) if n["editable"] and "password" in (n["text"] or n["description"] or "").lower()]
    if not e: e = [n for n in L.tree(limit=300) if n["editable"] and n["y"] > 100][:1]
    L.call("click", x=e[0]["x"], y=e[0]["y"]); L.key("ctrl+a"); L.type(pw)

def txt_files(work):
    return glob.glob(os.path.join(work, "**", "leaf-test-5-limited*.txt"), recursive=True)

with Leaf("copy limit") as L:
    lim = L.copy("leaf-test-5-limited.pdf")
    work = L.state()["scratch_folder"]
    L.open(lim)
    L.cmd("totext")
    L.call("wait", ms=1500)
    L.t("T-F054-03", "F054", "a file with copying switched off shows the owner-password banner",
        lambda: L.has("Copying is switched off for this file"), "t-f054-limit-banner")
    L.t("T-F054-04", "F054", "Save the words stays off until the owner password is typed",
        lambda: (save_button(L) is not None and not save_button(L)["enabled"], "button=%s" % (save_button(L) or {}).get("enabled")))

    # a wrong password is refused in plain words and nothing is written
    def wrong():
        type_password(L, "not-the-password")
        b = save_button(L); L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=2500)
        return L.has("That password is not right") and not txt_files(work), "no file written"
    L.t("T-F054-05", "F054", "a wrong owner password is refused and nothing is saved", wrong, "t-f054-limit-wrong")

    # the right one saves the words
    def right():
        type_password(L, "owner-key-9")
        b = save_button(L); L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=4000)
        fs = txt_files(work)
        if not fs: return False, "no .txt"
        t = open(fs[0], encoding="utf-8", errors="replace").read()
        return "Honey Bee" in t, f"{os.path.basename(fs[0])} {len(t)} chars"
    L.t("T-F054-06", "F054", "the owner password lets the words be saved", right, "t-f054-limit-right")
