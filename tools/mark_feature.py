"""Sets a features.csv row to partial with a note: python -I tools/mark_feature.py F025 "note"  (appends to an existing note)."""
import csv, io, sys
fid, note = sys.argv[1], sys.argv[2]
p = "replica/features.csv"
lines = open(p, encoding="utf-8", newline="").read().split("\n")
for i, l in enumerate(lines):
    if l.startswith(fid + ","):
        row = next(csv.reader([l])); row[6] = "partial"; row[7] = (row[7] + ". " if row[7] and not row[7].startswith("http") else "") + note
        o = io.StringIO(); csv.writer(o, lineterminator="").writerow(row); lines[i] = o.getvalue()
        open(p, "w", encoding="utf-8", newline="").write("\n".join(lines)); print("ok", fid); break
else: print("not found", fid)
