import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# B004: under a full-page tool (or a question), the reader's controls must not be in the accessibility tree.
READER_ONLY = ("Zoom in", "Zoom out", "Add notes", "Find in this document", "Page layout")

def reader_controls(L):
    return [n["text"] or n["description"] for n in L.tree(limit=800)
            if any((n["text"] or n["description"] or "").startswith(w) for w in READER_ONLY)]

with Leaf("B004 accessibility tree") as L:
    rep = L.copy("leaf-test-1-report.pdf")
    L.open(rep); L.call("wait", ms=800)
    L.t("T-B004-01", "F071", "the reader's controls are listed while reading", lambda: (len(reader_controls(L)) > 0, str(reader_controls(L)[:4])))
    for cmd, name in (("organise", "Organise"), ("merge", "Merge"), ("split", "Split"), ("compress", "Compress"), ("settings", "Settings")):
        L.call("reset"); L.open(rep); L.call("wait", ms=600); L.cmd(cmd); L.call("wait", ms=900)
        L.t("T-B004-%s" % name, "F071", "under %s only that page is listed (B004)" % name,
            lambda: (L.state()["screen"] != "reader" and not reader_controls(L), "screen=%s reader=%s" % (L.state()["screen"], reader_controls(L)[:4])), "t-b004-" + cmd)
