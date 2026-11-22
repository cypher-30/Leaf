import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def labels(L): return [(x["text"] or x["description"]) for x in L.tree(limit=300) if (x["text"] or x["description"])]
def has_pre(L, pre): return any(t.startswith(pre) for t in labels(L))

with Leaf("F075 panel folding, reading view, F004 tabs") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.call("wait", ms=1500)
    L.check("T-F075-01", "F075", L.has("Pages") and L.has("Contents") and has_pre(L, "Hide the page list"), "the page list shows with a fold button", L.shot("f075-open"))
    n = next(x for x in L.tree(limit=300) if (x["text"] or x["description"]).startswith("Hide the page list"))
    L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=700)
    L.check("T-F075-02", "F075", has_pre(L, "Show the page list"), "folding hides the page list and offers to show it again", L.shot("f075-folded"))
    n = next(x for x in L.tree(limit=300) if (x["text"] or x["description"]).startswith("Show the page list"))
    L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=700)
    L.check("T-F075-03", "F075", L.has("Contents"), "the page list comes back", L.shot("f075-back"))
    L.click("More: open, save a copy"); L.call("wait", ms=400)  # Reading view is in the toolbar's More menu
    n = next(x for x in L.tree(limit=300) if (x["text"] or x["description"]).startswith("Reading view"))
    L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=900)
    L.check("T-F075-04", "F075", not L.has("Contents") and not L.has("Add notes:"), "reading view hides the side panel and toolbar", L.shot("f075-reading"))
    L.key("escape"); L.call("wait", ms=700)
    L.check("T-F075-05", "F075", L.has("Add notes:"), "Escape leaves reading view", L.shot("f075-left"))
    L.open(L.copy("leaf-test-2-form.pdf")); L.call("wait", ms=1500)
    L.check("T-F004-01", "F004", L.has("leaf-test-1-report.pdf") and L.has("leaf-test-2-form.pdf"), "two files sit in two tabs", L.shot("f004-tabs"))
    L.click("leaf-test-1-report.pdf", exact=True); L.call("wait", ms=900)
    L.check("T-F004-02", "F004", L.state()["file"].endswith("leaf-test-1-report.pdf"), "clicking a tab switches to that file", L.shot("f004-switch"))
