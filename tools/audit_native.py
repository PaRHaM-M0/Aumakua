#!/usr/bin/env python3
"""Inspect APK native executables AND ELF dependencies inside wrapper .zip.so payloads.
ELF alignment is necessary, not sufficient, for 16KB support. No device test is implied.
Use --require16k to enforce the public-release gate for 64-bit ABIs.
"""
import argparse
import io
import json
from pathlib import Path
import struct
import zipfile


def elf_alignment(data):
    if data[:4] != b'\x7fELF':
        return None
    endian = '<' if data[5] == 1 else '>'
    if data[4] == 2:
        phoff = struct.unpack_from(endian + 'Q', data, 32)[0]
        size, count = struct.unpack_from(endian + 'HH', data, 54)
        offset, fmt = 48, 'Q'
    else:
        phoff = struct.unpack_from(endian + 'I', data, 28)[0]
        size, count = struct.unpack_from(endian + 'HH', data, 42)
        offset, fmt = 28, 'I'
    return [struct.unpack_from(endian + fmt, data, phoff + i * size + offset)[0]
            for i in range(count) if struct.unpack_from(endian + 'I', data, phoff + i * size)[0] == 1]


def audit(path):
    results = []
    with zipfile.ZipFile(path) as apk:
        for name in apk.namelist():
            if not name.startswith('lib/') or not name.endswith('.so'):
                continue
            payload = apk.read(name)
            nested = zipfile.is_zipfile(io.BytesIO(payload))
            if nested:
                with zipfile.ZipFile(io.BytesIO(payload)) as archive:
                    for entry in archive.namelist():
                        if entry.endswith('/'):
                            continue
                        with archive.open(entry) as source:
                            aligns = elf_alignment(source.read(65536))
                        if aligns is not None:
                            results.append(dict(path=f'{name}!{entry}', load_alignments=aligns))
            else:
                aligns = elf_alignment(payload[:65536])
                if aligns is not None:
                    results.append(dict(path=name, load_alignments=aligns))
    failures = [r for r in results if any(abi in r['path'] for abi in ('/arm64-v8a/', '/x86_64/'))
                and (not r['load_alignments'] or min(r['load_alignments']) < 16384)]
    return dict(apk=Path(path).name, apk_bytes=Path(path).stat().st_size,
                elf_count=len(results), alignment_16k_failures=failures,
                scope='Static PT_LOAD alignment only; run real 16KB device tests separately.', elf=results)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('apk')
    parser.add_argument('--require16k', action='store_true')
    args = parser.parse_args()
    report = audit(args.apk)
    output = Path('app/build/reports/native-audit.json')
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(report, indent=2) + '\n')
    print(f"ELF components: {report['elf_count']}; 64-bit alignment failures: {len(report['alignment_16k_failures'])}; APK bytes: {report['apk_bytes']}")
    import os
    if os.environ.get('GITHUB_ACTIONS') == 'true':
        print(f"::notice title=Native audit::ELF={report['elf_count']}; 64-bit PT_LOAD alignment failures={len(report['alignment_16k_failures'])}; APK bytes={report['apk_bytes']}. Static only, not a 16KB device test.")
    for failure in report['alignment_16k_failures'][:20]:
        print(failure['path'], failure['load_alignments'])
    if args.require16k and report['alignment_16k_failures']:
        raise SystemExit('Release blocked: native dependencies are not all 16KB-aligned')
