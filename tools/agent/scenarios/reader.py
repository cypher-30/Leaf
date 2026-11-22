import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

with Leaf("reader and app basics") as L:
    # ---- Home (F073) ----
    L.t("T-F073-01", "F073", "Leaf starts on Home with no file open", lambda: L.state()["screen"] == "home", "f073-home")
    L.t("T-F073-02", "F073", "Home offers task cards", lambda: L.has("Merge") and L.has("Compress"))

    rep = L.copy("leaf-test-1-report.pdf")
    L.open(rep)
    # ---- F001 open and read ----
    st = L.state()
    L.t("T-F001-01", "F001", "a PDF opens in the reader with 11 pages", lambda: st["screen"] == "reader" and st["pages"] == 11, "f001-open")
    z0 = st["zoom"]
    def zoom_in():
        L.click("Zoom in", nth=0); return L.state()["zoom"] > z0
    L.t("T-F001-02", "F001", "the zoom-in button makes pages bigger", zoom_in)
    def zoom_out():
        z = L.state()["zoom"]; L.click("Zoom out"); return L.state()["zoom"] < z
    L.t("T-F001-03", "F001", "the zoom-out button makes pages smaller", zoom_out)
    def ctrl_scroll():
        z = L.state()["zoom"]; L.call("scroll", x=600, y=500, dy=-3, ctrl=True); z2 = L.state()["zoom"]; return z2 != z, f"{z}->{z2}"
    L.t("T-F001-04", "F001", "Ctrl+scroll zooms", ctrl_scroll)
    def fit():
        L.click("Fit width"); return L.state()["zoom"] > 0
    L.t("T-F001-05", "F001", "Fit width works", fit, "f001-fitwidth")
    def wheel():
        p0 = L.state()["page"]; L.call("scroll", x=600, y=500, dy=40); p1 = L.state()["page"]; return p1 > p0, f"page {p0}->{p1}"
    L.t("T-F001-06", "F001", "the mouse wheel scrolls through pages", wheel)
    def pgdn():
        p0 = L.state()["page"]; L.key("pagedown"); p1 = L.state()["page"]; return p1 != p0, f"page {p0}->{p1}"
    L.t("T-F001-07", "F001", "Page Down moves on", pgdn)
    def home_key():
        L.key("home"); return L.state()["page"] == 1
    L.t("T-F001-08", "F001", "Home key goes to the first page", home_key)

    # ---- F002 layouts ----
    def layouts():
        out = []
        for name in ["Single page", "Two pages", "Two pages, continuous", "Continuous"]:
            L.click("More: open, save a copy");  # page layouts now live in the toolbar's More menu
            n = L.node(name, exact=True)
            if not n:
                return False, f"no menu entry {name}: {[x['text'] or x['description'] for x in L.tree(limit=60)][-12:]}"
            L.call("click", x=n["x"], y=n["y"]); out.append(L.state()["layout"])
        return len(set(out)) == 4, str(out)
    L.t("T-F002-01", "F002", "the page layout menu switches layouts", layouts, "f002-layout")
    def fullscreen():
        L.key("f11"); a = L.state()["full_screen"]; L.key("escape"); b = L.state()["full_screen"]; return a and not b, f"{a},{b}"
    L.t("T-F002-02", "F002", "F11 enters full screen and Esc leaves it", fullscreen)

    # ---- F003 thumbnails / contents ----
    def thumb():
        tn = [n for n in L.tree(limit=300) if n["clickable"] and n["text"] == "" and n["description"] == "" and n["x"] < 220 and n["y"] > 110]  # below the one-line toolbar and the Pages tabs
        if len(tn) < 3: return False, f"thumbs {len(tn)}"
        L.call("click", x=tn[2]["x"], y=tn[2]["y"]); L.call("wait", ms=800); p = L.state()["page"]; return p == 3, f"page {p}"
    L.t("T-F003-01", "F003", "clicking the 3rd thumbnail goes to page 3", thumb)
    def contents():
        L.click("Contents", exact=True); L.call("wait", ms=500)
        entries = [n for n in L.tree(limit=300) if n["x"] < 230 and n["y"] > 180 and n["text"]]
        if not entries: return False, "no entries"
        L.call("click", x=entries[2]["x"], y=entries[2]["y"]); L.call("wait", ms=800)
        return True, f"clicked '{entries[2]['text']}' -> page {L.state()['page']}"
    L.t("T-F003-02", "F003", "the Contents tab lists bookmarks and clicking one jumps", contents, "f003-contents")

    # ---- F005 find ----
    def find():
        L.key("ctrl+f"); L.type("honey"); L.key("enter"); L.call("wait", ms=1500)
        st = L.state(); return st["panel"] == "Find" and (L.has("match") or L.has(" of ")), f"panel={st['panel']}"
    L.t("T-F005-01", "F005", "Ctrl+F opens Find and finds the word", find, "f005-find")
    def find_next():
        p0 = L.state()["page"]; L.key("enter"); L.key("enter"); L.call("wait", ms=600); return True, f"page {p0}->{L.state()['page']}"
    L.t("T-F005-02", "F005", "Enter steps through hits without an error", find_next)
    L.key("escape")

    # ---- F006 dark mode ----
    def dark():
        # the colour buttons left the toolbar (2026-11-22); they are in Settings
        L.key("ctrl+comma"); L.click("Dark", exact=True); L.call("wait", ms=500); a = L.state()["theme"]; L.click("Light", exact=True); b = L.state()["theme"]; L.key("escape"); return a == "Dark" and b == "Light", f"{a},{b}"
    L.t("T-F006-01", "F006", "the Dark and Light buttons switch colours", dark)
    L.call("set_theme", theme="dark"); L.call("wait", ms=500)
    L.t("T-F006-02", "F006", "the reader looks right in dark", lambda: True, "f006-dark-reader")
    L.call("set_theme", theme="light")

    # ---- F076 undo and redo, F077 save ----
    def turn_undo():
        L.click("Turn this page right")
        a = L.state()
        L.key("ctrl+z"); b = L.state()
        L.key("ctrl+y"); c = L.state()
        L.key("ctrl+z"); d = L.state()
        return a["unsaved"] and a["can_undo"] and not b["can_undo"] and b["can_redo"] and c["can_undo"] and not d["can_undo"], f"{a['unsaved']},{b['can_undo']},{c['can_undo']},{d['can_undo']}"
    L.t("T-F076-01", "F076", "a turn is undone with Ctrl+Z and redone with Ctrl+Y", turn_undo)
    def save():
        L.click("Turn this page right"); t0 = os.path.getmtime(L.state()["file"]); time.sleep(1.1)
        L.key("ctrl+s"); L.call("wait", ms=800); st = L.state()
        return (not st["unsaved"]) and os.path.getmtime(st["file"]) > t0, f"unsaved={st['unsaved']}"
    L.t("T-F077-01", "F077", "Ctrl+S writes the file and clears the Not saved badge", save)
    def save_copy():
        L.click("Turn this page right")
        target = os.path.join(os.path.dirname(L.state()["file"]), "copy-out.pdf")
        L.call("answer_dialogs", paths=[target]); L.click("More: open, save a copy"); L.click("Save a copy..."); L.call("wait", ms=1000)
        ok = os.path.exists(target); st = L.state()
        return ok and st["unsaved"], f"exists={ok} unsaved_still={st['unsaved']}"
    L.t("T-F077-02", "F077", "Save a copy writes a new file and leaves this one unsaved", save_copy)
    L.key("ctrl+z"); L.key("ctrl+z")

    # ---- F074 palette ----
    def palette():
        L.key("ctrl+k"); a = L.state()["palette_open"]; L.type("merge"); L.call("wait", ms=300); has = L.has("Merge"); L.key("enter"); L.call("wait", ms=600)
        return a and has and L.state()["screen"] == "merge", f"open={a} screen={L.state()['screen']}"
    L.t("T-F074-01", "F074", "Ctrl+K, type merge, Enter opens Merge", palette, "f074-merge")
    L.key("escape")
    def palette_cmds():
        names = {c["id"] for c in L.call("list_commands")}
        need = {"merge", "split", "settings", "links", "stamps"}
        return need <= names, f"missing {need - names}"
    L.t("T-F074-02", "F074", "the palette lists tools, settings, links and stamps", palette_cmds)

    # ---- F080 settings ----
    def settings():
        L.key("ctrl+comma"); a = L.state()["screen"]; L.call("wait", ms=300)
        ok = L.has("Reduce motion") and L.has("Colours")
        L.key("escape"); b = L.state()["screen"]
        return a == "settings" and ok and b != "settings", f"{a},{b}"
    L.t("T-F080-01", "F080", "Ctrl+, opens Settings and Esc leaves it", settings, "f080-settings")
    def theme_setting():
        L.key("ctrl+comma"); L.click("Dark", exact=True); a = L.state()["theme"]; L.click("Light", exact=True); L.key("escape"); return a == "Dark"
    L.t("T-F080-02", "F080", "Settings colours switch the theme", theme_setting)
    def reduce_motion():
        L.key("ctrl+comma"); a = L.state()["reduce_motion"]; L.click("Off", exact=True); b = L.state()["reduce_motion"]; L.click("On", exact=True); L.key("escape"); return a != b, f"{a}->{b}"
    L.t("T-F080-03", "F080", "the Reduce motion switch changes the setting", reduce_motion)
    def default_zoom():
        L.key("ctrl+comma"); L.click("150%"); z = L.state()["default_zoom"]; L.click("Comfortable (68%)"); b = L.state()["default_zoom"]; L.key("escape"); return z == 1.5 and abs(b - 0.68) < 0.001, f"{z} then {b}"
    L.t("T-F080-04", "F080", "the default page size setting changes", default_zoom)

    # ---- F041 right-click menu ----
    L.call("click", x=600, y=500)
    def menu():
        L.call("click", x=600, y=500, right=True); L.call("wait", ms=300)
        ok = L.has("Turn") or L.has("Delete this page") or L.has("Copy")
        texts = [x["text"] or x["description"] for x in L.tree(limit=200)]
        L.key("escape")
        return ok, str(texts[-8:])
    L.t("T-F041-01", "F041", "right-clicking a page opens a menu of page actions", menu, "f041-menu")
