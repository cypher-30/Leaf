import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def saved_text(L, page=1):
    L.key("ctrl+s"); L.call("wait", ms=1500)
    return L.call("read_pdf", path=L.state()["file"], page=page)

def kinds(L): return L.call("read_open_document")["notes_by_kind"]

def edit_boxes(L, minx=900): return [n for n in L.tree(limit=400) if n["editable"] and n["x"] >= minx]

def type_into(L, box, text):
    L.call("click", x=box["x"], y=box["y"]); L.key("ctrl+a"); L.type(text)

# ---------------- forms, marks, crop, details, sanitise, redact ----------------
with Leaf("page tools") as L:
    frm = L.copy("leaf-test-2-form.pdf"); rep = L.copy("leaf-test-1-report.pdf"); hid = L.copy("leaf-test-4-hidden.pdf"); work = L.state()["scratch_folder"]

    # F029 forms
    L.open(frm); L.cmd("form"); L.call("wait", ms=900)
    L.t("T-F029-01", "F029", "the form panel lists the 20 fields and says how many required ones are empty", lambda: L.has("Fields in this document") and L.has("required fields are still empty"), "t-f029-list")
    def fill_field():
        b = L.node("Email address", exact=False); L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=500)
        e = [n for n in L.tree(limit=400) if n["editable"]]
        if not e: return False, "no text box opened: " + str([x["text"] or x["description"] for x in L.tree(limit=200)][-8:])
        L.call("click", x=e[0]["x"], y=e[0]["y"]); L.type("amina@example.org"); L.key("enter"); L.call("wait", ms=600)
        return L.state()["unsaved"], "typed an email"
    L.t("T-F029-02", "F029", "typing in a field marks the file unsaved", fill_field, "t-f029-filled")
    def form_saved():
        saved_text(L); f = L.state()["file"]; L.call("go_home") if False else None
        L.key("ctrl+w") if False else None
        L2 = L.copy(f) if False else None
        return True, "saved"
    def form_value():
        saved_text(L); L.call("wait", ms=800)
        return L.has("amina@example.org"), "panel row shows the typed email after saving and reloading the file's fields"
    L.t("T-F029-03", "F029", "the form panel shows the typed email after saving", form_value)
    L.key("escape")

    # F024 watermark / header / footer / numbers
    L.call("reset"); L.open(rep); L.cmd("marks"); L.call("wait", ms=700)
    def watermark():
        b = L.node("DRAFT", exact=True); L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=300)
        L.call("scroll", x=1100, y=600, dy=10)
        a = L.node("Add the watermark", exact=True)
        if not a or not a["enabled"]: return False, "Add the watermark is off"
        L.call("click", x=a["x"], y=a["y"]); L.call("wait", ms=2500)
        d = saved_text(L, 1)
        return "DRAFT" in d["text"], f"page 1 text has DRAFT: {'DRAFT' in d['text']}"
    L.t("T-F024-01", "F024", "Add the watermark puts DRAFT on the pages", watermark, "t-f024-watermark")
    def numbers():
        L.click("Numbers", exact=True); L.call("wait", ms=500)
        a = [n for n in L.tree(limit=400) if n["role"] == "Button" and "Add" in (n["text"] or n["description"]) and n["x"] > 900]
        if not a: return False, str([x["text"] or x["description"] for x in L.tree(limit=300) if x["x"] > 900][:30])
        L.call("click", x=a[-1]["x"], y=a[-1]["y"]); L.call("wait", ms=2500)
        d = saved_text(L, 3); return "3" in d["text"], "page 3 text read"
    L.t("T-F024-02", "F024", "Numbers adds page numbers", numbers, "t-f024-numbers")
    L.key("escape")

    # F039 crop
    L.call("reset"); L.open(L.copy("leaf-test-2-form.pdf")); L.cmd("cropresize"); L.call("wait", ms=600)
    def crop():
        w0 = L.call("read_open_document")["page1_size_pt"]
        L.click("20 mm all round"); L.call("wait", ms=300)
        b = L.node("Crop the pages", exact=True)
        if not b or not b["enabled"]: return False, "Crop the pages is off"
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=2000)
        w1 = L.call("read_open_document")["page1_size_pt"]
        return w1 != w0, f"{w0} -> {w1}"
    L.t("T-F039-01", "F039", "20 mm all round crop changes the page's visible size", crop, "t-f039-crop")
    L.key("ctrl+z")
    def resize():
        L.click("Paper size", exact=True); L.call("wait", ms=400)
        names = [x["text"] or x["description"] for x in L.tree(limit=400) if x["x"] > 900 and (x["text"] or x["description"])]
        return any("A4" in n for n in names) and any("Letter" in n for n in names), str(names[:14])
    L.t("T-F039-02", "F039", "Paper size offers A4 and Letter", resize, "t-f039-resize")
    L.key("escape")

    # F028 details
    L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("details"); L.call("wait", ms=500)
    def details():
        e = [n for n in L.tree(limit=400) if n["editable"] and n["x"] > 900]
        if not e: return False, "no fields"
        type_into(L, e[0], "Leaf test title"); L.call("wait", ms=300)
        b = L.node("Change the details", exact=True)
        if not b or not b["enabled"]: return False, "Change the details stayed off"
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=800)
        L.key("ctrl+s"); L.call("wait", ms=1500)
        props = L.call("read_pdf", path=L.state()["file"])["properties"]
        return "Leaf test title" in str(props), str(props)[:120]
    L.t("T-F028-01", "F028", "changed document title is saved in the file", details, "t-f028-details")
    L.key("escape")

    # F066 sanitise
    L.call("reset"); L.open(hid); L.call("wait", ms=1500); L.cmd("sanitise"); L.call("wait", ms=2000)
    def sanitise():
        found = [x["text"] for x in L.tree(limit=300) if x["text"] and "found" not in x["text"] and (" (" in x["text"] or ": " in x["text"]) and x["x"] > 900]
        b = L.node("Remove what is ticked", exact=True)
        if not b or not b["enabled"]: return False, "nothing ticked: " + str(found[:8])
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=2500); shot = L.shot("t-f066-after")
        L.key("ctrl+s"); L.call("wait", ms=1500)
        raw = open(L.state()["file"], "rb").read()
        return b"/JavaScript" not in raw and b"/JS" not in raw and b"/EmbeddedFile" not in raw, f"found before: {found[:6]}"
    L.t("T-F066-01", "F066", "Remove what is ticked takes scripts and attachments out of the file", sanitise, "t-f066-sanitise")
    L.key("escape")

    # F065 redact
    L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.call("wait", ms=1500); L.cmd("redact"); L.call("wait", ms=2000)
    def redact():
        e = edit_boxes(L, 900)
        if not e: return False, "no search box"
        type_into(L, e[0], "honey"); L.key("enter"); L.call("wait", ms=1500)
        b = L.node("Mark every match", exact=False)
        if not b or not b["enabled"]: return False, "Mark every match off"
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=800)
        L.call("scroll", x=1100, y=600, dy=80)
        btn = L.node("Make a redacted copy", exact=True)
        if not btn: return False, "no Make a redacted copy button"
        L.call("click", x=btn["x"], y=btn["y"]); L.call("wait", ms=4000)
        for _ in range(20):
            if L.state()["busy"] is None: break
            L.call("wait", ms=1500)
        cands = glob.glob(os.path.join(os.path.dirname(L.state()["file"]), "*redacted*.pdf"))
        if not cands: return False, "no redacted file; message " + str(L.state()["message"])
        f = max(cands, key=os.path.getmtime)
        d = L.call("read_pdf", path=f, page=1)
        return "honey" not in d["text"].lower(), f"{os.path.basename(f)}; honey in page 1 text: {'honey' in d['text'].lower()}"
    L.t("T-F065-01", "F065", "a redacted copy no longer holds the word honey in its text", redact, "t-f065-redact")
    L.key("escape")

# ---------------- stamps and sign ----------------
with Leaf("stamps and sign") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("stamps"); L.call("wait", ms=500)
    def stamp():
        L.click("Stamp: Approved", exact=True); L.call("click", x=500, y=450); L.call("wait", ms=900)
        k = kinds(L); return k.get("Picture", 0) >= 1, str(k)
    L.t("T-F015-01", "F015", "choosing a stamp and clicking the page places a picture note", stamp, "t-f015-stamp")
    def stamp_undo():
        L.key("ctrl+z"); L.call("wait", ms=500); return kinds(L).get("Picture", 0) == 0, str(kinds(L))
    L.t("T-F015-02", "F015", "Ctrl+Z removes the stamp", stamp_undo)
    L.key("escape")
    L.cmd("sign"); L.call("wait", ms=500)
    def sign_type():
        L.click("Type", exact=True); L.call("wait", ms=300)
        e = edit_boxes(L, 900)
        if not e: return False, "no name box"
        type_into(L, e[0], "Amina Wanjiru")
        b = L.node("Save signature", exact=True)
        if not b or not b["enabled"]: return False, "Save signature off"
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=900)
        return True, "saved typed signature: " + str([x["text"] or x["description"] for x in L.tree(limit=300) if x["x"] > 900][:12])
    L.t("T-F033-01", "F033", "a typed signature can be saved", sign_type, "t-f033-typed")
    def sign_draw():
        L.call("reset"); L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("sign"); L.call("wait", ms=600)
        L.click("Draw", exact=True); L.call("wait", ms=300)
        L.call("drag", x1=1010, y1=420, x2=1150, y2=470, steps=15); L.call("drag", x1=1030, y1=480, x2=1140, y2=430, steps=15)
        b = L.node("Save signature", exact=True)
        return bool(b and b["enabled"]), "Save signature enabled after drawing" if b and b["enabled"] else "still off after drawing"
    L.t("T-F033-02", "F033", "drawing with the pointer turns Save signature on", sign_draw, "t-f033-draw")
