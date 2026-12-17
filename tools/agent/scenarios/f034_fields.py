"""F034 empty signature boxes: make one with Build a form, see it in Fill in form, click it, sign into it."""
import os, sys, time
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
from leafdrive import Leaf

def idle(L, secs=90):
    end = time.time() + secs
    while time.time() < end:
        if L.state()["busy"] is None:
            return True
        L.call("wait", ms=400)
    return False

def editables(L):
    """Editable boxes inside the right-hand panel, top to bottom."""
    return sorted([n for n in L.tree(limit=400) if n["editable"] and n["x"] > 940], key=lambda n: n["y"])

def fill(L, node, text):
    L.call("click", x=node["x"], y=node["y"]); L.key("ctrl+a"); L.type(text)

with Leaf("F034 empty signature boxes") as L:
    L.try_call("set_window", width=1280, height=1700)
    rep = L.copy("leaf-test-1-report.pdf")
    pfx = L.copy("leaf-test-6-signer.pfx")
    L.open(rep)
    L.cmd("formbuild"); L.call("wait", ms=800)

    # make the box: choose the kind, drag where it goes (blank part of page 1, as in f030)
    L.click("Signature box", exact=True); L.call("wait", ms=400)
    L.check("T-F034-10", "F034", L.has("signs later with a certificate") and L.has("Now drag a box on the page"), "Build a form offers a Signature box and says what it is in plain words", L.shot("f034f-kind"))
    L.call("drag", x1=330, y1=760, x2=640, y2=830); L.call("wait", ms=1500)
    L.check("T-F034-11", "F034", L.has("Added \"Signature 1\"") and L.state()["can_undo"] is True, "a dragged box makes an empty signature box, one undoable step", L.shot("f034f-added"))

    # Fill in form: not a field to type in, but it says how to sign it
    L.key("escape"); L.cmd("form"); L.call("wait", ms=1200)
    L.check("T-F034-12", "F034", L.has("box for a certificate signature") and L.has("Sign with a certificate..."), "Fill in form points to the signature box", L.shot("f034f-fill"))

    # a click on the box opens signing with it chosen
    L.call("click", x=480, y=795); L.call("wait", ms=2500)
    L.check("T-F034-13", "F034", L.state()["panel"] == "Sign with a certificate" and L.has("In a box", exact=True) and L.has("Chosen"), "clicking the box opens Sign with a certificate with the box chosen", L.shot("f034f-chosen"))

    # the certificate, then sign into the box
    L.call("answer_dialogs", paths=[pfx])
    L.click("Choose certificate..."); L.call("wait", ms=600)
    fill(L, editables(L)[0], "test1234"); L.click("Check the password"); L.call("wait", ms=600)
    L.click("Sign and save a copy"); idle(L); L.call("wait", ms=1500)
    signed = os.path.join(os.path.dirname(rep), os.path.splitext(os.path.basename(rep))[0] + " (signed).pdf")
    L.check("T-F034-14", "F034", os.path.isfile(signed) and L.has("Open the signed copy"), "signing into the box writes the signed copy", L.shot("f034f-signed"))

    # open it: the signature is genuine and the box now holds it (no new box)
    L.click("Open the signed copy"); L.call("wait", ms=2500)
    L.cmd("certify"); L.call("wait", ms=2500)
    L.check("T-F034-15", "F034", L.has("Signed by Leaf Test Signer") and L.has("The signature is genuine") and not L.has("In a box", exact=True),
            "the signed copy checks out and has no empty box left to sign", L.shot("f034f-read"))
    L.key("escape")
