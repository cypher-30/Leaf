import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F042: find sideways or upside-down pages; nothing turns until "Turn them upright", which is one undoable step.
with Leaf("F042 find sideways pages") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    L.open(rep); L.cmd("organise"); L.call("wait", ms=1000)
    L.click("Select all", exact=True); L.click("Turn left", exact=True); L.call("wait", ms=2500)
    rev = L.state()["revision"]
    def find():
        L.click("Find sideways or upside-down pages", exact=True); L.call("wait", ms=6000)
        st = L.state()
        return L.has("Found 11 pages to turn") and L.has("Turn them upright (11)") and st["revision"] == rev, "revision %s -> %s" % (rev, st["revision"])
    L.t("T-F042-01", "F042", "after turning every page left, the finder chooses all 11 and turns nothing", find, "f042-found")
    def turn():
        L.click("Turn them upright (11)", exact=True); L.call("wait", ms=2500)
        st = L.state()
        return st["revision"] == rev + 1 and not L.has("Turn them upright (11)"), "revision %s" % st["revision"]
    L.t("T-F042-02", "F042", "Turn them upright puts them back in one step", turn, "f042-turned")
    def again():
        L.click("Find sideways or upside-down pages", exact=True); L.call("wait", ms=6000)
        return L.has("Every page is the right way up"), ""
    L.t("T-F042-03", "F042", "looking again finds nothing to turn", again)
