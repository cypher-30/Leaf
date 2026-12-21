"""A small client for the Leaf test driver (MCP over stdio), used to run repeatable test scenarios.

Usage in a scenario:
    from leafdrive import Leaf
    with Leaf("T-F023") as L:
        path = L.copy("leaf-test-1-report.pdf")
        L.open(path)
        L.click("Add or edit links") ...
        L.check("T-F023-01", "F023", L.state()["panel"] == "Add or edit links", "panel opens", evidence=L.shot("f023-panel"))
Results go to replica/test-results.csv through the driver's record_result tool. Run: python -I tools/agent/scenarios/<file>.py
"""
import base64, json, os, subprocess, sys, time

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
LAUNCHER = os.path.join(ROOT, "app-desktop", "build", "agent", "run-agent.cmd")


class Leaf:
    def __init__(self, suite="scenario", fresh=True):
        self.suite = suite
        self.p = subprocess.Popen([LAUNCHER], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(os.path.join(os.environ.get("TEMP", "."), "leaf-agent-stderr.log"), "ab"), cwd=ROOT)
        self.n = 0
        self.passed = 0
        self.failed = []
        r = self.rpc("initialize", {"protocolVersion": "2024-11-05", "capabilities": {}, "clientInfo": {"name": "leafdrive", "version": "1"}})
        assert "result" in r, r
        self.send({"jsonrpc": "2.0", "method": "notifications/initialized"})
        if fresh:
            self.call("reset")

    def send(self, m):
        self.p.stdin.write((json.dumps(m) + "\n").encode("utf-8")); self.p.stdin.flush()

    def rpc(self, method, params=None, timeout=300):
        self.n += 1
        self.send({"jsonrpc": "2.0", "id": self.n, "method": method, "params": params or {}})
        while True:
            line = self.p.stdout.readline()
            if not line:
                raise RuntimeError("the driver ended: see %TEMP%\\leaf-agent-stderr.log")
            m = json.loads(line)
            if m.get("id") == self.n:
                return m

    def call(self, tool, /, **args):
        """Returns the tool's text as parsed JSON when possible. Raises on a tool error (a refusal or failure)."""
        r = self.rpc("tools/call", {"name": tool, "arguments": args})
        res = r.get("result") or {}
        if "error" in r:
            raise RuntimeError(r["error"])
        text = "".join(c.get("text", "") for c in res.get("content", []) if c.get("type") == "text")
        if res.get("isError"):
            raise ToolError(text)
        try:
            return json.loads(text)
        except Exception:
            return text

    def try_call(self, tool, /, **args):
        try:
            return self.call(tool, **args)
        except ToolError as e:
            return {"error": str(e)}

    # conveniences
    def copy(self, name, as_name=None):
        return self.call("scratch_copy", **({"name": name} | ({"as": as_name} if as_name else {})))

    def open(self, path):
        return self.call("open_file", path=path)

    def state(self):
        return self.call("get_state")

    def tree(self, filter=None, limit=200):
        nodes = self.call("ui_tree", **({"limit": limit} | ({"filter": filter} if filter else {})))
        # The toolbar's page box (2026-12-13) is always on screen and editable. Scenarios written before it look for "the first
        # editable box" of a panel or dialog, so it is not counted as one here; page_box.py finds it by its description instead.
        for n in nodes if isinstance(nodes, list) else []:
            if n.get("editable") and "Type a page number" in (n.get("description") or ""):
                n["editable"] = False
        return nodes

    def click(self, text, **kw):
        return self.call("click_text", text=text, **kw)

    def key(self, chord):
        return self.call("press_key", key=chord)

    def type(self, text):
        return self.call("type_text", text=text)

    def cmd(self, command):
        return self.call("run_command", command=command)

    def shot(self, name):
        r = self.call("screenshot", name=name)
        return r.replace("saved: ", "") if isinstance(r, str) else str(r)

    def node(self, text, exact=False, nth=0):
        t = text.lower(); n = 0
        for x in self.tree(limit=500):
            for v in (x["text"], x["description"]):
                if v and ((v.lower() == t) if exact else (t in v.lower())):
                    if n == nth:
                        return x
                    n += 1
                    break
        return None

    def has(self, text, exact=False):
        t = text.lower()
        for n in self.tree(limit=400):
            for s in (n["text"], n["description"]):
                if s and (s.lower() == t if exact else t in s.lower()):
                    return True
        return False

    def check(self, test, feature, ok, note, evidence=""):
        self.call("record_result", test=test, feature=feature, result="pass" if ok else "fail", note=note, evidence=evidence)
        (self.__dict__.setdefault("_p", [])).append(test)
        if ok:
            self.passed += 1
        else:
            self.failed.append((test, note))
        print(("PASS " if ok else "FAIL ") + test + "  " + note)
        return ok

    def t(self, test, feature, note, fn, shot=None):
        """Runs fn() (returns True/False, or (bool, extra text)); an exception counts as a failure with its message. Optional screenshot name as evidence."""
        extra = ""
        try:
            r = fn()
            if isinstance(r, tuple):
                r, extra = r
            ok = bool(r)
        except Exception as e:
            ok, extra = False, f"error: {e}"
        ev = ""
        try:
            if shot:
                ev = self.shot(shot)
        except Exception:
            pass
        return self.check(test, feature, ok, note + (f" [{extra}]" if extra else ""), ev)

    def bug(self, severity, feature, title, steps, expected, actual, screenshot=""):
        return self.call("log_bug", severity=severity, feature=feature, title=title, steps=steps, expected=expected, actual=actual, screenshot=screenshot)

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        try:
            self.p.stdin.close(); self.p.wait(timeout=10)
        except Exception:
            self.p.kill()
        print(f"\n{self.suite}: {self.passed} passed, {len(self.failed)} failed")
        for t, n in self.failed:
            print("  FAILED", t, n)
        if self.failed:
            sys.exit(1)


class ToolError(Exception):
    pass
