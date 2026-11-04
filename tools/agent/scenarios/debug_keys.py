import json, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def brief(L):
    s = L.state()
    return {k: s[k] for k in ("panel", "can_undo", "unsaved", "revision", "palette_open", "message")}

with Leaf("debug keys") as L:
    L.open(L.copy("leaf-test-1-report.pdf"))
    L.cmd("links"); L.call("go_to_page", page=3)
    L.click("www.example.org or name@example.org"); L.type("www.example.org/x")
    L.call("drag", x1=420, y1=330, x2=700, y2=352)
    print("after make:", brief(L))
    L.key("ctrl+z"); print("after ctrl+z (focus in field?):", brief(L))
    L.key("escape"); print("after esc:", brief(L))
    # click the page to move focus away from the text box, then try again
    L.call("click", x=600, y=600)
    L.key("ctrl+z"); print("after click on page + ctrl+z:", brief(L))
    L.key("escape"); print("after esc:", brief(L))
    print([ (n["text"] or n["description"])[:30] for n in L.tree() if n["focused"]])
