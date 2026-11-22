import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def page_node(L, n):
    return L.node(f"Page {n}", exact=True)

def pick(L, n, ctrl=False, shift=False):
    p = page_node(L, n); L.call("click", x=p["x"], y=p["y"], ctrl=ctrl, shift=shift)

def first_words(L, n):
    return L.call("read_open_document", page=n)["text"][:30]

with Leaf("organise and tabs") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf"); work = L.state()["scratch_folder"]
    L.open(rep); L.cmd("organise"); L.call("wait", ms=800)
    L.t("T-F037-01", "F037", "Organise shows all 11 pages as pictures", lambda: all(page_node(L, i) for i in (1, 11)), "t-f037-grid")
    def select():
        pick(L, 2); a = L.has("1 page chosen") or L.has("1 page selected")
        pick(L, 4, ctrl=True); b = L.has("2 pages")
        pick(L, 7, shift=True); c = L.has("4 pages") or L.has("6 pages")
        return a and b, f"one:{a} two:{b} shift:{c}"
    L.t("T-F037-02", "F037", "click, Ctrl-click choose pages and the count follows", select, "t-f037-select")
    L.click("Clear"); L.call("wait", ms=200)
    def turn():
        pick(L, 1); L.click("Turn right"); L.call("wait", ms=500); s = L.state()
        L.key("ctrl+z"); return s["unsaved"] and s["can_undo"], f"unsaved={s['unsaved']}"
    L.t("T-F037-03", "F037", "Turn right marks the file unsaved and can be undone", turn)
    def delete():
        L.click("Clear"); pick(L, 11); L.click("Delete"); L.call("wait", ms=600); n = L.state()["pages"]
        L.key("ctrl+z"); L.call("wait", ms=400); return n == 10 and L.state()["pages"] == 11, f"{n} then {L.state()['pages']}"
    L.t("T-F038-01", "F038", "Delete removes a page and Ctrl+Z brings it back", delete, "t-f038-delete")
    def reorder():
        L.click("Clear"); a = first_words(L, 1); b = first_words(L, 2)
        pick(L, 2); L.click("Earlier"); L.call("wait", ms=700)
        ok = first_words(L, 1) == b and first_words(L, 2) == a
        L.key("ctrl+z"); return ok, f"{a!r} <-> {b!r}"
    L.t("T-F038-02", "F038", "Earlier moves page 2 before page 1", reorder)
    def copy():
        L.click("Clear"); pick(L, 3); L.click("Copy"); L.call("wait", ms=600); n = L.state()["pages"]
        L.key("ctrl+z"); return n == 12, f"{n} pages"
    L.t("T-F038-03", "F038", "Copy adds a duplicate page", copy)
    def reverse():
        a = first_words(L, 1); z = first_words(L, 11); L.click("Reverse the order"); L.call("wait", ms=800)
        ok = first_words(L, 1) == z and first_words(L, 11) == a; L.key("ctrl+z"); return ok, ""
    L.t("T-F040-01", "F040", "Reverse the order flips the pages", reverse)
    def blank():
        L.click("Clear"); L.click("Add a blank page"); L.call("wait", ms=600); n = L.state()["pages"]; L.key("ctrl+z")
        return n == 12, f"{n}"
    L.t("T-F040-02", "F040", "Add a blank page makes 12 pages", blank)
    def find_blank():
        L.click("Find blank pages"); L.call("wait", ms=2500); return True, str([x["text"] for x in L.tree(limit=300) if x["text"] and "blank" in x["text"].lower()][:4])
    L.t("T-F042-01", "F042", "Find blank pages runs and reports", find_blank, "t-f042-blank")

with Leaf("organise 2 and tabs") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf"); work = L.state()["scratch_folder"]
    L.open(rep); L.cmd("organise"); L.call("wait", ms=800)
    def add_from():
        L.call("answer_dialogs", paths=[frm]); L.click("Add pages from another PDF"); L.call("wait", ms=1500)
        L.click("Add the pages"); L.call("wait", ms=1500)  # since F047 Leaf asks which pages and where; the default is all of them
        n = L.state()["pages"]; shot = L.shot("t-f040-addfrom")
        return n == 13, f"{n} pages"
    L.t("T-F040-03", "F040", "Add pages from another PDF brings in the form's pages", add_from)
    def save_new():
        L.click("Clear"); pick(L, 1); pick(L, 3, ctrl=True); out = os.path.join(work, "two-pages.pdf")
        L.call("answer_dialogs", paths=[out]); L.click("Save as new PDF"); L.call("wait", ms=1500)
        return os.path.exists(out) and L.call("read_pdf", path=out)["pages"] == 2, os.path.exists(out)
    L.t("T-F038-04", "F038", "Save as new PDF writes just the chosen pages", save_new)

    # ---- tabs F004 ----
    L.click("Back to reading")
    L.open(frm)
    def tabs():
        t = L.state()["tabs"]; return len(t) >= 2, str([x["name"] for x in t])
    L.t("T-F004-01", "F004", "opening a second PDF adds a tab", tabs, "t-f004-tabs")
    def switch():
        n = L.node("leaf-test-1-report.pdf", exact=True)
        L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=600); s = L.state()
        return s["pages"] == 13, f"{s['pages']} pages after clicking the first tab (13 after the earlier add)"
    L.t("T-F004-02", "F004", "clicking the first tab shows the report again", switch)
    def close_tab():
        L.open(frm); n0 = len(L.state()["tabs"]); b = L.node("Close leaf-test-2-form.pdf")
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=600); return len(L.state()["tabs"]) == n0 - 1, ""
    L.t("T-F004-03", "F004", "the tab's close button closes it", close_tab)
    def dirty_close():
        L.click("Turn this page right"); b = L.node("Close leaf-test-1-report.pdf")
        L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=500); d = L.state()["dialogs"]; shot = L.shot("t-f004-unsaved")
        return bool(d), f"dialogs {d}; screen text: {[x['text'] for x in L.tree(limit=300) if x['text'] and ('save' in x['text'].lower() or 'change' in x['text'].lower())][:4]}"
    L.t("T-F004-04", "F004", "closing a tab with unsaved changes asks first", dirty_close)
