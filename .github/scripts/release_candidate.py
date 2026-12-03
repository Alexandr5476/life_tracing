"""Build and independently verify one release candidate without publication authority."""

import argparse
import base64
import binascii
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import signal
import subprocess
import sys
import tempfile

from verify_release_apk import production_identity, sha256


APK_NAME = "app-release.apk"
RELEASE_OUTPUT = Path("app/build/outputs/apk/release")
SIGNING_INPUTS = (
    "ANDROID_KEYSTORE_BASE64", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD",
)
VERSION_NAME = re.compile(r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)")
FILE_SHA256 = re.compile(r"[0-9a-f]{64}")
VERIFIER = Path(__file__).resolve().with_name("verify_release_apk.py")


class ReleaseError(Exception):
    pass


@dataclass(frozen=True)
class Version:
    name: str
    code: int


def release_version(text):
    values = text.splitlines()
    if (
        len(values) != 2 or not VERSION_NAME.fullmatch(values[0])
        or not re.fullmatch(r"[1-9][0-9]{0,9}", values[1]) or int(values[1]) > 2**31 - 1
    ):
        raise ReleaseError("Invalid reviewed Android version metadata")
    return Version(values[0], int(values[1]))


def select_candidate(output):
    path = output.absolute() / APK_NAME
    apks = {entry for entry in output.absolute().rglob("*") if entry.suffix.lower() == ".apk"}
    if apks != {path} or not path.is_file() or path.resolve() != path:
        raise ReleaseError("Expected exactly one regular app-release.apk at the release output path")
    return path


def signing_inputs(environment):
    encoded, *credentials = (environment.get(name, "") for name in SIGNING_INPUTS)
    if not any((encoded, *credentials)):
        raise ReleaseError("Production signing configuration is unavailable")
    if not all((encoded, *credentials)):
        raise ReleaseError("Production signing configuration is incomplete")
    if not all(value.strip() for value in (encoded, *credentials)):
        raise ReleaseError("Production signing configuration is invalid")
    try:
        # Allow line-wrapped base64 while rejecting all other non-alphabet data.
        keystore_bytes = base64.b64decode(re.sub(r"[\r\n]", "", encoded), validate=True)
    except (ValueError, binascii.Error):
        raise ReleaseError("Production signing keystore encoding is invalid") from None
    return keystore_bytes, dict(zip(SIGNING_INPUTS[1:], credentials))


def build_candidate(output, temporary_root, environment):
    keystore_bytes, credentials = signing_inputs(environment)
    if output.exists() or output.is_symlink():
        raise ReleaseError("Release output directory already exists before signing")
    try:
        with tempfile.TemporaryDirectory(prefix="lifetracing-signing-", dir=temporary_root) as directory:
            private = Path(directory)
            keystore = private / "release.keystore"
            with os.fdopen(os.open(keystore, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as stream:
                stream.write(keystore_bytes)
            # The Gradle process receives only its signing contract and host settings.
            host = {
                name: environment[name]
                for name in ("PATH", "HOME", "JAVA_HOME", "ANDROID_HOME", "ANDROID_SDK_ROOT",
                             "LANG", "LC_ALL", "LC_CTYPE", "TMPDIR")
                if name in environment
            }
            command = [
                "./gradlew", ":app:assembleRelease", "--no-daemon", "--no-build-cache",
                "--no-configuration-cache", "--no-watch-fs", "--project-cache-dir", str(private / "project-cache"),
            ]
            result = subprocess.run(
                command, env=host | credentials | {
                    "ANDROID_KEYSTORE_PATH": str(keystore), "GRADLE_USER_HOME": str(private / "gradle-home"),
                }, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30 * 60, check=False,
            )
            if result.returncode:
                raise ReleaseError("Signed release build failed")
    except (OSError, subprocess.SubprocessError):
        raise ReleaseError("Signed release build could not complete or clean up temporary material") from None
    return select_candidate(output)


def validate_evidence(evidence, path, version):
    identity = production_identity()
    expected = {
        "path": path, "verified": True, "debuggable": False, "applicationId": identity.application_id,
        "applicationLabel": identity.application_label, "signerCertificateSha256": identity.signer_sha256,
        "versionName": version.name, "versionCode": version.code,
    }
    if (
        not isinstance(evidence, dict) or evidence.keys() != expected.keys() | {"sha256"}
        or any(type(evidence[key]) is not type(value) or evidence[key] != value for key, value in expected.items())
        or not isinstance(evidence["sha256"], str) or not FILE_SHA256.fullmatch(evidence["sha256"])
    ):
        raise ReleaseError("APK verification evidence is missing or inconsistent")
    return evidence["sha256"]


def verify_candidate(output, version):
    path = select_candidate(output)
    result = subprocess.run(
        [sys.executable, VERIFIER, path, "--version-name", version.name, "--version-code", str(version.code)],
        stdout=subprocess.PIPE, text=True, encoding="utf-8", timeout=150, check=False,
    )
    if result.returncode:
        raise ReleaseError("Independent APK verification failed")
    evidence = read_record(result.stdout)
    if sha256(path) != validate_evidence(evidence, str(path), version):
        raise ReleaseError("Candidate changed after independent verification")
    return evidence


def read_record(text):
    def unique_fields(pairs):
        fields = dict(pairs)
        if len(fields) != len(pairs):
            raise ReleaseError("Duplicate fields in release evidence")
        return fields

    try:
        return json.loads(text, object_pairs_hook=unique_fields)
    except (ValueError, RecursionError):
        raise ReleaseError("Malformed or missing release evidence") from None


def version_from_environment(environment):
    return release_version(environment.get("RELEASE_VERSION_NAME", "") + "\n"
                           + environment.get("RELEASE_VERSION_CODE", ""))


def interrupt_signing(signum, frame):
    raise InterruptedError("Signing interrupted")


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("operation", choices=("build", "verify"))
    args = parser.parse_args()
    try:
        if args.operation == "build":
            signal.signal(signal.SIGINT, interrupt_signing)
            signal.signal(signal.SIGTERM, interrupt_signing)
            build_candidate(RELEASE_OUTPUT, Path(os.environ["RUNNER_TEMP"]), os.environ)
        else:
            evidence = verify_candidate(RELEASE_OUTPUT, version_from_environment(os.environ))
            print(json.dumps(evidence, separators=(",", ":")))
    except (ReleaseError, OSError, RuntimeError, ValueError, subprocess.SubprocessError) as error:
        print(f"Candidate {args.operation} failed. {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
