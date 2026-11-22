import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

# Wheel glide and middle-button autoscroll (2026-11-22, like Chrome). Offscreen only: smoothness to the eye is the user's check.
MARK = "Scrolling by itself"
with Leaf("wheel glide and autoscroll") as L:
    L.open(L.copy("leaf-test-1-report.pdf")); L.call("wait", ms=1200)
    def pos():
        s = L.state(); return (s["scroll_row"] or 0, s["scroll_px"] or 0)
    def one_notch():
        a = pos(); L.call("scroll", x=700, y=500, dy=1); L.call("wait", ms=600); b = pos()
        return b[0] == a[0] and 80 <= b[1] - a[1] <= 120, f"{a} -> {b} (one notch should move about 100 px)"
    L.t("T-SCROLL-01", "F003", "one wheel notch moves the page about 100 px", one_notch)
    def three_add_up():
        a = pos()
        for _ in range(3): L.call("scroll", x=700, y=500, dy=1)
        L.call("wait", ms=800); b = pos()
        moved = (b[1] - a[1]) if b[0] == a[0] else None
        return moved is not None and 260 <= moved <= 340, f"{a} -> {b} (three quick notches add up to about 300 px)"
    L.t("T-SCROLL-02", "F003", "quick notches add up into one longer glide", three_add_up)
    def back_up():
        L.call("scroll", x=700, y=500, dy=-10); L.call("wait", ms=900); b = pos()
        return b == (0, 0), f"back at {b} (stops at the top, no bounce)"
    L.t("T-SCROLL-03", "F003", "scrolling up stops cleanly at the top", back_up)
    def auto():
        L.call("click", x=700, y=400, middle=True); L.call("wait", ms=200)
        shown = L.node(MARK) is not None
        a = pos(); L.call("move", x=700, y=560); L.call("wait", ms=1200); b = pos()
        down = b > a
        L.shot("t-scroll-auto")
        return shown and down, f"mark shown: {shown}; {a} -> {b}"
    L.t("T-SCROLL-04", "F003", "pressing the wheel starts autoscroll: a mark shows and the page runs down", auto, "t-scroll-auto")
    def esc_stops():
        L.key("escape"); L.call("wait", ms=200); a = pos(); L.call("wait", ms=800); b = pos()
        return L.node(MARK) is None and a == b, f"mark gone: {L.node(MARK) is None}; {a} -> {b}"
    L.t("T-SCROLL-05", "F003", "Esc stops autoscroll and the page stays put", esc_stops)
    def click_stops():
        L.call("click", x=700, y=400, middle=True); L.call("move", x=700, y=250); L.call("wait", ms=600)
        L.call("click", x=700, y=250); L.call("wait", ms=200); a = pos(); L.call("wait", ms=600); b = pos()
        return L.node(MARK) is None and a == b and L.state()["panel"] is None, f"{a} -> {b}"
    L.t("T-SCROLL-06", "F003", "a click stops autoscroll (and does nothing else)", click_stops)
    def zoom_kept():
        z = L.state()["zoom"]; L.call("scroll", x=700, y=500, dy=-1, ctrl=True); L.call("wait", ms=400); z2 = L.state()["zoom"]
        return z2 > z, f"{z} -> {z2}"
    L.t("T-SCROLL-07", "F003", "Ctrl+wheel still zooms", zoom_kept)
