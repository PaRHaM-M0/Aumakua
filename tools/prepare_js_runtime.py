#!/usr/bin/env python3
"""Build pinned QuickJS-NG for Android; executable lives in extracted APK native libs.
Only build outputs contain upstream source/binaries. No runtime downloads or plugins.
"""
import hashlib
import io
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
REVISION = 'd7215b0ad3fc2c562e8317fd9bca058fd4863804'  # QuickJS-NG v0.18.0, MIT
SHA256 = 'a49defe70cbcae9226d9fac025af116e87ebae2440dcff1ca3c80b79e1cdef0b'


def main():
    sdk = Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or '/usr/local/lib/android/sdk')
    ndk = Path(os.environ.get('ANDROID_NDK_HOME') or os.environ.get('ANDROID_NDK_LATEST_HOME') or sdk / 'ndk/27.2.12479018')
    if not (ndk / 'build/cmake/android.toolchain.cmake').is_file():
        raise RuntimeError('Android NDK not installed; set ANDROID_NDK_HOME')
    destination = ROOT / 'app/build/generated/jsRuntime'
    source = destination / 'source'
    if not (source / 'CMakeLists.txt').is_file():
        url = f'https://codeload.github.com/quickjs-ng/quickjs/tar.gz/{REVISION}'
        with urllib.request.urlopen(url, timeout=90) as response:
            data = response.read(8_000_001)
        if hashlib.sha256(data).hexdigest() != SHA256:
            raise RuntimeError('QuickJS source integrity mismatch')
        source.mkdir(parents=True, exist_ok=True)
        with tarfile.open(fileobj=io.BytesIO(data), mode='r:gz') as archive:
            for member in archive.getmembers():
                relative = Path(*Path(member.name).parts[1:])
                if not relative.parts:
                    continue
                if relative.is_absolute() or '..' in relative.parts or member.issym() or member.islnk():
                    raise RuntimeError('Unsafe source member')
                target = source / relative
                if member.isdir():
                    target.mkdir(parents=True, exist_ok=True)
                elif member.isfile():
                    target.parent.mkdir(parents=True, exist_ok=True)
                    target.write_bytes(archive.extractfile(member).read())
    for abi in ('arm64-v8a', 'x86_64'):
        build = destination / f'build-{abi}'
        subprocess.run(['cmake', '-S', str(source), '-B', str(build),
                        f'-DCMAKE_TOOLCHAIN_FILE={ndk}/build/cmake/android.toolchain.cmake',
                        f'-DANDROID_ABI={abi}', '-DANDROID_PLATFORM=android-29',
                        '-DCMAKE_BUILD_TYPE=Release', '-DQJS_BUILD_EXAMPLES=OFF',
                        '-DQJS_ENABLE_INSTALL=OFF', '-DCMAKE_POSITION_INDEPENDENT_CODE=ON',
                        '-DCMAKE_EXE_LINKER_FLAGS=-Wl,-z,max-page-size=16384'], check=True)
        subprocess.run(['cmake', '--build', str(build), '--target', 'qjs_exe', '-j', '2'], check=True)
        target = destination / 'jniLibs' / abi / 'libqjs.so'
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(build / 'qjs', target)
    licenses = ROOT / 'app/build/generated/mediaEngine/assets/licenses'
    licenses.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source / 'LICENSE', licenses / 'quickjs-ng-LICENSE.txt')
    print(f'Prepared Android QuickJS-NG v0.18.0 ({REVISION})')


if __name__ == '__main__':
    main()
