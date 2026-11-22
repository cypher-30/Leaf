import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F020: turn a text box that is on the page a quarter turn at a time (Notes panel, picked text box).
with Leaf("F020 turn a text box") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.call("go_to_page", page=3)
    L.click("Add notes: highlight"); L.call("wait", ms=400)
    L.click("Text box X", exact=True)
    L.call("drag", x1=560, y1=650, x2=800, y2=690)
    L.type("Turned note"); L.call("wait", ms=300)
    L.call("click", x=600, y=820); L.call("wait", ms=1000)  # click outside to finish
    L.click("Text box X", exact=True); L.call("wait", ms=300)  # put the tool down

    def turn_right():
        L.call("click", x=640, y=665); L.call("wait", ms=600)  # clicking the box picks it (and opens it for typing)
        rev = L.state()["revision"]
        L.click("Turn right", exact=True); L.call("wait", ms=1500)
        said = L.node("This box is turned a quarter turn to the right")
        return L.state()["revision"] > rev and said is not None, "revision %s -> %s, panel says turned: %s" % (rev, L.state()["revision"], said is not None)
    L.t("T-F020-12", "F020", "Turn right stands a picked text box on end as one step", turn_right, "f020-box-turned")

    def turn_back():
        rev = L.state()["revision"]
        L.click("Turn left", exact=True); L.call("wait", ms=1500)
        upright = L.node("The box grows downwards when the words need more room") is not None
        return L.state()["revision"] > rev and upright, "revision %s -> %s, upright again: %s" % (rev, L.state()["revision"], upright)
    L.t("T-F020-13", "F020", "Turn left puts the text box back the right way up", turn_back, "f020-box-back")
