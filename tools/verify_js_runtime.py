#!/usr/bin/env python3
"""Reject APKs that silently selected the old dependency runtime during JNI merge.
ELF build IDs survive AGP stripping. No binary modification/signing occurs here.
"""
import pathlib
import re
import subprocess
import sys
import tempfile
import zipfile


def build_id(path):
    result = subprocess.run(['readelf', '-n', str(path)], check=True, capture_output=True, text=True)
    match = re.search(r'Build ID: ([0-9a-f]+)', result.stdout)
    if not match:
        raise ValueError('Runtime has no ELF build ID')
    return match[1]


def verify(apk):
    with zipfile.ZipFile(apk) as archive, tempfile.TemporaryDirectory() as temp:
        names = [n for n in archive.namelist() if n.startswith('lib/') and n.endswith('/libqjs.so')]
        if not names or len(names) != len(set(names)):
            raise ValueError('Missing or repeated runtime ZIP entry')
        for name in names:
            abi = name.split('/')[1]
            expected = pathlib.Path('app/build/generated/jsRuntime/jniLibs') / abi / 'libqjs.so'
            actual = pathlib.Path(temp) / f'{abi}.so'
            actual.write_bytes(archive.read(name))
            if build_id(expected) != build_id(actual):
                raise ValueError(f'APK selected stale wrapper runtime for {abi}')
            print(f'::notice title=Fixed JavaScript runtime::{abi}: pinned QuickJS-NG build ID verified')


if __name__ == '__main__':
    verify(sys.argv[1])
