"""Verify APK signing and publish a public identity record (never keystore data)."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys


def certificate_digest(output):
    match = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})", output)
    if not match:
        raise ValueError("APK signing certificate SHA-256 was not reported")
    return match.group(1).lower()


def main():
    apk = Path(sys.argv[1])
    props = dict(line.split("=", 1) for line in Path("gradle.properties").read_text().splitlines()
                 if "=" in line and not line.startswith("#"))
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    # Use the stable build tools matching compileSdk, not a lexically newer preview.
    signer = sdk / "build-tools/35.0.0/apksigner"
    if not signer.is_file():
        stable = sorted(p for p in sdk.glob("build-tools/*/apksigner") if re.fullmatch(r"\d+\.\d+\.\d+", p.parent.name))
        if not stable:
            raise RuntimeError("Stable Android apksigner is unavailable")
        signer = stable[-1]
    result = subprocess.run([str(signer), "verify", "--print-certs", str(apk)], text=True,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if result.returncode:
        raise RuntimeError("APK signature verification failed: " + result.stdout[-2500:])
    manifest = subprocess.check_output([str(signer.parent / "aapt"), "dump", "badging", str(apk)], text=True)
    package = re.search(r"package: name='([^']+)' versionCode='([0-9]+)'", manifest)
    if not package or int(package.group(2)) != int(props["VERSION_CODE"]):
        raise ValueError("Packaged application identity/version does not match source")
    if package.group(1) not in {"com.aumakua.app.debug", "com.aumakua.app.trial.a" + props["VERSION_CODE"]}:
        raise ValueError("Unexpected test APK application id")
    info = {"application_id": package.group(1), "version_name": props["VERSION_NAME"] + "-debug", "version_code": int(props["VERSION_CODE"]),
            "commit": os.environ["GITHUB_SHA"], "abis": ["arm64-v8a"], "bytes": apk.stat().st_size,
            "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(), "signer_sha256": certificate_digest(result.stdout)}
    apk.with_name("app-debug-info.json").write_text(json.dumps(info, indent=2) + "\n")
    print("::notice title=APK identity::" + json.dumps(info))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        message = str(error).replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        print("::error title=APK identity verification::" + message)
        raise
