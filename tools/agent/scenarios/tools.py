import os, sys, time, glob
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

SKIP = ("Home", "Open", "Save (", "Save a copy", "Undo", "Redo", "Turn this", "Organise pages:", "Delete this", "Zoom", "Fit", "Reading", "Page layout", "Print (", "Find in",
        "Add notes:", "Fill in a", "Sign:", "Add picture:", "Redact:", "Edit text:", "Ctrl K", "Settings (", "Hide the", "Close leaf", "Back", "Choose another", "More:", "Show the page")

def wait_idle(L, secs=120):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=1000)
    return False

T0 = time.time()

def fresh(pattern):
    return [f for f in glob.glob(pattern, recursive=True) if os.path.getmtime(f) >= T0]

def newest(pattern):
    fs = sorted(glob.glob(pattern, recursive=True), key=os.path.getmtime)
    return fs[-1] if fs else None

def buttons(L):
    return [x for x in L.tree(limit=500) if x["role"] in ("Button",) and (x["text"] or x["description"]) and not (x["text"] or x["description"]).startswith(SKIP) and x["y"] > 100]

def action(L, *words, scroll=True):
    """Scrolls to the bottom of the screen and clicks the first enabled button containing one of the words."""
    if scroll: L.call("scroll", x=640, y=600, dy=40)
    for b in buttons(L):
        t = (b["text"] or b["description"]).lower()
        if any(w.lower() in t for w in words):
            if not b["enabled"]:
                raise RuntimeError("button '%s' is off" % t)
            L.call("click", x=b["x"], y=b["y"]); return t
    raise RuntimeError("no button with %s among %s" % (words, [(b["text"] or b["description"])[:30] for b in buttons(L)]))

def top(L):
    L.call("scroll", x=640, y=500, dy=-60)

with Leaf("pdf tools") as L:
    rep = L.copy("leaf-test-1-report.pdf"); frm = L.copy("leaf-test-2-form.pdf"); scan = L.copy("leaf-test-3-scan.pdf")
    work = L.state()["scratch_folder"]
    L.open(rep)

    # ---- Merge F044 / F045 ----
    L.cmd("merge")
    L.call("answer_dialogs", paths=[rep, frm]); L.click("Add PDFs"); L.call("wait", ms=800)
    L.t("T-F044-01", "F044", "two files are listed after Add PDFs", lambda: L.has("leaf-test-2-form.pdf") and L.has("leaf-test-1-report.pdf"), "t-f044-files")
    # reorder with the arrows: the second file moves up
    def reorder():
        items = [n for n in L.tree(limit=300) if n["text"].endswith(".pdf")]
        before = [n["text"] for n in items]
        ups = [n for n in L.tree(limit=300) if (n["description"] or "").startswith("Move ") and (n["description"] or "").endswith(" up")]
        if not ups: return False, "no move-up arrows: " + str([n["description"] for n in L.tree(limit=300) if n["description"]][:20])
        L.call("click", x=ups[-1]["x"], y=ups[-1]["y"]); L.call("wait", ms=300)
        after = [n["text"] for n in L.tree(limit=300) if n["text"].endswith(".pdf")]
        L.call("click", x=ups[-1]["x"], y=ups[-1]["y"])
        return before != after, f"{before} -> {after}"
    L.t("T-F044-05", "F044", "the arrows change the file order", reorder, "t-f044-reorder")
    out = os.path.join(work, "merged-out.pdf")
    def merge():
        L.call("answer_dialogs", paths=[out]); action(L, "Merge into one PDF"); wait_idle(L); L.call("wait", ms=800)
        d = L.call("read_pdf", path=out); return d["pages"] == 13, f"{d['pages']} pages"
    L.t("T-F044-02", "F044", "merging the report (11) and the form (2) makes a 13-page file", merge)
    L.t("T-F044-03", "F044", "the merged file opens in a tab", lambda: any(t["name"] == "merged-out.pdf" for t in L.state()["tabs"]), "t-f044-merged-open")
    def bookmarks():
        d = L.call("read_pdf", path=out); return len(d["outline_top"]) >= 2, str(d["outline_top"][:4])
    L.t("T-F045-01", "F045", "Add a bookmark for each file puts a bookmark per file in the merged PDF", bookmarks)
    L.key("escape")

    # ---- Mix F046: two files, mix option ----
    L.open(rep); L.cmd("merge")
    L.call("answer_dialogs", paths=[rep, frm]); L.click("Add PDFs"); L.call("wait", ms=800)
    # the open file may already be listed: remove extras so there are exactly the two
    def mixing():
        files = [n["text"] for n in L.tree(limit=300) if n["text"].endswith(".pdf")]
        n = L.node("Mix the pages of the two files")
        if not n or not n["enabled"]: return False, f"mix not enabled; files {files}"
        L.call("click", x=n["x"], y=n["y"]); L.call("wait", ms=300)
        out2 = os.path.join(work, "mixed-out.pdf"); L.call("answer_dialogs", paths=[out2]); action(L, "Merge into one PDF"); wait_idle(L); L.call("wait", ms=600)
        d = L.call("read_pdf", path=out2, page=2); return d["pages"] == 13, f"{d['pages']} pages; page 2 starts: {d['text'][:40]!r}"
    L.t("T-F046-01", "F046", "Mix pages from two files writes a file with every page", mixing, "t-f046-mix")
    L.key("escape")

    # ---- Split F049 / F050 / F052 ----
    L.open(rep); L.cmd("split")
    L.t("T-F049-00", "F049", "Split shows the open file and a preview of 3 files", lambda: L.has("Preview: 3 files") and L.has("pages 1-5"), "t-f049-preview")
    def split_default():
        action(L, "Split into"); wait_idle(L); L.call("wait", ms=1000)
        fs = sorted(fresh(os.path.join(work, "**", "leaf-test-1-report*(split)*", "*.pdf")))
        pages = [L.call("read_pdf", path=f)["pages"] for f in fs]
        return pages == [5, 5, 1], f"{len(fs)} files, pages {pages}"
    L.t("T-F049-01", "F049", "Every few pages (5) of an 11-page file makes files of 5, 5 and 1 pages", split_default, "t-f049-split")
    top(L)
    L.click("Every page"); L.call("wait", ms=500)
    L.t("T-F049-02", "F049", "Every page previews 11 files", lambda: L.has("Preview: 11 files"))
    L.click("Odd and even pages"); L.call("wait", ms=500)
    L.t("T-F049-03", "F049", "Odd and even pages previews 2 files", lambda: L.has("Preview: 2 files"), "t-f049-oddeven")
    L.click("Page ranges"); L.call("wait", ms=400)
    def ranges():
        e = [n for n in L.tree() if n["editable"]]
        if not e: return False, "no field"
        L.call("click", x=e[0]["x"], y=e[0]["y"]); L.key("ctrl+a"); L.type("1-3, 5-7"); L.call("wait", ms=500)
        return L.has("Preview: 2 files"), "ranges typed"
    L.t("T-F049-04", "F049", "typed page ranges (1-3, 5-7) preview 2 files", ranges, "t-f049-ranges")
    L.click("Every page")
    def name_pieces():
        n0 = L.node("Example:")
        L.click("Pages it has"); L.call("wait", ms=300)
        n1 = L.node("Example:")
        return n0 and n1 and n0["text"] != n1["text"], f"{n0 and n0['text']} -> {n1 and n1['text']}"
    L.t("T-F052-01", "F052", "ticking 'Pages it has' changes the example file name", name_pieces, "t-f052-names")
    L.click("By bookmarks"); L.call("wait", ms=700)
    L.t("T-F050-01", "F050", "By bookmarks offers levels and previews the pieces", lambda: L.has("Which bookmarks") and L.has("Top level"), "t-f050-bookmarks")
    L.click("By file size"); L.call("wait", ms=4000)
    L.t("T-F050-02", "F050", "By file size asks for a size and says when the file already fits", lambda: L.has("Biggest size of one new file") and L.has("nothing to split"), "t-f050-size")
    L.key("escape")

    # ---- Compress F059 ----
    L.open(rep); L.cmd("compress")
    def compress():
        action(L, "Make a smaller copy"); wait_idle(L); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "leaf-test-1-report*(compressed).pdf"))
        msg = [x["text"] for x in L.tree(limit=300) if x["text"] and ("smaller" in x["text"].lower() or "not " in x["text"].lower())][:4]
        if not f: return L.has("not smaller") or L.has("already"), f"no file written: {msg}"
        d = L.call("read_pdf", path=f); return d["pages"] == 11 and os.path.getsize(f) <= os.path.getsize(rep), f"{os.path.getsize(f)} bytes vs {os.path.getsize(rep)}"
    L.t("T-F059-01", "F059", "Compress writes a not-bigger copy with all pages, or says it would not be smaller", compress, "t-f059-compress")
    L.key("escape")
    # a scan compresses a lot
    L.open(scan); L.cmd("compress")
    def compress_scan():
        action(L, "Make a smaller copy"); wait_idle(L, 180); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "leaf-test-3-scan*(compressed).pdf"))
        if not f: return False, "no file"
        return os.path.getsize(f) < os.path.getsize(scan), f"{os.path.getsize(f)} vs {os.path.getsize(scan)}"
    L.t("T-F059-02", "F059", "a scan gets clearly smaller", compress_scan, "t-f059-scan")
    L.key("escape")

    # ---- Convert F053 / F054 ----
    L.open(rep); L.cmd("convert")
    def to_pictures():
        action(L, "Save pages as pictures"); wait_idle(L); L.call("wait", ms=2000)
        pics = fresh(os.path.join(work, "**", "leaf-test-1-report*", "*.png"))
        return len(pics) == 11, f"{len(pics)} png files"
    L.t("T-F053-01", "F053", "PDF to pictures writes one PNG per page", to_pictures, "t-f053-pictures")
    top(L)
    def pics_to_pdf():
        pics = sorted(glob.glob(os.path.join(work, "**", "leaf-test-1-report*", "*.png"), recursive=True))[:3]
        if len(pics) < 3: return False, "no pictures to use"
        L.click("Pictures to PDF", exact=True); L.call("wait", ms=400)
        L.call("answer_dialogs", paths=pics); action(L, "Choose pictures", scroll=False); L.call("wait", ms=1200)
        action(L, "Make the PDF", "Make a PDF", "Save as PDF", "Make PDF"); wait_idle(L); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "*.pdf"))
        d = L.call("read_pdf", path=f); return d["pages"] == 3, f"{os.path.basename(f)} {d['pages']} pages"
    L.t("T-F053-02", "F053", "three pictures make a 3-page PDF", pics_to_pdf, "t-f053-pics2pdf")
    top(L)
    def to_text():
        L.click("PDF to text", exact=True); L.call("wait", ms=500)
        action(L, "Save the words", "Save as", "Save the text", "Make the text", "Save text"); wait_idle(L); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "leaf-test-1-report*.txt"))
        if not f: return False, "no .txt"
        t = open(f, encoding="utf-8", errors="replace").read()
        return "Honey Bee" in t, f"{os.path.basename(f)} {len(t)} chars"
    L.t("T-F054-01", "F054", "PDF to text writes the words of the PDF", to_text, "t-f054-text")
    top(L)
    def to_md():
        L.click("Markdown (.md)"); action(L, "Save the words", "Save as", "Save the text", "Make the text", "Save text"); wait_idle(L); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "leaf-test-1-report*.md"))
        if not f: return False, "no .md"
        t = open(f, encoding="utf-8", errors="replace").read()
        return t.lstrip().startswith("#") or "\n#" in t, f"{os.path.basename(f)} heading marks: {t[:50]!r}"
    L.t("T-F054-02", "F054", "Markdown output has heading marks", to_md)
    L.key("escape")

    # ---- Protect F064 ----
    L.open(rep); L.cmd("protect")
    def protect():
        pw = [n for n in L.tree(limit=300) if n["editable"]]
        if len(pw) < 2: return False, f"{len(pw)} password boxes"
        L.call("click", x=pw[0]["x"], y=pw[0]["y"]); L.type("Sunflower9")
        L.call("click", x=pw[1]["x"], y=pw[1]["y"]); L.type("Sunflower9")
        action(L, "Make a protected copy"); wait_idle(L); L.call("wait", ms=1500)
        f = newest(os.path.join(work, "**", "leaf-test-1-report*(protected).pdf"))
        if not f: return False, "no file"
        return b"/Encrypt" in open(f, "rb").read(), os.path.basename(f)
    L.t("T-F064-01", "F064", "Add a password writes an encrypted copy", protect, "t-f064-protect")
    L.key("escape")
    # open the protected copy: a password prompt appears; the right password opens it
    prot = newest(os.path.join(work, "**", "leaf-test-1-report*(protected).pdf"))
    def open_protected():
        st = L.try_call("open_file", path=prot)
        s = L.state()
        asked = any(d.startswith("password") for d in s["dialogs"])
        if not asked: return False, f"no password prompt: {s['dialogs']} {st if isinstance(st, dict) and 'error' in st else ''}"
        L.type("wrongpass"); L.key("enter"); L.call("wait", ms=1500)
        still = any(d.startswith("password") for d in L.state()["dialogs"])
        L.key("ctrl+a"); L.key("backspace"); L.type("Sunflower9"); L.key("enter"); L.call("wait", ms=2000)
        s = L.state()
        return still and not any(d.startswith("password") for d in s["dialogs"]) and s["pages"] == 11, f"wrong password kept the prompt: {still}; then pages={s['pages']}"
    L.t("T-F064-02", "F064", "a protected file asks for its password, refuses a wrong one and opens with the right one", open_protected, "t-f064-open")

    # ---- OCR F062 ----
    L.open(rep)
    L.call("answer_dialogs", paths=[scan]); L.cmd("ocr")
    def ocr():
        L.click("Choose another"); L.call("wait", ms=1000)
        r = action(L, "Make a searchable copy"); ok = wait_idle(L, 400); L.call("wait", ms=2000)
        f = newest(os.path.join(work, "**", "leaf-test-3-scan*(searchable).pdf")) or newest(os.path.join(work, "**", "leaf-test-3-scan*earch*.pdf"))
        if not f: return False, "no output (idle=%s)" % ok
        words = L.call("read_pdf", path=f, page=1)["text"]
        return any(w in words for w in ("Hosepipes", "Greenway", "beetroot")), f"{len(words)} chars: {words[:80]!r}"
    L.t("T-F062-01", "F062", "Scan to text makes a searchable copy with the scan's words", ocr, "t-f062-ocr")
    L.key("escape")

    # ---- Batch F068 ----
    L.open(rep); L.cmd("batch")
    L.call("answer_dialogs", paths=[rep, frm]); L.click("Add PDFs"); L.call("wait", ms=900)
    L.t("T-F068-01", "F068", "Batch lists the added PDFs, each waiting", lambda: L.has("Waiting") and L.has("leaf-test-2-form.pdf"), "t-f068-batch")
    print("batch labels:", [(b["text"] or b["description"])[:40] for b in buttons(L)])
