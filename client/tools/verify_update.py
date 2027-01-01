"""Verify the Android update identity of signed TeamTalk release APKs."""
import argparse
import os
from pathlib import Path
import re
import subprocess

# Public certificate fingerprint from the distributed 5.29.5 and 5.29.6 APKs.
CERT = "37dfe66aa0ac76ef538732645a6221c777597879f1968bfd3d6452be6d31c49d"
PACKAGE = "org.nekit.ttproplus"


def verify(tools, apk, previous_code):
    def output(tool, *args):
        return subprocess.check_output([tools / tool, *args, apk], text=True)

    certs = output("apksigner", "verify", "--print-certs")
    fingerprints = re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", certs, re.M)
    if fingerprints != [CERT]:
        raise SystemExit(f"{apk}: wrong signing certificate")
    metadata = output("aapt", "dump", "badging")
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", metadata, re.M)
    if not package or package[1] != PACKAGE:
        raise SystemExit(f"{apk}: unexpected package name")
    if int(package[2]) <= previous_code:
        raise SystemExit(f"{apk}: versionCode must exceed {previous_code}")
    if "application-debuggable" in metadata.splitlines():
        raise SystemExit(f"{apk}: debug build cannot be published as a release")
    output("zipalign", "-c", "-P", "16", "4")
    print(f"{apk}: verified {PACKAGE} ({package[2]})")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--previous-code", type=int, required=True)
    parser.add_argument("apks", nargs="+", type=Path)
    args = parser.parse_args()
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools" / "36.1.0"
    for apk in args.apks:
        verify(tools, apk, args.previous_code)
