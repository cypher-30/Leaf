import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def find_scrolling(L, text, exact=False, x=1100, y=640, tries=60, step=3):
    """Scrolls the panel (or the list inside it) at x, y until [text] is on screen; returns its node."""
    for _ in range(tries):
        n = L.node(text, exact=exact)
        if n is not None: return n
        L.call("scroll", x=x, y=y, dy=step); L.call("wait", ms=150)
    raise RuntimeError("could not find " + text)

def tap(L, n): L.call("click", x=n["x"], y=n["y"])

# F072: tag a file that has none, then follow a failing check to the picture and describe it.
with Leaf("F072 tag a file") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("tags"); L.call("wait", ms=1500)
    L.t("T-F072-10", "F072", "the Tags tab says the file has no tags and offers to add them",
        lambda: (L.has("This file has no tags yet") and L.has("Tag this file"), ""), "f072-notags")
    def tag():
        L.click("Tag this file", exact=True); L.call("wait", ms=8000)
        st = L.state()
        return L.has("Leaf tagged") and L.has("Heading 1: The Honey Bee") and st["unsaved"] is True and st["can_undo"] is True, "unsaved=%s" % st["unsaved"]
    L.t("T-F072-11", "F072", "Tag this file tags it as one undoable step and lists the tags", tag, "f072-tagged")
    def follow():
        L.click("Checks", exact=True); L.call("wait", ms=3000)
        ok = find_scrolling(L, "Pictures have descriptions") is not None
        tap(L, find_scrolling(L, "Show it in the tags", exact=True)); L.call("wait", ms=2500)
        L.call("scroll", x=1100, y=400, dy=-60); L.call("wait", ms=300)
        return ok and L.has("Description of the picture"), ""
    L.t("T-F072-12", "F072", "a failing picture check leads to the picture's tag", follow, "f072-picture")
    def describe():
        box = [n for n in L.tree(limit=800) if n["editable"]]
        area = box[-1]  # the description box is the last text box in the panel
        L.call("click", x=area["x"], y=area["y"]); L.type("Three beehives in a field under a yellow sun."); L.call("wait", ms=400)
        tap(L, find_scrolling(L, "Save the description", exact=True)); L.call("wait", ms=4000)
        return L.has("The picture now has a description"), ""
    L.t("T-F072-13", "F072", "saving a description gives the picture its words", describe, "f072-described")
