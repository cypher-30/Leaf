import sys, io

MS = "font-family:'Material Symbols Rounded';line-height:1"
MONO = "font-family:'Atkinson Hyperlegible Mono',monospace"
VARS = ("--bg:{{ t.bg }};--sf:{{ t.surface }};--bd:{{ t.border }};--in:{{ t.input }};--tx:{{ t.text }};--mu:{{ t.muted }};"
        "--di:{{ t.disabled }};--db:{{ t.disabledBg }};--ac:{{ t.accent }};--as:{{ t.soft }};--oa:{{ t.onAccent }};"
        "--dg:{{ t.danger }};--ds:{{ t.dangerSoft }};--ok:{{ t.success }};--wn:{{ t.warn }};--ws:{{ t.warnSoft }};"
        "--cv:{{ t.canvas }};--hv:{{ t.hover }};--lf:{{ t.leaf }};--pg:{{ t.page }};--pt:{{ t.pageText }};--pm:{{ t.pageMuted }};"
        "--sh:{{ t.shadow }};--sc:{{ t.scrim }};--se:{{ t.selection }};--hl:{{ t.searchHl }};")


def ic(name, size=18, extra=""):
    return '<span style="%s;font-size:%dpx;%s">%s</span>' % (MS, size, extra, name)


def kbd(s):
    return '<span style="%s;font-size:11px;color:var(--tx);border:1px solid var(--bd);border-radius:4px;padding:1px 5px;white-space:nowrap">%s</span>' % (MONO, s)


def frame(filename, meta, changes, center, panel, overlay=""):
    chg_style = ("border:1px solid var(--bd);color:var(--di)" if changes == "No changes"
                 else "background:var(--ac);color:var(--oa);border:1px solid var(--ac)")
    top = (
        '<div style="height:48px;flex-shrink:0;display:flex;align-items:center;gap:10px;padding-left:8px;background:var(--sf);border-bottom:1px solid var(--bd)">'
        '<div style="height:32px;display:flex;align-items:center;gap:6px;padding:0 10px;font-size:13px;color:var(--mu)">%s Home</div>'
        '<svg width="20" height="20" viewBox="0 0 64 64"><path d="M16 8H38L54 24V52Q54 56 50 56H16Q12 56 12 52V12Q12 8 16 8Z" style="fill:var(--ac)"></path><path d="M38 8C36 19 43 26 54 24C51 15 45 9 38 8Z" style="fill:var(--lf)"></path></svg>'
        '<div style="font-size:14px;font-weight:600">%s</div><div style="font-size:12px;color:var(--mu)">%s</div><div style="flex:1"></div>'
        '<div style="height:32px;width:260px;display:flex;align-items:center;gap:8px;padding:0 10px;border:1px solid var(--in);border-radius:8px;color:var(--mu);font-size:13px;box-sizing:border-box">%s<span style="flex:1">Find a tool</span>%s</div>'
        '<div style="height:32px;display:flex;align-items:center;padding:0 14px;border-radius:8px;font-size:13px;font-weight:600;%s">%s</div>'
        '<div style="display:flex;height:48px;color:var(--mu)">'
        '<div style="width:46px;display:flex;align-items:center;justify-content:center">%s</div>'
        '<div style="width:46px;display:flex;align-items:center;justify-content:center">%s</div>'
        '<div style="width:46px;display:flex;align-items:center;justify-content:center">%s</div></div></div>'
    ) % (ic("arrow_back", 20), filename, meta, ic("search"), kbd("Ctrl K"), chg_style,
         ("Save… · " + changes) if changes != "No changes" else "No changes", ic("remove"), ic("crop_square", 16), ic("close"))
    body = ('<div style="flex:1;display:flex;min-height:0"><div style="flex:1;background:var(--cv);padding:28px 32px;display:flex;flex-direction:column;gap:16px;min-width:0;overflow:hidden">%s</div>'
            '<div style="width:340px;flex-shrink:0;border-left:1px solid var(--bd);background:var(--sf);display:flex;flex-direction:column;min-height:0;overflow:hidden">%s</div></div>') % (center, panel)
    return ('<div style="%sposition:relative;width:1440px;height:900px;flex-shrink:0;display:flex;flex-direction:column;background:var(--bg);color:var(--tx);border-radius:8px;overflow:hidden;box-shadow:0 20px 60px rgba(0,0,0,.18)">%s%s%s</div>'
            % (VARS, top, body, overlay))


def panel_head(icon, task):
    return ('<div style="padding:14px 16px;border-bottom:1px solid var(--bd);display:flex;align-items:center;gap:10px">%s'
            '<div style="display:flex;flex-direction:column;flex:1"><div style="font-size:12px;color:var(--mu)">Task</div><div style="font-size:16px;font-weight:600">%s</div></div>'
            '<div style="height:30px;display:flex;align-items:center;gap:4px;padding:0 10px;border:1px solid var(--in);border-radius:8px;font-size:13px;white-space:nowrap">Change task %s</div></div>'
            ) % (ic(icon, 22, "color:var(--ac)"), task, ic("expand_more"))


def section(inner, last=False):
    return '<div style="padding:16px;display:flex;flex-direction:column;gap:10px;%s">%s</div>' % ("" if last else "border-bottom:1px solid var(--bd);", inner)


def label(s, hint=""):
    h = '<div style="font-size:12px;color:var(--mu);line-height:16px">%s</div>' % hint if hint else ""
    return '<div style="display:flex;flex-direction:column;gap:2px"><div style="font-size:13px;font-weight:500">%s</div>%s</div>' % (s, h)


def radio(title, desc, on=False, right=""):
    st = "border:2px solid var(--ac);background:var(--as)" if on else "border:1px solid var(--in)"
    dot = "border:5px solid var(--ac)" if on else "border:1.5px solid var(--in)"
    r = '<span style="font-size:13px;font-weight:500;white-space:nowrap">%s</span>' % right if right else ""
    d = '<div style="font-size:12px;line-height:16px;color:var(--mu)">%s</div>' % desc if desc else ""
    return ('<div style="display:flex;gap:12px;padding:12px;border-radius:10px;%s"><div style="width:18px;height:18px;border-radius:50%%;flex-shrink:0;box-sizing:border-box;%s;margin-top:1px"></div>'
            '<div style="display:flex;flex-direction:column;gap:4px;flex:1;min-width:0"><div style="display:flex;justify-content:space-between;gap:8px;font-size:14px;font-weight:600"><span>%s</span>%s</div>%s</div></div>'
            ) % (st, dot, title, r, d)


def check(text, desc="", on=True):
    box = ('background:var(--ac);color:var(--oa)' if on else 'border:1.5px solid var(--in)')
    inner = ic("check", 14) if on else ""
    d = '<span style="font-size:12px;color:var(--mu)">%s</span>' % desc if desc else ""
    return ('<div style="display:flex;gap:10px;font-size:13px;line-height:18px;align-items:flex-start"><div style="width:18px;height:18px;flex-shrink:0;border-radius:4px;box-sizing:border-box;display:flex;align-items:center;justify-content:center;%s">%s</div>'
            '<div style="display:flex;flex-direction:column;gap:2px;min-width:0"><span>%s</span>%s</div></div>') % (box, inner, text, d)


def field(value, help_="", mono=False, focus=False, width="100%"):
    b = "2px solid var(--ac)" if focus else "1px solid var(--in)"
    f = MONO + ";font-size:13px" if mono else "font-size:14px"
    h = '<div style="font-size:12px;color:var(--mu);line-height:16px">%s</div>' % help_ if help_ else ""
    return ('<div style="display:flex;flex-direction:column;gap:4px;width:%s"><div style="height:36px;display:flex;align-items:center;padding:0 10px;border:%s;border-radius:8px;background:var(--sf);box-sizing:border-box;%s">%s</div>%s</div>'
            ) % (width, b, f, value, h)


def dropdown(value):
    return ('<div style="height:36px;display:flex;align-items:center;padding:0 10px;border:1px solid var(--in);border-radius:8px;font-size:14px;background:var(--sf)"><span style="flex:1">%s</span>%s</div>'
            ) % (value, ic("expand_more", 18, "color:var(--mu)"))


def primary(text, enabled=True):
    st = "background:var(--ac);color:var(--oa)" if enabled else "background:var(--db);color:var(--di)"
    return '<div style="height:40px;display:flex;align-items:center;justify-content:center;border-radius:10px;font-size:14px;font-weight:600;%s">%s</div>' % (st, text)


def footer(note, button):
    return ('<div style="margin-top:auto;padding:16px;border-top:1px solid var(--bd);display:flex;flex-direction:column;gap:10px">'
            '<div style="font-size:12px;line-height:16px;color:var(--mu)">%s</div>%s</div>') % (note, button)


def banner(text, kind="info", action=""):
    bg = {"info": "var(--as)", "warn": "var(--ws)", "error": "var(--ds)"}[kind]
    col = {"info": "var(--ac)", "warn": "var(--wn)", "error": "var(--dg)"}[kind]
    icn = {"info": "info", "warn": "warning", "error": "error"}[kind]
    a = '<span style="font-weight:600;text-decoration:underline;white-space:nowrap">%s</span>' % action if action else ""
    return ('<div style="display:flex;gap:10px;align-items:flex-start;padding:10px 14px;border-radius:10px;background:%s;font-size:13px;line-height:18px">%s<div style="flex:1">%s</div>%s</div>'
            ) % (bg, ic(icn, 18, "color:" + col), text, a)


def doc_page(inner, w=520, h=None, pad=36):
    hh = "height:%dpx;" % h if h else ""
    return ('<div style="width:%dpx;%sbackground:var(--pg);color:var(--pt);padding:%dpx;box-sizing:border-box;box-shadow:var(--sh);font-family:Georgia,serif;font-size:14px;line-height:1.55;display:flex;flex-direction:column;gap:10px">%s</div>'
            % (w, hh, pad, inner))


def dialog(title, sub, body, buttons, width=520):
    return ('<div style="position:absolute;inset:0;background:var(--sc);display:flex;align-items:center;justify-content:center">'
            '<div style="width:%dpx;background:var(--sf);border:1px solid var(--bd);border-radius:16px;box-shadow:0 24px 64px rgba(0,0,0,.25)">'
            '<div style="padding:20px 24px 4px;display:flex;flex-direction:column;gap:4px"><div style="font-size:20px;font-weight:600">%s</div><div style="font-size:13px;color:var(--mu)">%s</div></div>'
            '<div style="padding:12px 24px;display:flex;flex-direction:column;gap:10px;font-size:14px">%s</div>'
            '<div style="padding:16px 24px;border-top:1px solid var(--bd);display:flex;gap:8px;align-items:center">%s</div></div></div>'
            ) % (width, title, sub, body, buttons)


def btn(text, kind="secondary"):
    st = {"primary": "background:var(--ac);color:var(--oa)", "secondary": "border:1px solid var(--in)",
          "danger": "border:1px solid var(--dg);color:var(--dg)", "quiet": "color:var(--mu);padding:0 8px"}[kind]
    pad = "" if kind == "quiet" else "padding:0 16px;"
    return '<div style="height:38px;display:flex;align-items:center;%sborder-radius:8px;font-size:14px;font-weight:600;%s">%s</div>' % (pad, st, text)


def section_block(num, label_, note, frames):
    return ('<section id="s%d" data-screen-label="%d %s" style="padding:56px 64px;display:flex;flex-direction:column;gap:20px">'
            '<div style="display:flex;align-items:baseline;gap:16px;flex-wrap:wrap"><div style="%s;font-size:14px;background:#22211D;color:#FFFDF8;padding:3px 10px;border-radius:999px">%d</div>'
            '<h2 style="margin:0;font-size:28px;font-weight:700">%s</h2><div style="font-size:15px;color:#5F5B52;max-width:1000px">%s</div></div>'
            '<div style="display:flex;gap:48px;flex-wrap:wrap"><sc-for list="{{ themes }}" as="t" hint-placeholder-count="2">%s</sc-for></div></section>\n'
            ) % (num, num, label_, MONO, num, label_, note, frames)


# ---------------------------------------------------------------- screens
S = []

# 35 Split, more ways
rows = [("Invoice-2027-011.pdf", "pages 1–2", "Invoice no. 2027-011"), ("Invoice-2027-012.pdf", "page 3", "Invoice no. 2027-012"),
        ("Invoice-2027-013.pdf", "pages 4–7", "Invoice no. 2027-013"), ("Invoice-2027-014.pdf", "pages 8–9", "Invoice no. 2027-014"),
        ("Invoice-2027-015.pdf", "pages 10–12", "Invoice no. 2027-015")]
res = "".join(
    '<div style="display:flex;align-items:center;gap:12px;padding:10px 14px;border-top:1px solid var(--bd)">%s<div style="flex:1;min-width:0"><div style="font-size:14px;font-weight:600">%s</div><div style="font-size:12px;color:var(--mu)">starts at “%s”</div></div><div style="font-size:12px;color:var(--mu)">%s</div></div>'
    % (ic("description", 20, "color:var(--ac)"), n, m, p) for n, p, m in rows)
center = ('<div style="display:flex;flex-direction:column;gap:2px"><div style="font-size:20px;font-weight:600">Preview: 5 files</div><div style="font-size:13px;color:var(--mu)">Leaf found “Invoice no.” at the top of 5 pages. Updates as you change the options.</div></div>'
          '<div style="border:1px solid var(--bd);border-radius:12px;background:var(--sf);overflow:hidden"><div style="padding:10px 14px;font-size:13px;font-weight:600;background:var(--bg)">New files</div>' + res + '</div>'
          + banner("Page 1 of the original has the text twice. Leaf starts a new file only the first time it appears on a page.", "info"))
panel = (panel_head("call_split", "Split")
         + section(label("Where should it split?") + dropdown("Where a piece of text appears")
                   + '<div style="font-size:12px;line-height:16px;color:var(--mu)">Other ways: every few pages, odd and even pages, every single page, page ranges, bookmarks, file size.</div>')
         + section(label("Start a new file at the page that contains", "Useful for batches of invoices or letters scanned together.") + field("Invoice no.", focus=True)
                   + check("Match upper and lower case", on=False) + check("Only at the top of the page", on=True))
         + section(label("Name the files", "Type a name and pick pieces to add.") + field("Invoice-[number]", mono=True)
                   + '<div style="display:flex;flex-wrap:wrap;gap:6px">'
                   + "".join('<span style="font-size:12px;padding:3px 8px;border-radius:999px;border:1px solid var(--in)">%s</span>' % x for x in ["Original name", "Number 1, 2, 3", "Text found", "Bookmark name", "Date"])
                   + '</div><div style="font-size:12px;color:var(--mu)">Example: <span style="%s">Invoice-2027-011.pdf</span></div>' % MONO, last=True)
         + footer("Saved in a new folder next to the original. The original is not changed.", primary("Split into 5 files")))
S.append(section_block(35, "Split, more ways and file names",
    "F049 F050 F051 F052. 1 Same panel as Split on screen 07, with the remaining ways in the drop-down. 3 Pieces for the file name are plain words you tick, not codes in brackets, and the example shows the first result. 4 The preview lists the files before anything is made.",
    frame("Invoices-batch.pdf", "12 pages · 2.2 MB", "No changes", center, panel)))

# 36 Merge, more options
files = [("Rent-agreement.pdf", "4 pages · all pages"), ("Water-rules.pdf", "2 pages · all pages"), ("Plot-map.pdf", "1 page · A3, will be resized to A4")]
fl = "".join(
    '<div style="display:flex;align-items:center;gap:12px;padding:12px 14px;border-top:1px solid var(--bd)">%s%s<div style="flex:1;min-width:0"><div style="font-size:14px;font-weight:600">%s</div><div style="font-size:12px;color:var(--mu)">%s</div></div>%s</div>'
    % (ic("drag_indicator", 20, "color:var(--mu)"), ic("description", 20, "color:var(--ac)"), n, m, ic("close", 18, "color:var(--mu)")) for n, m in files)
toc_page = doc_page('<div style="font-size:22px;font-weight:700">Contents</div><div style="display:flex;justify-content:space-between"><span>Rent-agreement</span><span>2</span></div><div style="display:flex;justify-content:space-between"><span>Water-rules</span><span>6</span></div><div style="display:flex;justify-content:space-between"><span>Plot-map</span><span>8</span></div>', w=300, h=260)
center = ('<div style="display:flex;flex-direction:column;gap:2px"><div style="font-size:20px;font-weight:600">Files to merge</div><div style="font-size:13px;color:var(--mu)">Drag to change the order. The top file comes first.</div></div>'
          '<div style="border:1px solid var(--bd);border-radius:12px;background:var(--sf);overflow:hidden"><div style="height:0"></div>' + fl + '</div>'
          '<div style="display:flex;gap:24px;align-items:flex-start"><div style="display:flex;flex-direction:column;gap:6px"><div style="font-size:13px;font-weight:600">New first page: contents</div>' + toc_page + '</div>'
          '<div style="flex:1">' + banner("Plot-map.pdf is bigger than the other pages. With “Same page size” on, it is shrunk to A4 and nothing is cut off.", "warn", "See which pages") + '</div></div>')
panel = (panel_head("call_merge", "Merge")
         + section(label("Contents and bookmarks")
                   + check("Add a bookmark for each file", on=True)
                   + check("Add a contents page at the front", "Lists each file with its page number.", on=True))
         + section(label("Make the pages match")
                   + check("Same page size for all", "Smaller pages stay centred. Larger ones are shrunk to fit.", on=True)
                   + check("Put the file name in the footer", "Small grey text at the bottom of each page.", on=False))
         + section(label("Forms")
                   + check("Make form fields permanent", "Keeps what was typed but nobody can change it. Also called flattening.", on=False)
                   + check("Keep form fields that can be filled in", on=True)
                   + check("Keep page labels such as i, ii, iii", on=True), last=True)
         + footer("7 pages. The original files are not changed.", primary("Merge into one PDF")))
S.append(section_block(36, "Merge, remaining options",
    "F045 F047. 3 Each option says what it does in a line, and “flatten” is named “Make form fields permanent”, the same words the command palette uses. 4 A warning appears only when it applies to your files, and says which pages.",
    frame("Merge 3 files", "7 pages", "No changes", center, panel)))

# 37 Scan from a scanner
scan_page = doc_page('<div style="font-size:18px;font-weight:700">Water bill 2026</div><div>Account 4471 · Plot 14B</div><div style="height:90px;background:repeating-linear-gradient(135deg,#E8E4DA 0 8px,#F1EDE4 8px 16px)"></div><div>Amount due: 17.10</div>', w=430, h=560)
thumbs = "".join('<div style="width:56px;height:74px;background:var(--pg);box-shadow:var(--sh);%s"></div>' % ("outline:2px solid var(--ac);outline-offset:2px" if i == 2 else "") for i in range(3))
center = ('<div style="display:flex;justify-content:space-between;align-items:flex-end"><div style="display:flex;flex-direction:column;gap:2px"><div style="font-size:20px;font-weight:600">Page 3 just scanned</div><div style="font-size:13px;color:var(--mu)">Check it is straight and readable, then scan the next page or finish.</div></div>'
          '<div style="display:flex;gap:10px;align-items:flex-end">' + thumbs + '</div></div>'
          '<div style="flex:1;display:flex;justify-content:center;align-items:flex-start;overflow:hidden">' + scan_page + '</div>')
panel = (panel_head("document_scanner", "Scan to PDF")
         + section(label("Scanner") + dropdown("HP ScanJet Pro 2000 (USB)") + '<div style="font-size:12px;color:var(--mu)">Not listed? Check it is on and plugged in, then press Look again.</div>'
                   + '<div style="font-size:13px;font-weight:600;text-decoration:underline">Look again</div>')
         + section(label("What are you scanning?")
                   + radio("Text document", "Black and white, small file.", on=False)
                   + radio("Document with pictures", "Colour at 300 dpi. Good for most things.", on=True)
                   + radio("Photo", "Colour at 600 dpi. Large file.", on=False))
         + section(check("Scan both sides", "If your scanner can.", on=False) + check("Straighten and trim the edges", on=True)
                   + check("Make the words searchable afterwards", "Runs Scan to text when you finish.", on=True), last=True)
         + footer("3 pages so far. Nothing is saved until you press Finish.",
                  '<div style="display:flex;gap:8px"><div style="flex:1">' + btn("Scan next page") + '</div><div style="flex:1">' + primary("Finish: 3 pages") + '</div></div>'))
S.append(section_block(37, "Scan from a scanner",
    "F057 F062. 3 Presets are named for what you scan, not for dpi and colour modes. 4 The page you just scanned is large, with a strip of earlier pages. 5 Nothing is written until Finish, and you can drop a page by selecting it in the strip. Clipboard to PDF and Blank PDF are on screen 34.",
    frame("New scan", "3 pages", "3 changes", center, panel)))

# 38 Make notes permanent
page = doc_page('<div style="font-size:12px;letter-spacing:.06em">CLAUSE 5</div><div>5.1 Either party may end this agreement by giving <span style="background:var(--hl)">three months’ written notice</span>.</div><div style="border-left:3px solid var(--ac);padding-left:10px;font-family:\'Atkinson Hyperlegible Next\',sans-serif;font-size:12px;background:var(--as);color:var(--tx)">Comment: check if the notice can be sent by email.</div><div style="font-family:\'Atkinson Hyperlegible Next\',sans-serif;font-size:12px;color:var(--ac);font-weight:600">Mira Janssen · signed</div>', w=560)
center = ('<div style="flex:1;display:flex;justify-content:center;align-items:flex-start">' + page + '</div>')
panel = (panel_head("menu_book", "Read")
         + section(label("Notes in this document", "4 notes · 1 signature · 3 fields filled")) )
body = (radio("Keep them editable", "Anyone with a PDF editor can still move, change or delete your notes. Good for sharing a draft.", on=False)
        + radio("Make them permanent", "Notes, drawings and typed answers become part of the page. They can no longer be moved or deleted. Also called flattening.", on=True)
        + check("Include the form fields", "Typed answers stay visible but nobody can change them.", on=True)
        + check("Include signatures", "Drawn signatures become part of the page. Certificate signatures are never changed.", on=False)
        + '<div style="font-size:12px;color:var(--mu);line-height:16px">Leaf saves a copy: Agreement (final).pdf. The original keeps its notes.</div>')
ov = dialog("Make notes permanent?", "Garden-plot-agreement.pdf", body, btn("Cancel", "quiet") + '<div style="flex:1"></div>' + btn("Preview") + btn("Make permanent and save a copy", "primary"), width=560)
S.append(section_block(38, "Make notes and fields permanent",
    "F018. 3 “Flatten” is explained in words and found in the palette under both names. 2 Reached from Save as, from the notes list, and from the palette. 4 The result is always a copy, and the dialog says the original keeps its notes.",
    frame("Garden-plot-agreement.pdf", "12 pages · 1.4 MB", "No changes", center, panel, ov)))

# 39 Pen and shapes
page = doc_page('<div style="font-size:12px;letter-spacing:.06em">CLAUSE 3</div><div>3.2 Structures such as sheds and cold frames may be placed on the plot.</div>'
                '<svg width="440" height="150" viewBox="0 0 440 150"><rect x="30" y="20" width="170" height="100" rx="3" fill="none" stroke="#1F5C99" stroke-width="3"/><ellipse cx="320" cy="70" rx="70" ry="45" fill="none" stroke="#B4372B" stroke-width="3"/><path d="M200 70 L250 70" stroke="#22211D" stroke-width="3" marker-end="url(#a)"/><path d="M60 140 C120 110 170 150 240 128" stroke="#2F7A4A" stroke-width="5" fill="none" stroke-linecap="round"/></svg>', w=560)
swatch = "".join('<div style="width:24px;height:24px;border-radius:50%%;background:%s;border:1px solid rgba(0,0,0,.15);%s"></div>' % (c, "outline:2px solid var(--ac);outline-offset:2px" if c == "#1F5C99" else "") for c in ["#22211D", "#2F7A4A", "#1F5C99", "#B4372B", "#8A5A00", "#7A4FA0"])
shapes = "".join('<div style="flex:1;height:56px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:2px;border-radius:10px;font-size:12px;%s">%s%s</div>' % (("border:2px solid var(--ac);background:var(--as)" if n == "Rectangle" else "border:1px solid var(--in)"), ic(i, 22), n) for i, n in [("horizontal_rule", "Line"), ("arrow_right_alt", "Arrow"), ("rectangle", "Rectangle"), ("circle", "Ellipse")])
center = ('<div style="flex:1;display:flex;justify-content:center;align-items:flex-start">' + page + '</div>')
panel = (panel_head("edit_note", "Add notes")
         + section(label("Tool") + '<div style="display:flex;border:1px solid var(--in);border-radius:8px;overflow:hidden;font-size:13px;height:32px"><div style="flex:1;display:flex;align-items:center;justify-content:center;border-right:1px solid var(--bd)">Draw <span style="%s;margin-left:6px;font-size:11px;color:var(--mu)">D</span></div><div style="flex:1;display:flex;align-items:center;justify-content:center;background:var(--as);font-weight:600">Shapes <span style="%s;margin-left:6px;font-size:11px;color:var(--mu)">S</span></div></div>' % (MONO, MONO))
         + section(label("Shape") + '<div style="display:flex;gap:8px">' + shapes + '</div>' + check("Fill the shape", "Light colour inside the outline.", on=False))
         + section(label("Line thickness")
                   + '<div style="display:flex;justify-content:space-between;font-size:13px"><span>Medium</span><span style="%s">3 pt</span></div>' % MONO
                   + '<div style="position:relative;height:20px;display:flex;align-items:center"><div style="flex:1;height:4px;border-radius:2px;background:var(--bd)"></div><div style="position:absolute;left:0;width:40%;height:4px;border-radius:2px;background:var(--ac)"></div><div style="position:absolute;left:calc(40% - 9px);width:18px;height:18px;border-radius:50%;background:var(--sf);border:2px solid var(--ac);box-sizing:border-box"></div></div>'
                   + '<div style="height:%dpx;width:100%%;display:flex;align-items:center"><div style="height:3px;width:100%%;background:var(--tx);border-radius:2px"></div></div>' % 14
                   + '<div style="display:flex;justify-content:space-between;font-size:12px;color:var(--mu)"><span>Thin</span><span>Thick</span></div>')
         + section(label("Colour") + '<div style="display:flex;gap:10px">' + swatch + '</div>'
                   + '<div style="font-size:12px;color:var(--mu);line-height:16px">Hold <span style="%s">Shift</span> for a straight line or a perfect square or circle.</div>' % MONO, last=True))
S.append(section_block(39, "Draw and shapes, detail",
    "F013. 3 Shapes are labelled tiles, thickness is a slider with a live line next to it, and the Shift tip is written beside the colours. Same panel as Add notes (screen 04), showing the Shapes tab.",
    frame("Garden-plot-agreement.pdf", "12 pages · 1.4 MB", "3 changes", center, panel)))

# 40 Closing and conflicts
page = doc_page('<div style="font-size:12px;letter-spacing:.06em">CLAUSE 3</div><div>3.1 The tenant may grow fruit, vegetables and flowers for personal use.</div>', w=560)
center = '<div style="flex:1;display:flex;justify-content:center;align-items:flex-start">' + page + '</div>'
panel = panel_head("menu_book", "Read") + section("", last=True)
body1 = ('<div style="display:flex;flex-direction:column;gap:6px">'
         '<div style="display:flex;gap:8px;align-items:center">' + ic("description", 18, "color:var(--mu)") + 'Garden-plot-agreement.pdf <span style="color:var(--mu)">· 5 changes</span></div>'
         '<div style="display:flex;gap:8px;align-items:center">' + ic("description", 18, "color:var(--mu)") + 'Tax-return-2025.pdf <span style="color:var(--mu)">· 2 changes</span></div></div>'
         '<div style="font-size:12px;color:var(--mu);line-height:16px">If you leave without saving, Leaf keeps a recovery copy for 7 days.</div>')
ov = dialog("Close Leaf with 2 unsaved files?", "7 changes would be lost.", body1,
            btn("Go back", "quiet") + '<div style="flex:1"></div>' + btn("Close without saving", "danger") + btn("Review and save", "primary"), width=540)
S.append(section_block(40, "Closing with unsaved work",
    "F077 F078. 4 Names the files and counts changes, and the safe choice is the filled one. 2 “Go back” is quiet so a stray Enter never discards work. Windows title bar and caption buttons are the ones already drawn at the top of each frame.",
    frame("Garden-plot-agreement.pdf", "12 pages · 1.4 MB", "5 changes", center, panel, ov)))

# 41 File already exists / file in use
body2 = ('<div style="display:flex;gap:12px;align-items:flex-start">' + ic("warning", 22, "color:var(--wn)") + '<div style="line-height:20px">A file called <strong>Agreement (final).pdf</strong> is already in Documents.</div></div>'
         + field("Agreement (final) 2.pdf", "Leaf suggested a free name.", focus=True))
ov = dialog("That name is taken", "Garden-plot-agreement.pdf", body2,
            btn("Cancel", "quiet") + '<div style="flex:1"></div>' + btn("Replace the old file", "danger") + btn("Keep both", "primary"), width=540)
body3 = ('<div style="display:flex;gap:12px;align-items:flex-start">' + ic("error", 22, "color:var(--dg)") + '<div style="line-height:20px"><strong>Tax-return-2025.pdf</strong> is open in another program, so Leaf cannot save over it.</div></div>'
         '<div style="font-size:13px;color:var(--mu);line-height:18px">Close it there and try again, or save a copy now. Your changes are safe in Leaf.</div>')
ov2 = dialog("Could not save over the original", "Tax-return-2025.pdf", body3,
             btn("Cancel", "quiet") + '<div style="flex:1"></div>' + btn("Try again") + btn("Save as a copy", "primary"), width=540)
S.append(section_block(41, "Saving conflicts",
    "F077. Two dialogs on one screen: name already taken, and file in use by another program. 4 Each says what happened, what is safe, and offers a next step in plain words. “Replace the old file” is the only danger button.",
    frame("Garden-plot-agreement.pdf", "12 pages · 1.4 MB", "5 changes", center, panel, ov)
    + frame("Tax-return-2025.pdf", "4 pages · 0.3 MB", "2 changes", center, panel, ov2)))

HEAD = '''<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<meta name="design_doc_mode" content="canvas">
<link rel="preconnect" href="https://fonts.googleapis.com">
<link href="https://fonts.googleapis.com/css2?family=Atkinson+Hyperlegible+Next:wght@400;500;600;700&family=Atkinson+Hyperlegible+Mono:wght@400;500&display=swap" rel="stylesheet">
<link href="https://fonts.googleapis.com/css2?family=Material+Symbols+Rounded:opsz,wght,FILL,GRAD@20..24,400,0..1,0&display=block" rel="stylesheet">
<style>body{margin:0;background:#DCD7CB;font-family:'Atkinson Hyperlegible Next',system-ui,sans-serif;color:#22211D;-webkit-font-smoothing:antialiased}a{color:#2F7A4A}a:hover{color:#1F5A35}</style>
</helmet>
<div style="padding:64px 64px 0;display:flex;flex-direction:column;gap:8px;max-width:900px">
  <div style="font-family:'Atkinson Hyperlegible Mono',monospace;font-size:13px;color:#5F5B52;letter-spacing:.04em">LEAF · PART 2C · WINDOWS 1440 × 900</div>
  <h1 style="margin:0;font-size:40px;line-height:1.15;font-weight:700;letter-spacing:-.02em">Remaining screens</h1>
  <p style="margin:0;font-size:17px;line-height:1.5;color:#5F5B52;text-wrap:pretty">Screens 35 to 41, continuing <a href="Leaf Screens 2.dc.html">More screens</a>. They cover the features the earlier pages did not yet show: more ways to split and name files, the rest of the merge options, scanning from a scanner, making notes permanent, pen and shape detail, and the closing and saving dialogs. Same design language, light and dark. Feature IDs are noted. Added by Claude Code from the existing components and tokens; please review.</p>
</div>

'''
TAIL = '''</x-dc>
<script type="text/x-dc" data-dc-script>
class Component extends DCLogic {
  renderVals() {
    const light = { name: 'Light', bg: '#F7F4EC', surface: '#FFFDF8', border: '#E3DDD0', input: '#8A8478', text: '#22211D', muted: '#5F5B52', disabled: '#9C978B', disabledBg: '#ECE8DE', accent: '#2F7A4A', soft: '#E3EFDF', onAccent: '#FFFFFF', danger: '#B4372B', dangerSoft: '#F7E3E0', success: '#2A6E3F', warn: '#8A5A00', warnSoft: '#F6EBD3', canvas: '#ECE8DE', hover: '#F1EDE4', leaf: '#B5DFA5', page: '#FFFFFF', pageText: '#2B2A26', pageMuted: '#6B675E', shadow: '0 1px 2px rgba(34,33,29,.08), 0 8px 24px rgba(34,33,29,.10)', scrim: 'rgba(34,33,29,.35)', selection: '#BFE0C2', searchHl: '#F5E27A' };
    const dark = { name: 'Dark', bg: '#171814', surface: '#20221C', border: '#34372F', input: '#7A7F72', text: '#ECE9DF', muted: '#A8A496', disabled: '#6E7066', disabledBg: '#2A2C25', accent: '#7CCB8E', soft: '#26382B', onAccent: '#102414', danger: '#FF8A7A', dangerSoft: '#3A2522', success: '#9AD3A0', warn: '#E8B860', warnSoft: '#3A3020', canvas: '#121310', hover: '#2A2C25', leaf: '#DDF1D3', page: '#F4F1E8', pageText: '#2B2A26', pageMuted: '#6B675E', shadow: '0 8px 28px rgba(0,0,0,.55)', scrim: 'rgba(0,0,0,.55)', selection: '#BFE0C2', searchHl: '#F5E27A' };
    return { themes: [light, dark] };
  }
}
</script>
</body>
</html>
'''
out = HEAD + "".join(S) + TAIL
io.open(sys.argv[1], "w", encoding="utf-8").write(out)
print(len(out), "bytes,", len(S), "screens")
