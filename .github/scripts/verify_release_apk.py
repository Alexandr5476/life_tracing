"""Verify one local release APK against the repository's public identity policy."""

import argparse
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile


SCRIPTS = Path(__file__).resolve().parent
POLICY = SCRIPTS / "release_identity.json"
TARGET_SDK = SCRIPTS.parents[1] / "gradle/android-target-sdk.txt"
BUILD_TOOLS_VERSION = "36.0.0"
COMMAND_LINE_TOOLS_VERSION = "21.0"
FINGERPRINT = re.compile(r"(?:[0-9a-fA-F]{64}|[0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){31})")


class VerificationError(Exception):
    pass


def normalize_fingerprint(value):
    if not isinstance(value, str) or not FINGERPRINT.fullmatch(value):
        raise VerificationError("Expected one complete SHA-256 certificate fingerprint")
    return value.replace(":", "").upper()


@dataclass(frozen=True)
class ReleaseIdentity:
    application_id: str
    application_label: str
    signer_sha256: str


def unique_keys(pairs):
    fields = dict(pairs)
    if len(fields) != len(pairs):
        raise VerificationError("Duplicate fields in release identity policy")
    return fields


def production_identity():
    fields = json.loads(POLICY.read_text(encoding="utf-8"), object_pairs_hook=unique_keys)
    if (
        not isinstance(fields, dict)
        or fields.keys() != {"applicationId", "applicationLabel", "signerCertificateSha256"}
        or not all(isinstance(value, str) and value for value in fields.values())
    ):
        raise VerificationError("Invalid release identity policy")
    return ReleaseIdentity(
        fields["applicationId"], fields["applicationLabel"],
        normalize_fingerprint(fields["signerCertificateSha256"]),
    )


def android_sdk():
    root = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not root:
        raise VerificationError("Set ANDROID_HOME to the trusted Android SDK")
    return Path(root).resolve(strict=True)


def reviewed_target_sdk():
    value = TARGET_SDK.read_text(encoding="utf-8").strip()
    if not re.fullmatch(r"[1-9][0-9]{0,9}", value) or int(value) > 2**31 - 1:
        raise VerificationError("Invalid reviewed Android target SDK")
    return int(value)


def java_executable():
    name = "java.exe" if os.name == "nt" else "java"
    java_home = os.environ.get("JAVA_HOME")
    return Path(java_home) / "bin" / name if java_home else name


def inspect_apk(snapshot, identity, version_name, version_code, target_sdk):
    sdk = android_sdk()
    apksig = sdk / "build-tools" / BUILD_TOOLS_VERSION / "lib" / "apksigner.jar"
    command_line_tools = sdk / "cmdline-tools"
    analyzer_path = Path("lib") / "apkanalyzer-classpath.jar"
    analyzer = command_line_tools / COMMAND_LINE_TOOLS_VERSION / analyzer_path
    if not analyzer.is_file():
        latest = command_line_tools / "latest"
        properties = latest / "source.properties"
        if properties.is_file() and f"Pkg.Revision={COMMAND_LINE_TOOLS_VERSION}" in (
            properties.read_text(encoding="utf-8").splitlines()
        ):
            analyzer = latest / analyzer_path
    for jar in (apksig, analyzer):
        if not jar.is_file():
            raise VerificationError(f"Required Android SDK library is missing: {jar}")
    # Pass host execution settings without allowing inherited JVM options to alter inspection.
    host_environment = {
        name: os.environ[name]
        for name in ("PATH", "SYSTEMROOT", "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL", "LC_CTYPE")
        if name in os.environ
    }
    result = subprocess.run(
        [java_executable(), "--class-path", os.pathsep.join(map(str, (apksig, analyzer))),
         SCRIPTS / "InspectReleaseApk.java", snapshot, identity.application_id,
         identity.application_label, version_name, str(version_code), str(target_sdk)],
        env=host_environment, capture_output=True, encoding="utf-8", errors="replace", timeout=120,
    )
    if result.returncode != 0:
        detail = result.stderr.strip()[-1200:]
        raise VerificationError(f"Android APK inspection failed (exit {result.returncode}): {detail}")
    if result.stderr:
        raise VerificationError("Android APK inspection returned unexpected diagnostics")
    return normalize_fingerprint(result.stdout.removesuffix("\n"))


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def verify_apk(candidate, identity, version_name, version_code):
    """Testable admission boundary. The CLI always supplies the repository policy."""
    expected_signer = normalize_fingerprint(identity.signer_sha256)
    if not version_name or len(version_name) > 256 or not version_name.isprintable():
        raise VerificationError("Expected versionName must be a nonempty printable string")
    if type(version_code) is not int or not 1 <= version_code <= 2**31 - 1:
        raise VerificationError("Expected versionCode must be a positive 32-bit integer")
    target_sdk = reviewed_target_sdk()
    candidate = candidate.resolve(strict=True)
    if candidate.suffix.lower() != ".apk" or not candidate.is_file():
        raise VerificationError("Select exactly one regular .apk file")

    # Signature checks, metadata checks and hashing all use the same private copy.
    # The result names the selected file only if it still matches those verified bytes.
    with tempfile.TemporaryDirectory(prefix="lifetracing-apk-") as temporary:
        snapshot = Path(temporary) / "candidate.apk"
        shutil.copyfile(candidate, snapshot)
        digest = sha256(snapshot)
        signer = inspect_apk(snapshot, identity, version_name, version_code, target_sdk)
        if signer != expected_signer:
            raise VerificationError("APK signer does not match the release identity policy")
        if sha256(candidate) != digest:
            raise VerificationError("Candidate changed during verification")

    return {
        "verified": True,
        "path": str(candidate),
        "sha256": digest,
        "applicationId": identity.application_id,
        "applicationLabel": identity.application_label,
        "versionName": version_name,
        "versionCode": version_code,
        "signerCertificateSha256": signer,
        "debuggable": False,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("apk", type=Path, help="one existing APK file")
    parser.add_argument("--version-name", required=True, help="versionName from trusted release configuration")
    parser.add_argument("--version-code", required=True, type=int, help="versionCode from trusted release configuration")
    args = parser.parse_args(argv)
    try:
        evidence = verify_apk(args.apk, production_identity(), args.version_name, args.version_code)
    except (VerificationError, OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        print(f"APK verification failed: {error}", file=sys.stderr)
        return 1
    print(json.dumps(evidence, separators=(",", ":")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
