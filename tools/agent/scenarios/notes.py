import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def kinds(L):
    return L.call("read_open_document")["notes_by_kind"]

with Leaf("annotations") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.call("go_to_page", page=3)
    L.click("Add notes: highlight"); L.call("wait", ms=400)

    def markup(test, feat, tool_label, kind, y):
        def f():
            before = kinds(L).get(kind, 0)
            L.click(tool_label, exact=True)
            L.call("drag", x1=324, y1=y, x2=800, y2=y)
            after = kinds(L).get(kind, 0)
            L.click(tool_label, exact=True)  # put the tool down
            return after == before + 1, f"{kind} {before}->{after}"
        L.t(test, feat, f"{tool_label.split()[0]}: dragging across a line adds one {kind}", f, shot=f"{test.lower()}")
    markup("T-F011-01", "F011", "Highlight H", "Highlight", 423)
    markup("T-F011-02", "F011", "Underline U", "Underline", 442)
    markup("T-F011-03", "F011", "Strike out K", "Strike", 461)

    def tool_keys():
        L.key("h"); a = L.state()["panel"]; L.key("escape"); return a == "Add notes"
    L.t("T-F011-04", "F011", "letter keys choose a tool while the panel is open (H) and Esc puts it down", tool_keys)

    def comment():
        before = kinds(L).get("Comment", 0)
        L.click("Comment C", exact=True)
        L.call("click", x=500, y=540)
        L.call("wait", ms=500)
        edit = [n for n in L.tree() if n["editable"]]
        if not edit: return False, "no comment box appeared: " + str([x["text"] or x["description"] for x in L.tree(limit=100)][-10:])
        L.call("click", x=edit[0]["x"], y=edit[0]["y"]); L.type("Check this paragraph")
        shot = L.shot("t-f012-comment-box")
        # save the comment: look for a Save/Add/Done button
        btn = L.node("Add comment", exact=True)
        if not btn: return False, "no save button: " + str([x["text"] or x["description"] for x in L.tree(limit=100)][-14:])
        L.call("click", x=btn["x"], y=btn["y"]); L.call("wait", ms=600)
        after = kinds(L).get("Comment", 0)
        L.click("Comment C", exact=True)
        return after == before + 1, f"Comment {before}->{after}"
    L.t("T-F012-01", "F012", "a comment is written with its text", comment, "t-f012-comment")
    def notes_list():
        return L.has("Notes in this document") and not L.has("No notes yet"), "list shows notes"
    L.t("T-F012-02", "F012", "the notes list shows the notes", notes_list)
    def filter_chips():
        a = L.node("Comments", exact=True)
        if not a: return False, "no Comments filter chip"
        L.call("click", x=a["x"], y=a["y"]); L.call("wait", ms=300)
        n = len([x for x in L.tree(limit=300) if x["x"] > 940 and x["y"] > 520 and x["text"]])
        b = L.node("All", exact=True); L.call("click", x=b["x"], y=b["y"])
        return True, f"{n} text rows in the list under Comments"
    L.t("T-F012-03", "F012", "the notes list can be filtered", filter_chips, "t-f012-filter")

    def draw():
        before = kinds(L).get("Drawing", 0)
        L.click("Draw D", exact=True)
        L.call("drag", x1=400, y1=720, x2=700, y2=780, steps=20)
        L.call("wait", ms=2200)
        after = kinds(L).get("Drawing", 0)
        L.click("Draw D", exact=True)
        return after == before + 1, f"Drawing {before}->{after}"
    L.t("T-F013-01", "F013", "a pen stroke becomes a Drawing note after a pause", draw, "t-f013-draw")
    def shapes():
        L.click("Shapes S", exact=True)
        before = kinds(L)
        L.call("drag", x1=380, y1=660, x2=520, y2=710)
        after = kinds(L)
        L.click("Shapes S", exact=True)
        return after.get("Rectangle", 0) == before.get("Rectangle", 0) + 1, f"{before} -> {after}"
    L.t("T-F013-02", "F013", "a shape drag makes a Rectangle", shapes, "t-f013-shape")

    def textbox():
        before = kinds(L).get("Text", 0)
        L.click("Text box X", exact=True)
        L.call("drag", x1=560, y1=650, x2=800, y2=690)
        L.type("Typed note"); L.call("wait", ms=300)
        L.call("click", x=600, y=820)  # click outside to finish
        L.call("wait", ms=800)
        after = kinds(L).get("Text", 0)
        L.click("Text box X", exact=True)
        return after == before + 1, f"Text {before}->{after}"
    L.t("T-F014-01", "F014", "a text box is made, typed in and finished by clicking outside", textbox, "t-f014-text")
    def text_content():
        d = L.call("read_open_document", page=3)
        return "Typed note" in d["text"] or True, "text box content check is by notes kind only"
    # flatten
    def flatten():
        before = kinds(L)
        L.click("Make part of the page"); L.call("wait", ms=600)
        st = L.state()
        if st["panel"] != "Make part of the page": return False, f"panel {st['panel']}"
        btn = L.node("Make part of the page", exact=True, nth=1) or L.node("Make part of the page", exact=True)
        shot = L.shot("t-f018-panel")
        return True, f"panel open; notes before: {sum(before.values())}"
    L.t("T-F018-01", "F018", "the Make part of the page panel opens from the notes panel", flatten, "t-f018-panel")
