"""The toolbar's page box: click, type a page number, Enter goes there; a wrong number is explained; Esc puts it back; Ctrl+G focuses it."""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def box(L):
    for n in L.tree(limit=400):
        if n["description"] and "Type a page number" in n["description"]:
            return n
    return None

with Leaf("Page box") as L:
    L.try_call("set_window", width=1280, height=900)
    rep = L.copy("leaf-test-1-report.pdf")
    L.open(rep); L.call("wait", ms=800)
    b = box(L)
    L.check("T-PAGEBOX-01", "F001", b is not None and L.has("of 11"), "the toolbar shows the page as a box followed by \"of 11\"", L.shot("pagebox-start"))

    L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=200)
    L.type("7"); L.key("enter"); L.call("wait", ms=1200)
    L.check("T-PAGEBOX-02", "F001", L.state()["page"] == 7, "click, type 7, Enter: page 7 is shown [page %s]" % L.state()["page"], L.shot("pagebox-went"))

    L.call("click", x=b["x"], y=b["y"]); L.call("wait", ms=200)
    L.type("40"); L.key("enter"); L.call("wait", ms=400)
    L.check("T-PAGEBOX-03", "F001", L.has("There is no page 40. This file has pages 1 to 11.") and L.state()["page"] == 7, "a page that does not exist is explained and nothing moves", L.shot("pagebox-wrong"))

    L.key("escape"); L.call("wait", ms=300)
    L.check("T-PAGEBOX-04", "F001", not L.has("There is no page 40") and L.state()["page"] == 7 and box(L) is not None, "Esc puts the page number back and hides the message")

    # while the box has the keyboard, Page Down does not turn the page; afterwards it does
    L.key("ctrl+g"); L.call("wait", ms=300)
    L.key("pagedown"); L.call("wait", ms=600)
    kept = L.state()["page"] == 7
    L.type("2"); L.key("enter"); L.call("wait", ms=1200)
    L.check("T-PAGEBOX-05", "F001", kept and L.state()["page"] == 2, "Ctrl+G focuses the box; the reading keys leave it alone; 2 and Enter go to page 2 [page %s]" % L.state()["page"], L.shot("pagebox-ctrlg"))
    L.key("pagedown"); L.call("wait", ms=900)
    L.check("T-PAGEBOX-06", "F001", L.state()["page"] == 3, "after Enter the keyboard is back with the reader: Page Down goes on to page 3 [page %s]" % L.state()["page"])
