#!/usr/bin/env python3
import argparse
import json
from pathlib import Path
import re
import subprocess


def main():
    parser = argparse.ArgumentParser(description="Verify identity from the APK binary")
    parser.add_argument("apk", type=Path)
    parser.add_argument("build_tools", type=Path)
    signer_policy = parser.add_mutually_exclusive_group()
    signer_policy.add_argument("--delivery", action="store_true", help="Require the installed distribution signing certificate")
    signer_policy.add_argument("--migration", action="store_true", help="Require the separately authorized migration signing certificate; not an in-place update")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    contract = json.loads((root / "docs/R9_APK_VERSION.json").read_text())
    try:
        badging = subprocess.check_output([args.build_tools / "aapt", "dump", "badging", args.apk], text=True)
        package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, re.MULTILINE)
        if package is None:
            raise ValueError("Missing APK package metadata")
        name, code = package.group(1), int(package.group(2))
        if name != contract["packageName"] or code != contract["expectedVersionCode"]:
            raise ValueError(f"Unexpected package/version {name} {code}")
        properties = dict(line.split("=", 1) for line in (root / "gradle.properties").read_text(encoding="utf-8").splitlines()
                          if line.startswith(("netevolveRound=", "netevolveAlgorithm=")))
        expected_name = f"R{int(properties['netevolveRound'])}.{code} • N.A.E. {int(properties['netevolveAlgorithm'])}"
        version_name = package.group(3)
        if version_name != expected_name:
            raise ValueError(f"Unexpected APK versionName {version_name!r}; expected {expected_name!r}")
        if code <= contract["previousDistributedVersionCode"]:
            raise ValueError("APK versionCode must exceed the last distributed build")
        signature = subprocess.check_output([args.build_tools / "apksigner", "verify", "--print-certs", args.apk], text=True)
        signers = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$", signature, re.MULTILINE)
        if not signers or args.delivery and signers != [contract["distributedSignerSha256"]]:
            raise ValueError("APK signer is incompatible with the installed distribution")
        if args.migration:
            expected = contract.get("pendingMigrationSignerSha256")
            if not expected or signers != [expected]:
                raise ValueError("APK signer does not match the authorized migration certificate")
    except (ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"APK verification failed: {error}\n")
    print(json.dumps({"packageName": name, "versionCode": code, "versionName": version_name, "signersSha256": signers,
                      "distributionSignerChecked": args.delivery,
                      "migrationSignerChecked": args.migration}))


if __name__ == "__main__":
    main()
