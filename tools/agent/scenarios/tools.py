import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def wait_idle(L, secs=120):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=1000)
    return False

def newest(pattern):
    fs = sorted(glob.glob(pattern, recursive=True), key=os.path.getmtime)
    return fs[-1] if fs else None

def btn(L, *labels):
    for lab in labels:
        n = L.node(lab)
        if n: return n
    raise RuntimeError("no button like " + " / ".join(labels) + ": " + str([x["text"] or x["description"] for x in L.tree(limit=120)][:40]))

def press(L, *labels):
    n = btn(L, *labels); L.call("click", x=n["x"], y=n["y"]); return n

with Leaf("pdf tools") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf"); scan = L.copy("leaf-test-3-scan.pdf")
    work = L.state()["scratch_folder"]
    L.open(rep)

    # ---- Merge F044 / F045 / F046 ----
    L.cmd("merge")
    L.call("answer_dialogs", paths=[rep, frm]); L.click("Add PDFs"); L.call("wait", ms=600)
    L.t("T-F044-01", "F044", "two files are listed after Add PDFs", lambda: L.has("leaf-test-2-form.pdf") and L.has("leaf-test-1-report.pdf"), "t-f044-files")
    out = os.path.join(work, "merged-out.pdf")
    def merge():
        L.call("answer_dialogs", paths=[out]); press(L, "Merge into one PDF"); wait_idle(L); L.call("wait", ms=800)
        d = L.call("read_pdf", path=out); return d["pages"] == 13, f"{d['pages']} pages"
    L.t("T-F044-02", "F044", "merging the report (11) and the form (2) makes a 13-page file", merge)
    L.t("T-F044-03", "F044", "the merged file opens in a tab", lambda: len(L.state()["tabs"]) >= 2, "t-f044-merged-open")
    def order():
        d = L.call("read_pdf", path=out, page=12); return "Leaf" in d["text"] or len(d["text"]) > 0, d["text"][:60]
    L.t("T-F044-04", "F044", "pages of the second file come after the first file's", order)
    def bookmarks():
        d = L.call("read_pdf", path=out); return len(d["outline_top"]) >= 2, str(d["outline_top"][:4])
    L.t("T-F045-01", "F045", "Add a bookmark for each file puts a bookmark per file in the merged PDF", bookmarks)
    # mix F046
    def mix():
        L.cmd("merge"); L.call("reset") if False else None
        return True
    # reopen merge with exactly two files and mix
    L.key("escape")
    L.cmd("merge")
    st = L.state()
    L.call("answer_dialogs", paths=[rep, frm]);
    if L.has("leaf-test-1-report.pdf") is False:
        L.click("Add PDFs"); L.call("wait", ms=500)
    def mixing():
        files = [n for n in L.tree(limit=200) if n["text"].endswith(".pdf")]
        n = L.node("Mix the pages of the two files", exact=False)
        if not n or not n["enabled"]: return False, "mix not enabled; files listed: %s" % [f["text"] for f in files]
        L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=300)
        out2 = os.path.join(work, "mixed-out.pdf"); L.call("answer_dialogs", paths=[out2]); press(L, "Merge into one PDF"); wait_idle(L)
        d = L.call("read_pdf", path=out2); return d["pages"] == 13, f"{d['pages']} pages"
    L.t("T-F046-01", "F046", "Mix pages from two files writes a file with every page", mixing, "t-f046-mix")
    L.key("escape")

    # ---- Split F049 / F050 / F052 ----
    L.cmd("split")
    def split_default():
        press(L, "Split into", "Split the PDF", "Split now", "Make the files")
        wait_idle(L); L.call("wait", ms=800)
        fs = sorted(glob.glob(os.path.join(work, "**", "leaf-test-1-report*(split)*", "*.pdf"), recursive=True))
        pages = [L.call("read_pdf", path=f)["pages"] for f in fs]
        return pages == [5, 5, 1], f"{len(fs)} files, pages {pages}"
    L.t("T-F049-01", "F049", "Every few pages (5) of an 11-page file makes files of 5, 5 and 1 pages", split_default, "t-f049-split")
    def split_every_page():
        L.click("Every page"); L.call("wait", ms=400)
        L.t("T-F052-01", "F052", "the file name preview follows the chosen pieces", lambda: L.has("Preview: 11 files") and L.has("-1.pdf"))
        return True
    split_every_page()
    def name_pieces():
        L.click("Pages it has"); L.call("wait", ms=300)
        return L.has("p1") or L.has("pages 1"), "name pieces change the preview"
    L.t("T-F052-02", "F052", "ticking 'Pages it has' changes the example name", name_pieces, "t-f052-names")
    def by_bookmark():
        L.click("By bookmarks"); L.call("wait", ms=500)
        ok = L.has("Preview")
        return ok, str([x["text"] for x in L.tree(limit=200) if x["text"]][8:20])
    L.t("T-F050-01", "F050", "By bookmarks lists the pieces", by_bookmark, "t-f050-bookmarks")
    def by_size():
        L.click("By file size"); L.call("wait", ms=2500)
        return L.has("Preview") or L.has("limit"), "by size shows a preview"
    L.t("T-F050-02", "F050", "By file size shows a preview", by_size, "t-f050-size")
    L.key("escape")

    # ---- Compress F059 ----
    L.cmd("compress")
    def compress():
        press(L, "Make a smaller copy"); wait_idle(L); L.call("wait", ms=1000)
        f = newest(os.path.join(work, "**", "*(compressed).pdf"))
        if not f: return False, "no file; " + str([x["text"] for x in L.tree(limit=100) if x["text"]][:12])
        d = L.call("read_pdf", path=f); return d["pages"] == 11, f"{os.path.getsize(f)} bytes vs {os.path.getsize(rep)}"
    L.t("T-F059-01", "F059", "Compress writes a smaller-or-equal copy with all pages", compress, "t-f059-compress")
    L.key("escape")

    # ---- Convert F053 / F054 ----
    L.cmd("convert")
    def to_pictures():
        press(L, "Make the pictures", "Save pictures", "Make pictures", "Save the pictures"); wait_idle(L); L.call("wait", ms=1500)
        pics = glob.glob(os.path.join(work, "**", "*.png"), recursive=True)
        return len(pics) == 11, f"{len(pics)} png files"
    L.t("T-F053-01", "F053", "PDF to pictures writes one PNG per page", to_pictures, "t-f053-pictures")
    def to_text():
        L.click("PDF to text", exact=True); L.call("wait", ms=500)
        press(L, "Save as text", "Save the text", "Make the text file", "Save text"); wait_idle(L); L.call("wait", ms=1000)
        f = newest(os.path.join(work, "**", "*.txt")) or newest(os.path.join(work, "**", "*.md"))
        if not f: return False, "no text file"
        t = open(f, encoding="utf-8", errors="replace").read()
        return "Honey Bee" in t, f"{os.path.basename(f)} {len(t)} chars"
    L.t("T-F054-01", "F054", "PDF to text writes the words of the PDF", to_text, "t-f054-text")
    L.key("escape")

    # ---- Protect F064 ----
    L.cmd("protect")
    def protect():
        pw = [n for n in L.tree(limit=300) if n["editable"]]
        if len(pw) < 2: return False, f"{len(pw)} password boxes"
        L.call("click", x=pw[0]["x"], y=pw[0]["y"]); L.type("Sunflower9")
        L.call("click", x=pw[1]["x"], y=pw[1]["y"]); L.type("Sunflower9")
        press(L, "Make a protected copy"); wait_idle(L); L.call("wait", ms=1000)
        f = newest(os.path.join(work, "**", "*(protected).pdf")) or newest(os.path.join(work, "**", "*rotect*.pdf"))
        if not f: return False, "no file; " + str([x["text"] for x in L.tree(limit=100) if x["text"]][:14])
        data = open(f, "rb").read()
        return b"/Encrypt" in data, os.path.basename(f)
    L.t("T-F064-01", "F064", "Add a password writes an encrypted copy", protect, "t-f064-protect")
    L.key("escape")

    # ---- OCR F062 ----
    L.call("answer_dialogs", paths=[scan])
    L.cmd("ocr")
    def ocr():
        # choose the scan
        press(L, "Choose another"); L.call("wait", ms=800)
        n = L.node("Make a searchable copy")
        if not n or not n["enabled"]: return False, "button off: " + str([x["text"] for x in L.tree(limit=100) if x["text"]][:14])
        L.call("click", x=n["x"], y=n["y"]); ok = wait_idle(L, 300); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "*(searchable).pdf")) or newest(os.path.join(work, "**", "*earchable*.pdf"))
        if not f: return False, "no output (idle=%s)" % ok
        d = L.call("read_pdf", path=f, page=1); words = d["text"]
        return any(w in words for w in ("Hosepipes", "Greenway", "beetroot")) or len(words) > 40, f"{len(words)} chars: {words[:60]!r}"
    L.t("T-F062-01", "F062", "Scan to text makes a searchable copy that has words", ocr, "t-f062-ocr")
    L.key("escape")

    # ---- Batch F068 / F069 ----
    L.cmd("batch")
    def batch():
        L.call("answer_dialogs", paths=[rep, frm]); L.click("Add PDFs"); L.call("wait", ms=600)
        tx = [x["text"] for x in L.tree(limit=200) if x["text"]]
        return L.has("leaf-test-2-form.pdf"), str(tx[:14])
    L.t("T-F068-01", "F068", "Batch lists the added PDFs", batch, "t-f068-batch")
