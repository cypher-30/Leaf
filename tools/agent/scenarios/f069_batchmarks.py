import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# F069 page actions in Batch (Bates numbers counting on across files, watermark) and F068 a batch run all the way to the end.
def wait_idle(L, secs=180):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None and not L.has("The batch is running"): return True
        L.call("wait", ms=1000)
    return False

def click_scrolling(L, text, tries=8):
    L.call("scroll", x=640, y=500, dy=-60)
    for _ in range(tries):
        r = L.try_call("click_text", text=text)
        if not (isinstance(r, dict) and "error" in r): return True
        L.call("scroll", x=640, y=500, dy=5); L.call("wait", ms=200)
    raise RuntimeError("could not find " + text)

def editable_with(L, words):
    return next((n for n in L.tree(limit=600) if n["editable"] and words.lower() in (n["text"] or n["description"] or "").lower()), None)

def type_into(L, words, text):
    n = editable_with(L, words)
    if n is None: raise RuntimeError("no box '%s'" % words)
    L.call("click", x=n["x"], y=n["y"]); L.key("ctrl+a"); L.type(text)

with Leaf("F069 batch page actions") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf")
    work = L.state()["scratch_folder"]; T0 = time.time()
    L.open(rep); L.cmd("batch"); L.call("wait", ms=800)
    L.call("answer_dialogs", paths=[rep, frm]); L.click("Add PDFs"); L.call("wait", ms=900)
    click_scrolling(L, "Add Bates numbers"); L.call("wait", ms=500)
    # editable boxes have no labels in the tree: the Bates boxes are the four on one row (before, start, digits, after)
    four = []
    for _ in range(12):
        eds = [n for n in L.tree(limit=800) if n["editable"]]
        rows = {}
        for n in eds: rows.setdefault(round(n["y"] / 6), []).append(n)
        four = [r for r in rows.values() if len(r) == 4 and all(100 < n["y"] < 800 for n in r)]
        if four: break
        L.call("scroll", x=640, y=500, dy=4); L.call("wait", ms=250)
    if not four: L.shot("f069-debug"); raise RuntimeError("Bates boxes not found")
    row = sorted(four[0], key=lambda n: n["x"])
    for n, text in zip(row[:3], ("CASE-", "100", "5")):
        L.call("click", x=n["x"], y=n["y"]); L.key("ctrl+a"); L.type(text)
    L.call("wait", ms=300)
    L.t("T-F069-01", "F069", "the Bates action shows what the first page will read", lambda: L.has("The first page will read: CASE-00100"), "f069-bates-options")
    def run_to_end():
        click_scrolling(L, "Start the batch"); ok = wait_idle(L); L.call("wait", ms=800)
        outs = sorted(f for f in glob.glob(os.path.join(work, "**", "* (Bates).pdf"), recursive=True) if os.path.getmtime(f) >= T0)
        L.call("scroll", x=640, y=500, dy=-60); L.call("wait", ms=300)
        return ok and len(outs) == 2 and L.has("Done"), "outputs=%s" % [os.path.basename(o) for o in outs]
    L.t("T-F068-02", "F068", "a batch of two files runs to the end and makes both results", run_to_end, "f069-bates-done")
    L.t("T-F069-02", "F069", "Bates numbers count on: the second file starts at CASE-00111 (11 pages + 100)",
        lambda: (L.has("CASE-00100 to CASE-00110") and L.has("CASE-00111 to CASE-00112"), "notes shown"))
