"""Makes testdata/leaf-test-11-password.pdf: the report locked with the open password "leaf-open" (AES-256), for the
phone's password prompt tests. Run: python -I tools/make_password_pdf.py"""
import pathlib
from pypdf import PdfReader, PdfWriter

root = pathlib.Path(__file__).resolve().parent.parent
w = PdfWriter(clone_from=PdfReader(str(root / "testdata" / "leaf-test-1-report.pdf")))
w.encrypt(user_password="leaf-open", owner_password="leaf-owner", algorithm="AES-256")
out = root / "testdata" / "leaf-test-11-password.pdf"
with open(out, "wb") as f:
    w.write(f)
print(out, out.stat().st_size)
