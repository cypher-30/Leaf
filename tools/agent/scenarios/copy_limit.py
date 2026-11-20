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

import time as _t
_START = _t.time()
def txt_files(work):
    # only files made by this run: earlier runs leave theirs in sibling scratch folders
    return [f for f in glob.glob(os.path.join(work, "**", "leaf-test-5-limited*.txt"), recursive=True) if os.path.getmtime(f) >= _START]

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
        m = L.state()["message"] or {}
        return ("That password is not right" in (m.get("body") or "") or L.has("That password is not right")) and not txt_files(work), "message=%s files=%s" % (m, txt_files(work))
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

# ---- 2026-11-20: the same rule in every tool that copies, and changing a file with limits (B005) ----
import time

def wait_idle(L, secs=120):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None: return True
        L.call("wait", ms=1000)
    return False

def top(L): L.call("scroll", x=640, y=500, dy=-60)

def action(L, *words, scroll=True):
    if scroll: L.call("scroll", x=640, y=600, dy=40)
    for b in L.tree(limit=500):
        t = (b["text"] or b["description"] or "").lower()
        if b["role"] == "Button" and b["y"] > 100 and any(w.lower() in t for w in words):
            if not b["enabled"]: raise RuntimeError("button '%s' is off" % t)
            L.call("click", x=b["x"], y=b["y"]); return t
    raise RuntimeError("no button with %s" % (words,))

def owner_box(L):
    e = [n for n in L.tree(limit=400) if n["editable"] and "owner password" in (n["text"] or n["description"] or "").lower()]
    if not e: e = [n for n in L.tree(limit=400) if n["editable"] and n["y"] > 100][-1:]
    return e[0] if e else None

def merge_button(L):
    L.call("scroll", x=640, y=600, dy=40)
    return next((n for n in L.tree(limit=500) if (n["text"] or n["description"] or "").startswith("Merge into one PDF")), None)

with Leaf("copy limit in every tool") as L:
    lim = L.copy("leaf-test-5-limited.pdf"); rep = L.copy("leaf-test-1-report.pdf")
    work = L.state()["scratch_folder"]
    L.open(rep); L.cmd("merge")
    L.call("answer_dialogs", paths=[rep, lim]); L.click("Add PDFs"); L.call("wait", ms=1500)
    L.t("T-CL-01", "F044", "Merge shows the owner-password banner for a file with copying off",
        lambda: L.has("Copying is switched off for leaf-test-5-limited.pdf"), "t-cl-merge-banner")
    L.t("T-CL-02", "F044", "Merge into one PDF stays off until the owner password is typed",
        lambda: (merge_button(L) is not None and not merge_button(L)["enabled"] and L.has("Type the owner password above first"), "button=%s" % (merge_button(L) or {}).get("enabled")))
    def merge_with_password():
        top(L); L.call("scroll", x=640, y=500, dy=10)
        b = owner_box(L); L.call("click", x=b["x"], y=b["y"]); L.key("ctrl+a"); L.type("owner-key-9")
        out = os.path.join(work, "limited-merged.pdf")
        L.call("answer_dialogs", paths=[out]); action(L, "Merge into one PDF"); wait_idle(L); L.call("wait", ms=1000)
        return os.path.exists(out), "merged file written: %s" % os.path.exists(out)
    L.t("T-CL-03", "F044", "with the owner password the merge is written", merge_with_password, "t-cl-merged")

    L.call("reset"); L.call("set_window", width=1280, height=860)
    L.open(lim); L.cmd("split"); L.call("wait", ms=1500)
    L.t("T-CL-04", "F049", "Split shows the owner-password banner for a file with copying off",
        lambda: L.has("Copying is switched off for this file"), "t-cl-split-banner")

    L.call("reset"); L.call("set_window", width=1280, height=860)
    L.open(lim); L.cmd("organise"); L.call("wait", ms=1200)
    def turn_asks():
        L.click("Select all"); L.call("wait", ms=300)
        L.click("Turn right"); L.call("wait", ms=2500)
        d = L.state()["dialogs"]
        return any(x.startswith("owner-password:") for x in d), "dialogs=%s" % d
    L.t("T-B005-01", "F037", "turning a page of a file with limits asks for the owner password (B005)", turn_asks, "t-b005-ask")
    def turn_works():
        L.type("owner-key-9"); L.key("enter"); L.call("wait", ms=3000)  # the dialog's box has the focus
        st = L.state()
        return (not st["dialogs"] and st.get("unsaved") is True), "dialogs=%s unsaved=%s" % (st["dialogs"], st.get("unsaved"))
    L.t("T-B005-02", "F037", "with the owner password the page turns", turn_works, "t-b005-turned")
