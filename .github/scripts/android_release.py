"""Check the tag/APK against Gradle's version and write the Android update manifest."""

import argparse
import hashlib
import json
import re
from pathlib import Path

VERSION = re.compile(r"(0|[1-9][0-9]{0,8})(\.(0|[1-9][0-9]{0,8})){2}")
PACKAGE = "org.boardgames.prototype"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--output", type=Path, help="Directory with badging.txt and the signed APK")
    parser.add_argument("--previous", type=Path, help="Manifest of the last stable release")
    parser.add_argument("--core", type=Path, help="core.json of the game core inside the APK")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    properties = dict(re.findall(r"^(qijianVersion(?:Code|Name))=(\S+)$",
                                (root / "gradle.properties").read_text(encoding="utf-8"), re.MULTILINE))
    name = properties["qijianVersionName"]
    code = int(properties["qijianVersionCode"])
    if not VERSION.fullmatch(name) or args.tag not in (f"v{name}", f"core-v{name}") or not 1 <= code <= 2_100_000_000:
        raise SystemExit("Release tag and version must match qijianVersionName/Code in gradle.properties")
    if args.output is None:
        return
    if args.previous:
        previous_code = json.loads(args.previous.read_text(encoding="utf-8"))["versionCode"]
        if type(previous_code) is not int or not 1 <= previous_code < code:
            raise SystemExit("qijianVersionCode must be higher than the latest release")
    badging = (args.output / "badging.txt").read_text(encoding="utf-8")
    package = re.match(r"package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging)
    if package is None or package.groups() != (PACKAGE, str(code), name):
        raise SystemExit("APK package or version does not match the release")
    abis = re.search(r"^native-code:(.+)$", badging, re.MULTILINE)
    if abis is None or set(re.findall(r"'([^']+)'", abis[1])) != {"arm64-v8a", "x86_64"}:
        raise SystemExit("Expected a universal arm64-v8a and x86_64 APK")
    apk = args.output / "qijian-release.apk"
    size = apk.stat().st_size
    if not 1 <= size <= 256 * 1024 * 1024:
        raise SystemExit("Release APK exceeds the updater's size limit")
    with apk.open("rb") as stream:
        sha256 = hashlib.file_digest(stream, "sha256").hexdigest()
    manifest = {"schema": 1, "tag": args.tag, "versionCode": code, "size": size, "sha256": sha256}
    if args.core:
        # Lets a later core-only release check that installed shells can run it.
        manifest["host"] = json.loads(args.core.read_text(encoding="utf-8"))["host"]
    (args.output / "qijian-update.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
