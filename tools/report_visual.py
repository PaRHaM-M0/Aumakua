"""Publish only offline smoke screenshots, within per-step annotation limits."""
import base64
from pathlib import Path
import sys

mode = sys.argv[1]
assert mode in {"DARK", "LIGHT", "LIQUID_GLASS"}
prefix = sys.argv[2] if len(sys.argv) > 2 else "home"
assert prefix in {"home", "settings", "settings-fa", "batch", "downloads", "avatar", "media-actions"}
pattern = f"settings-fa-*-33-{mode}.jpg" if prefix == "settings-fa" else f"{prefix}-33-{mode}.jpg"
for image in sorted(Path("device-smoke").rglob(pattern)):
    data = base64.b64encode(image.read_bytes()).decode("ascii")
    parts = [data[i:i + 3000] for i in range(0, len(data), 3000)]
    if len(parts) > 10:
        print(f"::warning::Screenshot {image.name} exceeds annotation capacity; use artifact")
        continue
    for index, part in enumerate(parts):
        print(f"::notice title=VISUAL|{image.name}|{index}|{len(parts)}::{part}")
