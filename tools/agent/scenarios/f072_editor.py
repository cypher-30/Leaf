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

# F072: change a tag's kind, make one decoration, undo; marking a table is checked by TagsUiTest (it needs a drag over the table).
with Leaf("F072 tag editor") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.cmd("tags"); L.call("wait", ms=1500)
    L.click("Tag this file", exact=True); L.call("wait", ms=8000)
    def retype():
        tap(L, find_scrolling(L, "Paragraph: Egg", exact=True)); L.call("wait", ms=1500)
        tap(L, find_scrolling(L, "Heading 3", exact=True, y=300, step=-3)); L.call("wait", ms=4000)
        return find_scrolling(L, "Heading 3: Egg", exact=True) is not None, ""
    L.t("T-F072-20", "F072", "choosing a tag and pressing Heading 3 changes its kind", retype, "f072-retyped")
    def decoration():
        tap(L, find_scrolling(L, "Paragraph: Larva", exact=True)); L.call("wait", ms=1500)
        tap(L, find_scrolling(L, "Not read aloud", exact=True, y=300, step=-3)); L.call("wait", ms=4000)
        L.call("scroll", x=1100, y=400, dy=-60); L.call("wait", ms=300)
        gone = True
        try: find_scrolling(L, "Paragraph: Larva", exact=True, tries=40)
        except RuntimeError: gone = False
        return L.has("now decoration") and not gone, ""
    L.t("T-F072-21", "F072", "Not read aloud takes the part out of the reading structure", decoration, "f072-decoration")
    def undo():
        L.key("ctrl+z"); L.call("wait", ms=2500)
        L.call("scroll", x=1100, y=400, dy=-60); L.call("wait", ms=300)
        L.click("Checks", exact=True); L.call("wait", ms=1500); L.click("Tags", exact=True); L.call("wait", ms=3000)
        return find_scrolling(L, "Paragraph: Larva", exact=True) is not None, ""
    L.t("T-F072-22", "F072", "Ctrl+Z brings it back", undo)
