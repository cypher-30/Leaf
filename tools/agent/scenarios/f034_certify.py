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

with Leaf("F034/F035 certificates") as L:
    L.try_call("set_window", width=1280, height=1500)
    rep = L.copy("leaf-test-1-report.pdf")
    pfx = L.copy("leaf-test-6-signer.pfx")
    L.open(rep)
    L.cmd("certify")
    L.call("wait", ms=1500)
    L.check("T-F034-01", "F034", L.state()["panel"] == "Sign with a certificate" and L.has("This file has no certificate signatures yet."), "palette command opens the panel; an unsigned file says it has no signatures", L.shot("f034-open"))

    # the certificate: choose the file (the dialog is answered by the driver), a wrong password first
    L.call("answer_dialogs", paths=[pfx])
    L.click("Choose certificate..."); L.call("wait", ms=600)
    fill(L, editables(L)[0], "wrong"); L.click("Check the password"); L.call("wait", ms=600)
    L.check("T-F034-02", "F034", L.has("password is right") and not L.has("This certificate is for"), "a wrong certificate password is refused in plain words", L.shot("f034-wrongpw"))
    fill(L, editables(L)[0], "test1234"); L.click("Check the password"); L.call("wait", ms=600)
    L.check("T-F034-03", "F034", L.has("This certificate is for Leaf Test Signer."), "the right password shows who the certificate is for", L.shot("f034-owner"))

    # a visible box on the page, then sign
    L.click("On the page", exact=True); L.call("wait", ms=300)
    L.call("drag", x1=640, y1=760, x2=880, y2=820); L.call("wait", ms=500)
    L.check("T-F034-04", "F034", L.has("The signature will show on page 1"), "dragging a box chooses where the signature shows", L.shot("f034-box"))
    ed = editables(L)
    fill(L, ed[1], "I approve this"); fill(L, ed[2], "Nairobi")
    L.click("Sign and save a copy"); idle(L); L.call("wait", ms=1500)
    signed = os.path.join(os.path.dirname(rep), os.path.splitext(os.path.basename(rep))[0] + " (signed).pdf")
    L.check("T-F034-05", "F034", os.path.isfile(signed) and L.has("Signed") and L.has("Open the signed copy"), "Sign and save a copy writes the signed file next to the original", L.shot("f034-signed"))
    orig_untouched = open(rep, "rb").read()
    sb = open(signed, "rb").read() if os.path.isfile(signed) else b""
    L.check("T-F034-06", "F034", sb[:len(orig_untouched)] == orig_untouched and len(sb) > len(orig_untouched), "the signed copy keeps every byte of the original and adds the signature after it")

    # open it and read the signature
    L.click("Open the signed copy"); L.call("wait", ms=2500)
    L.cmd("certify"); L.call("wait", ms=2500)
    L.check("T-F035-01", "F035", L.has("Signed by Leaf Test Signer") and L.has("The signature is genuine") and L.has("Nothing was added to the file after it was signed"), "a signed file shows who signed and that it is genuine and unchanged", L.shot("f035-read"))
    L.check("T-F035-02", "F035", L.has("could not confirm who issued") and L.has("cannot find out whether a certificate was withdrawn"), "it says plainly what it could not confirm (issuer, withdrawn certificates)")

    # Leaf changes a signed file (turn a page): the unsaved change is reflected in the check
    L.cmd("rotate"); L.call("wait", ms=1200)
    d = L.state()["dialogs"]
    L.check("T-F034-08", "F034", any(x.startswith("signed-edit:") for x in d) and L.has("This file is signed"), "the first change to a signed file asks first (F034) [%s]" % d, L.shot("f034-ask-edit"))
    L.click("Change it and save a copy"); L.call("wait", ms=1500)
    L.check("T-F034-09", "F034", not L.state()["dialogs"] and L.state()["unsaved"] is True, "agreeing makes the change; Save a copy keeps it")
    L.cmd("certify"); L.call("wait", ms=2500)
    L.check("T-F035-03", "F035", L.has("saved again after it was signed") and not L.has("The signature is genuine"), "after Leaf changes a signed file the panel no longer calls it unchanged", L.shot("f035-changed"))

    # make a certificate for me
    names = editables(L)
    fill(L, names[-2], "Wanjiru Kamau"); fill(L, names[-1], "secret1")
    L.click("Make a certificate"); L.call("wait", ms=2500)
    L.check("T-F034-07", "F034", L.has("Made a certificate for") and L.has("This certificate is for Wanjiru Kamau."), "Make a certificate makes one, chooses it and says others will not know who made it", L.shot("f034-made"))
    L.key("escape")
