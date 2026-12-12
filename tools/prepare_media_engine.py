#!/usr/bin/env python3
"""Build a deterministic Python zipapp from hash-locked upstream wheels.
Run before Gradle. No engine/plugin auto-update or build-time credentials.
Downloaded/generated binaries stay out of Git; all inputs are in media-engine.lock.json.
"""
import hashlib
import io
import json
from pathlib import Path
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
LOCK = json.loads((ROOT / 'tools/media-engine.lock.json').read_text())
DEST = ROOT / 'app/build/generated/mediaEngine/assets/media-engine'


def build():
    entries = {'__main__.py': b'from yt_dlp import main\nmain()\n'}
    for package in LOCK['packages']:
        with urllib.request.urlopen(package['url'], timeout=90) as response:
            wheel = response.read(30_000_000)
        if hashlib.sha256(wheel).hexdigest() != package['sha256']:
            raise RuntimeError(f"Hash mismatch for {package['name']}")
        with zipfile.ZipFile(io.BytesIO(wheel)) as archive:
            for name in archive.namelist():
                if name.endswith('/'):
                    continue
                if name.startswith('/') or '..' in Path(name).parts:
                    raise RuntimeError('Unsafe wheel path')
                entries[name] = archive.read(name)
    DEST.mkdir(parents=True, exist_ok=True)
    target = DEST / 'yt-dlp.zip'
    with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, date_time=(2026, 12, 6, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    (DEST / 'sha256').write_text(digest + '\n')
    notices = DEST.parent / 'licenses'
    notices.mkdir(exist_ok=True)
    for source in [ROOT / 'LICENSE', ROOT / 'THIRD_PARTY_NOTICES.md', *(ROOT / 'licenses').glob('*.txt')]:
        (notices / source.name).write_bytes(source.read_bytes())
    print(f'Prepared pinned media engine: {digest}')


if __name__ == '__main__':
    build()
