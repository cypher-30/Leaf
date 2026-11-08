import os, re, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def all_nodes(L): return L.tree(limit=600)
def label(x): return (x["text"] or x["description"] or "")

with Leaf("F041 right-click, F071 names, F079 plain words, F082 offline") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.call("wait", ms=1500)
    # F041: right-click a page and a thumbnail
    L.call("click", x=700, y=500, button="right") if False else L.call("click", x=700, y=500, right=True); L.call("wait", ms=600)
    L.check("T-F041-02", "F041", L.has("Page 1 menu") or L.has("Turn this page right") and L.has("Delete this page"), "right-clicking the page opens a menu of page actions", L.shot("f041-page-menu"))
    L.key("escape"); L.call("wait", ms=400)
    L.call("click", x=110, y=290, right=True); L.call("wait", ms=600)
    items = [label(x) for x in all_nodes(L) if x["role"] in ("MenuItem", "Button") and label(x)]
    L.check("T-F041-03", "F041", any("page" in t.lower() for t in items) and L.has("Page 1 menu") or L.has("Turn"), "right-clicking a thumbnail opens a page menu", L.shot("f041-thumb-menu"))
    L.key("escape"); L.call("wait", ms=400)

    # F071: every button and icon has a name a screen reader can say
    nodes = all_nodes(L)
    unnamed = [(x["role"], x["x"], x["y"]) for x in nodes if x["role"] in ("Button", "Checkbox", "Switch", "RadioButton") and not label(x).strip()]
    L.check("T-F071-01", "F071", not unnamed, "every button in the reader has a spoken name (unnamed: %s)" % unnamed[:6], L.shot("f071-reader"))
    for cmd, what in (("batch", "Batch"), ("merge", "Merge"), ("compress", "Compress"), ("protect", "Protect")):
        L.cmd(cmd); L.call("wait", ms=800)
        un = [(x["role"], x["x"], x["y"]) for x in all_nodes(L) if x["role"] in ("Button", "Checkbox", "Switch", "RadioButton") and not label(x).strip()]
        L.check("T-F071-0" + str(2 + ["batch", "merge", "compress", "protect"].index(cmd)), "F071", not un, what + " screen: every button has a name (unnamed: %s)" % un[:6], L.shot("f071-" + cmd))
        L.click("Back", exact=True); L.call("wait", ms=600)

    # F079: plain words on Home and in the palette (no unexplained jargon)
    L.call("reset"); L.call("wait", ms=700)
    jargon = ["linearize", "linearise", "xmp", "pdf/a", "ocr", "cmyk", "flatten", "dpi", "tagged", "bates", "aes"]
    texts = " | ".join(label(x).lower() for x in all_nodes(L))
    bad = [j for j in jargon if re.search(r"\b" + re.escape(j) + r"\b", texts)]
    L.check("T-F079-02", "F079", not bad, "Home uses no bare jargon (found: %s)" % bad, L.shot("f079-home"))
    cmds = L.call("list_commands")
    titles = [c["title"] for c in cmds]
    badt = [t for t in titles if re.search(r"\b(xmp|cmyk|dpi|linearize|ocr)\b", t.lower())]
    L.check("T-F079-03", "F079", not badt, "palette titles are plain words (jargon in: %s)" % badt, "")

    # F082: nothing in the app asks for an account, a purchase or a network
    allt = " | ".join(titles).lower() + " " + texts
    words = [w for w in ("sign in", "log in", "subscribe", "upgrade", "premium", "trial", "buy now", "pro version", "create account") if w in allt]
    L.check("T-F082-02", "F082", not words, "no sign-in, upgrade or trial wording on Home or in the palette (found: %s)" % words, L.shot("f082-home"))
