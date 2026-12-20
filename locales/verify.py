import argparse
import hashlib
import json
from pathlib import Path
import re

parser = argparse.ArgumentParser()
parser.add_argument("--update", action="store_true")
args = parser.parse_args()
root = Path(__file__).resolve().parent
keys = [x.split("\t")[0] for x in (root / "strings.tsv").read_text(encoding="utf-8").splitlines()]
assert len(keys) == len(set(keys)), "Duplicate contract keys"
items = []
for file in sorted(root.glob("*.json")):
    if file.name == "manifest.json":
        continue
    raw = file.read_bytes()
    doc = json.loads(raw)
    assert re.fullmatch(r"[a-z]{2,3}(?:-[A-Z][a-z]{3})?(?:-[A-Z]{2}|-[0-9]{3})?", file.stem), file
    assert doc["schema"] == 1 and doc["locale"] == file.stem and len(raw) <= 96 * 1024, file
    assert set(doc["strings"]) == set(keys), file
    assert all(isinstance(v, str) and v.strip() and len(v) <= 500 for v in doc["strings"].values()), file
    items.append({"locale": file.stem,"bytes":len(raw),"sha256":hashlib.sha256(raw).hexdigest()})
catalogue = {"schema":1,"locales":items}
if args.update:
    (root / "manifest.json").write_text(json.dumps(catalogue, indent=2) + "\n", encoding="utf-8")
else:
    assert json.loads((root / "manifest.json").read_text(encoding="utf-8")) == catalogue, "Catalogue integrity mismatch"
print(f"{len(items)} packs × {len(keys)} strings; {sum(x['bytes'] for x in items)} bytes")
