import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=60):
    import time
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

def seen_in_panel(L, text, tries=20):
    """True when [text] is in the panel, scrolling it down to look (the list sits below the box choices), then back to the top."""
    found = False
    for _ in range(tries):
        if L.node(text) is not None: found = True; break
        L.call("scroll", x=1100, y=640, dy=3); L.call("wait", ms=150)
    L.call("scroll", x=1100, y=400, dy=-60); L.call("wait", ms=300)
    return found

def name_box(L):
    """The editable box that holds the field's name (the first editable one in the panel)."""
    for n in L.tree(limit=300):
        if n["editable"] and n["x"] > 940:
            return n
    return None

with Leaf("F030 form builder") as L:
    L.try_call("set_window", width=1280, height=1700)  # the panel grew with Find blanks; keep its buttons on screen
    rep = L.copy("leaf-test-1-report.pdf")
    L.open(rep)
    L.cmd("formbuild")
    L.call("wait", ms=800)
    L.check("T-F030-01", "F030", L.state()["panel"] == "Build a form" and L.has("Add a box"), "palette command opens the Build a form panel", L.shot("f030-open"))

    # a text line: choose the kind, then drag a box in the blank part of page 1 (below the body text, tab strip counted)
    L.click("Text line", exact=True); L.call("wait", ms=400)
    nb = name_box(L)
    L.check("T-F030-02", "F030", nb is not None and L.has("Now drag a box on the page"), "choosing Text line suggests a name and asks for a drag", L.shot("f030-kind"))
    L.call("drag", x1=330, y1=760, x2=700, y2=800)
    L.call("wait", ms=1500)
    L.check("T-F030-03", "F030", L.has("Added \"Text 1\"") and L.state()["unsaved"] is True and L.state()["can_undo"] is True, "a dragged box makes the field, unsaved and undoable", L.shot("f030-added"))
    L.check("T-F030-04", "F030", seen_in_panel(L, "Boxes on page 1 (1)"), "the page lists the new box in the tab order")

    # a tick box next to it (the tool stays chosen? choose it explicitly)
    L.click("Tick box", exact=True); L.call("wait", ms=400)
    L.call("drag", x1=330, y1=820, x2=360, y2=845)
    L.call("wait", ms=1500)
    L.check("T-F030-05", "F030", seen_in_panel(L, "Boxes on page 1 (2)"), "a tick box is added too", L.shot("f030-tick"))

    # choose the text line by clicking it on the page, rename it, mark it must-be-filled
    L.key("escape"); L.call("wait", ms=300)
    L.call("click", x=500, y=780); L.call("wait", ms=800)
    L.check("T-F030-06", "F030", L.has("Chosen: Text line"), "clicking a box on the page chooses it", L.shot("f030-picked"))
    nb = name_box(L)
    L.call("click", x=nb["x"], y=nb["y"]); L.key("ctrl+a"); L.type("Full name")
    L.click("Save changes"); idle(L); L.call("wait", ms=1200)
    L.check("T-F030-07", "F030", L.has("Changed \"Full name\"") and L.has("Full name"), "renaming and saving changes the field", L.shot("f030-renamed"))

    # a name that clashes is refused in plain words
    L.click("Tick box", exact=True); L.call("wait", ms=400)
    nb = name_box(L)
    L.call("click", x=nb["x"], y=nb["y"]); L.key("ctrl+a"); L.type("Full name")
    L.call("drag", x1=420, y1=820, x2=450, y2=845); L.call("wait", ms=1200)
    L.check("T-F030-08", "F030", L.has("already exists"), "a clashing name is refused in plain words", L.shot("f030-clash"))
    L.key("escape")

    # undo twice takes the rename and then the tick box away; redo not needed
    n_before = L.has("Boxes on page 1 (2)")
    L.key("ctrl+z"); idle(L); L.call("wait", ms=1000)
    L.check("T-F030-09", "F030", L.has("Boxes on page 1 (2)") and L.has("Text 1") and not L.has("Full name"), "Ctrl+Z undoes the rename: the box is called Text 1 again and the tick box is still there", L.shot("f030-undone"))

    # try the form switches to the fill-in panel with the new field in it
    L.click("Try the form"); L.call("wait", ms=1200)
    L.check("T-F030-10", "F030", L.state()["panel"] == "Fill in form", "Try the form opens Fill in form", L.shot("f030-try"))
    # fill the box that was just built: click it on the page, type, and look at what the file now holds
    L.call("click", x=500, y=780); L.call("wait", ms=600)
    L.type("Wanjiru Kamau"); L.key("enter"); idle(L); L.call("wait", ms=1200)
    L.check("T-F030-12", "F030", L.has("Text 1") and L.has("Wanjiru Kamau") and L.state()["can_undo"] is True, "the built box can be filled in: Fill in form lists Text 1 holding the words", L.shot("f030-filled"))
    L.key("escape")
    L.check("T-F030-11", "F030", L.state()["panel"] is None, "Esc closes the panel")
