import json, os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

with Leaf("smoke") as L:
    print("tools:", [t["name"] for t in L.rpc("tools/list")["result"]["tools"]])
    print("state0:", json.dumps(L.state())[:400])
    p = L.copy("leaf-test-1-report.pdf")
    st = L.open(p)
    print("state1:", json.dumps(st)[:500])
    print("shot:", L.shot("smoke-reader"))
    tree = L.tree(limit=40)
    for n in tree[:40]:
        print(n["i"], n["role"], repr(n["text"][:40]), repr(n["description"][:40]), n["x"], n["y"], n["clickable"])
