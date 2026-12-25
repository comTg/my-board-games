"""Sign a packed game core and lay it out as the files that phones and update servers download."""

import argparse
import base64
import hashlib
import json
import re
import shutil
import subprocess
import tempfile
import textwrap
from pathlib import Path

NAME = re.compile(r"qijian-core-[0-9a-f]{12}\.json")
SPKI = 91  # Bytes of a P-256 public key.


def openssl(*args: object, data: bytes) -> bytes:
    return subprocess.run(["openssl", *map(str, args)], input=data, stdout=subprocess.PIPE, check=True).stdout


def sign(text: str, key: Path, public: str) -> str:
    """Sign, then check against the key pinned in the shell: a release nobody can verify must never go out."""
    if len(bytes.fromhex(public)) != SPKI:
        raise SystemExit("qijianCoreKey is not a P-256 public key")
    signature = openssl("dgst", "-sha256", "-sign", key, data=text.encode())
    with tempfile.TemporaryDirectory() as scratch:
        pinned, proof = Path(scratch, "key.pem"), Path(scratch, "signature")
        body = "\n".join(textwrap.wrap(base64.b64encode(bytes.fromhex(public)).decode(), 64))
        pinned.write_text(f"-----BEGIN PUBLIC KEY-----\n{body}\n-----END PUBLIC KEY-----\n", encoding="ascii")
        proof.write_bytes(signature)
        openssl("dgst", "-sha256", "-verify", pinned, "-signature", proof, data=text.encode())
    return signature.hex()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--core", type=Path, required=True, help="Directory with core.jar and core.json")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--key", type=Path, required=True, help="PEM private key")
    parser.add_argument("--public", help="Pinned key; defaults to qijianCoreKey in gradle.properties")
    parser.add_argument("--published", type=Path, help="Directory with the manifests that are out already")
    parser.add_argument("--shell", type=Path, help="Manifest of the latest APK, which has to be able to run this core")
    args = parser.parse_args()

    core = json.loads((args.core / "core.json").read_text(encoding="utf-8"))
    host, code = core["host"], core["versionCode"]
    if args.shell and json.loads(args.shell.read_text(encoding="utf-8")).get("host") != host:
        raise SystemExit("The latest APK cannot run this core because :host changed. Release an APK (v*) instead.")
    for path in args.published.iterdir() if args.published else ():
        if NAME.fullmatch(path.name):
            latest = json.loads(json.loads(path.read_text(encoding="utf-8"))["release"])["versionCode"]
            if latest >= code:
                raise SystemExit(f"qijianVersionCode must be higher than {latest}, which is published already")
    public = args.public or re.search(
        r"^qijianCoreKey=(\S+)$", (Path(__file__).resolve().parents[2] / "gradle.properties").read_text(encoding="utf-8"),
        re.MULTILINE)[1]

    jar = (args.core / "core.jar").read_bytes()
    release = json.dumps({"schema": 1, **core, "size": len(jar), "sha256": hashlib.sha256(jar).hexdigest()},
                         separators=(",", ":"))
    envelope = {"release": release, "signature": sign(release, args.key, public)}
    args.output.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(args.core / "core.jar", args.output / f"qijian-core-{code}.jar")
    (args.output / f"qijian-core-{host}.json").write_text(json.dumps(envelope, indent=2) + "\n", encoding="utf-8")
    print(f"Signed game core {core['versionName']} ({code}) for shell {host}")


if __name__ == "__main__":
    main()
