import json, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def links(L):
    return L.call("read_open_document")["link_count"]

with Leaf("F023 links") as L:
    path = L.copy("leaf-test-1-report.pdf")
    L.open(path)
    n0 = links(L)
    L.cmd("links")
    st = L.state()
    L.check("T-F023-01", "F023", st["panel"] == "Add or edit links", f"palette command opens the panel (panel={st['panel']})", L.shot("f023-open"))

    L.call("go_to_page", page=3)
    L.call("wait", ms=800)
    # type an address into the box, then drag a box over a line of the page
    tree = L.tree()
    box = [n for n in tree if n["editable"]]
    L.click("www.example.org or name@example.org")
    L.type("www.example.org/driver-test")
    before = links(L)
    L.call("drag", x1=420, y1=330, x2=700, y2=352)
    st = L.state()
    after = links(L)
    L.check("T-F023-02", "F023", after == before + 1, f"a dragged box makes one link ({before} -> {after})", L.shot("f023-made"))
    L.check("T-F023-03", "F023", st["unsaved"] is True and st["can_undo"] is True, "the change is unsaved and undoable")
    doc = L.call("read_open_document")
    L.check("T-F023-04", "F023", any(l["uri"] == "https://www.example.org/driver-test" for l in doc["links"]), "the link goes to the typed address (https:// added)")

    # a refused address
    e = [n for n in L.tree() if n["editable"]][0]
    L.call("click", x=e["x"], y=e["y"])
    L.key("ctrl+a"); L.type("javascript:alert(1)")
    L.call("drag", x1=420, y1=400, x2=700, y2=420)
    L.check("T-F023-05", "F023", L.has("javascript") and links(L) == after, "a javascript: address is refused with a plain sentence and nothing is added", L.shot("f023-refused"))

    # undo
    L.key("ctrl+z")
    L.check("T-F023-06", "F023", links(L) == before, "Ctrl+Z takes the new link off again")
    # esc closes the panel
    L.key("escape")
    L.check("T-F023-07", "F023", L.state()["panel"] is None, "Esc closes the panel")
