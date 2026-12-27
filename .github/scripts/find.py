"""Mitte des ersten Elements, dessen Text mit dem Suchtext beginnt."""
import re
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)
if len(sys.argv) < 3:
    # Ohne Suchtext: kurze Übersicht für die Fehlermeldung.
    seen = [n.get("text")[:25] for n in root.iter("node") if n.get("text")]
    print(" / ".join(seen)[:600])
    sys.exit(0)
want = sys.argv[2].lower()
hits = []
for node in root.iter("node"):
    text = (node.get("text") or "").lower()
    if text.startswith(want):
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
        if x2 > x1 and y2 > y1:
            hits.append((text != want, (y1 + y2) // 2, (x1 + x2) // 2))
if hits:
    _, y, x = min(hits)  # genauer Text zuerst, dann der oberste
    print(x, y)
