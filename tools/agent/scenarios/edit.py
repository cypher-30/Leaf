import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def right(L):
    return [(x["role"], x["x"], x["y"], x["editable"], x["enabled"], (x["text"] or x["description"])[:70]) for x in L.tree(limit=400) if x["x"] > 900 and x["y"] > 100 and (x["text"] or x["description"])]

with Leaf("edit text, picture, contents") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    pics = sorted(glob.glob("C:/Users/Alvin/DEV/Leaf/testdata/leaf-test-1-report (pictures)/*.jpg"))
    L.open(rep); L.call("go_to_page", page=3); L.cmd("edittext"); L.call("wait", ms=600)
    n = L.node("Show the Edit text panel again")
    if n: L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=500)

    def pick_line():
        e = []
        for attempt in range(4):
            L.call("wait", ms=2000); L.call("click", x=397, y=252); L.call("wait", ms=1500)
            e = [r for r in right(L) if r[3]]
            if e: break
        return bool(e), "editable boxes: %s; panel: %s" % (len(e), [r[5] for r in right(L)][:8])
    L.t("T-F019-01", "F019", "clicking a heading on the page opens it for editing in the panel", pick_line, "t-f019-picked")
    def type_new():
        e = [r for r in right(L) if r[3]]
        if not e: return False, "no editable box"
        L.call("click", x=e[0][1], y=e[0][2]); L.key("ctrl+a"); L.type("1. Getting started"); L.call("wait", ms=1500)
        shot = L.shot("t-f019-live")
        ok = L.state()["unsaved"] or L.has("Apply")
        return ok, "typed; right panel: %s" % [r[5] for r in right(L)][:10]
    L.t("T-F019-02", "F019", "typing new words shows live and marks the file changed", type_new, "t-f019-live")
    def apply():
        b = [r for r in right(L) if r[0] == "Button" and any(w in r[5] for w in ("Change the line",))]
        if not b: return False, "no apply button: %s" % [r[5] for r in right(L)]
        L.call("click", x=b[0][1], y=b[0][2]); L.call("wait", ms=2500)
        L.key("ctrl+s"); L.call("wait", ms=2500)
        t = L.call("read_pdf", path=L.state()["file"], page=3)["text"]
        return "Getting started" in t, "page 3 now starts: %r" % t[:60]
    L.t("T-F019-03", "F019", "applying and saving writes the new words into the PDF text", apply, "t-f019-done")

    # ---- picture F020/F021 -> add picture ----
    L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("addpicture"); L.call("wait", ms=600)
    def add_picture():
        if not pics: return False, "no sample pictures found"
        L.call("answer_dialogs", paths=[pics[0]]); b = L.node("Choose a picture...", exact=True)
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=1500)
        L.call("click", x=580, y=500); L.call("wait", ms=2500)
        k = L.call("read_open_document")["notes_by_kind"]
        return k.get("Picture", 0) == 1, str(k)
    L.t("T-F020-01", "F020", "Choose a picture puts a picture on the page", add_picture, "t-f020-picture")
    def pic_undo():
        L.key("ctrl+z"); L.call("wait", ms=500); return L.call("read_open_document")["notes_by_kind"].get("Picture", 0) == 0, ""
    L.t("T-F020-02", "F020", "Ctrl+Z removes the picture", pic_undo)

    # ---- contents F027 ----
    L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.click("Contents", exact=True); L.call("wait", ms=600)
    def contents_list():
        return L.has("1. Introduction") and L.has("The queen"), "headings listed"
    L.t("T-F027-01", "F027", "Contents lists the chapters and sub-headings", contents_list, "t-f027-list")
    def contents_edit():
        b = L.node("Edit", exact=True); L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=700)
        e = L.node("1. Introduction"); L.call("click", x=e["x"], y=e["y"]); L.call("wait", ms=600)
        box = [x for x in L.tree(limit=400) if x["editable"] and x["x"] < 900]
        if not box: return False, "no rename box: %s" % [(x["text"] or x["description"])[:30] for x in L.tree(limit=400) if x["x"] < 230 and x["y"] > 150 and (x["text"] or x["description"])][:14]
        L.call("click", x=box[0]["x"], y=box[0]["y"]); L.key("ctrl+a"); L.type("1. Start here"); L.call("wait", ms=300)
        r = L.node("Rename", exact=True); L.call("click", x=r["x"], y=r["y"]); L.call("wait", ms=600)
        d = L.node("Done", exact=True); L.call("click", x=d["x"], y=d["y"]); L.call("wait", ms=500)
        L.key("ctrl+s"); L.call("wait", ms=2000)
        top = L.call("read_pdf", path=L.state()["file"])["outline_top"]
        return any("Start here" in t for t in top), str(top[:3])
    L.t("T-F027-02", "F027", "renaming a contents entry is saved in the PDF's bookmarks", contents_edit, "t-f027-edit")
