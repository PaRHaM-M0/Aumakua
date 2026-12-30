#!/usr/bin/env python3
"""Build a deterministic Python zipapp from hash-locked upstream wheels.
Run before Gradle. No engine/plugin auto-update or build-time credentials.
Downloaded/generated binaries stay out of Git; all inputs are in media-engine.lock.json.
"""
import hashlib
import io
import json
import tarfile
from pathlib import Path
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
LOCK = json.loads((ROOT / 'tools/media-engine.lock.json').read_text())
DEST = ROOT / 'app/build/generated/mediaEngine/assets/media-engine'
STREAMRIP_LOCK = json.loads((ROOT / 'tools/streamrip.lock.json').read_text())
DEEZER_PY_LOCK = json.loads((ROOT / 'tools/deezer-py.lock.json').read_text())



def prepare_streamrip(notices):
    """Bundle Streamrip's pinned metadata clients with a no-Deezer-download adapter."""
    package = STREAMRIP_LOCK
    with urllib.request.urlopen(package['url'], timeout=90) as response:
        source = response.read(12_000_001)
    if len(source) > 12_000_000 or hashlib.sha256(source).hexdigest() != package['sha256']:
        raise RuntimeError('Streamrip source hash mismatch')
    with tarfile.open(fileobj=io.BytesIO(source), mode='r:gz') as archive:
        members = archive.getmembers()
        roots = {member.name.split('/', 1)[0] for member in members}
        if len(roots) != 1:
            raise RuntimeError('Unexpected Streamrip source tree')
        root = next(iter(roots))
        wanted = {
            'LICENSE',
            'streamrip/client/client.py',
            'streamrip/client/soundcloud.py',
            'streamrip/client/deezer.py',
        }
        extracted = {}
        for member in members:
            relative = member.name[len(root) + 1:] if member.name.startswith(root + '/') else ''
            if relative not in wanted:
                continue
            if not member.isfile() or member.issym() or member.islnk():
                raise RuntimeError('Unsafe Streamrip archive member')
            extracted[relative] = archive.extractfile(member).read()
        if set(extracted) != wanted:
            raise RuntimeError('Streamrip metadata client sources or license missing')

    with urllib.request.urlopen(DEEZER_PY_LOCK['url'], timeout=90) as response:
        deezer_wheel = response.read(2_000_001)
    if len(deezer_wheel) > 2_000_000 or hashlib.sha256(deezer_wheel).hexdigest() != DEEZER_PY_LOCK['sha256']:
        raise RuntimeError('deezer-py wheel hash mismatch')
    with zipfile.ZipFile(io.BytesIO(deezer_wheel)) as wheel:
        deezer_files = {name: wheel.read(name) for name in wheel.namelist()
                        if name.startswith('deezer/') and name.endswith('.py')}
        expected_deezer = {'deezer/__init__.py', 'deezer/api.py', 'deezer/errors.py', 'deezer/gw.py', 'deezer/utils.py'}
        if set(deezer_files) != expected_deezer:
            raise RuntimeError('Unexpected deezer-py source tree')
        deezer_license = wheel.read('deezer_py-1.3.6.dist-info/LICENSE.txt')
    bridge = (ROOT / 'tools/streamrip_bridge.py').read_bytes()
    entries = {
        '__main__.py': bridge,
        'streamrip/__init__.py': b'"""Pinned upstream Streamrip metadata adapter bundle."""\n',
        'streamrip/client/__init__.py': b'"""Streamrip client package."""\n',
        'streamrip/client/client.py': extracted['streamrip/client/client.py'],
        'streamrip/client/soundcloud.py': extracted['streamrip/client/soundcloud.py'],
        'streamrip/client/deezer.py': extracted['streamrip/client/deezer.py'],
        **deezer_files,
    }
    target = DEST / 'streamrip.zip'
    with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, date_time=(2026, 12, 11, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)
    (DEST / 'streamrip.sha256').write_text(hashlib.sha256(target.read_bytes()).hexdigest() + '\n')
    (notices / 'streamrip-GPL-3.0.txt').write_bytes(extracted['LICENSE'])
    (notices / 'deezer-py-GPL-3.0.txt').write_bytes(deezer_license)
    (notices / 'streamrip-METADATA-SOURCE.txt').write_text(
        'Streamrip v2.2.0 SoundCloud and Deezer metadata client sources are bundled in streamrip.zip.\n'
        'Upstream: https://github.com/nathom/streamrip/tree/v2.2.0\n'
        'The Deezer adapter calls Streamrip search(track) and metadata(track ID) only; it never calls get_downloadable.\n'
        'The bundled Deezer API client is deezer-py 1.3.6; its public API shim is restricted to api.deezer.com metadata endpoints.\n'
        'See streamrip-GPL-3.0.txt and deezer-py-GPL-3.0.txt.\n',
        encoding='utf-8')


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
    prepare_streamrip(notices)


if __name__ == '__main__':
    build()
