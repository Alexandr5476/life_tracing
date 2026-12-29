import base64
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import release_candidate as candidate
import signing_readiness as readiness
import verify_release_apk as verifier


PRODUCTION_PACKAGE = "com.alexandr5476.lifetracing"
FIRST_VERSION_NAME = "0.1.0"
FIRST_VERSION_CODE = 1
TARGET_SDK = verifier.reviewed_target_sdk()
APP_LABEL = "LifeTracing"
APPLICATION_CLASS = PRODUCTION_PACKAGE + ".LifeTracingApplication"
LAUNCHER_CLASS = PRODUCTION_PACKAGE + ".MainActivity"
DEADLINE_CLASS = PRODUCTION_PACKAGE + ".runtime.RuntimeDeadlineReceiver"
RECOVERY_CLASS = PRODUCTION_PACKAGE + ".runtime.RuntimeRecoveryReceiver"
NOTIFICATION_CLASS = PRODUCTION_PACKAGE + ".runtime.RuntimeNotificationReceiver"
RECOVERY_ACTIONS = (
    "android.intent.action.BOOT_COMPLETED",
    "android.intent.action.TIME_SET",
    "android.intent.action.TIMEZONE_CHANGED",
    "android.intent.action.MY_PACKAGE_REPLACED",
    "android.intent.action.LOCALE_CHANGED",
    "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
)
RUNTIME_PERMISSIONS = (
    ("android.permission.SCHEDULE_EXACT_ALARM", 31),
    ("android.permission.RECEIVE_BOOT_COMPLETED", 26),
    ("android.permission.VIBRATE", 26),
    ("android.permission.POST_NOTIFICATIONS", 33),
)
MAIN = '<action android:name="android.intent.action.MAIN" />'
LAUNCHER = '<category android:name="android.intent.category.LAUNCHER" />'
LAUNCH_FILTER = f"<intent-filter>{MAIN}{LAUNCHER}</intent-filter>"
PAYLOAD = b"life-tracing-synthetic-apk-payload"
LAUNCHER_ARTWORK = (
    Path(__file__).resolve().parents[2] / "app/src/main/res/drawable/ic_launcher.xml"
).read_text(encoding="utf-8")
ICON_ATTRIBUTE = 'android:icon="@drawable/ic_launcher"'
WRONG_ARTWORK = LAUNCHER_ARTWORK.replace("#14543B", "#AA0000")


def recovery_filter(actions=RECOVERY_ACTIONS, extra=""):
    children = "".join(f'<action android:name="{action}" />' for action in actions)
    return f"<intent-filter>{children}{extra}</intent-filter>"


def runtime_receiver(name, attributes='android:exported="false"', filters=""):
    return f'<receiver android:name="{name}" {attributes}>{filters}</receiver>'


def permission_declaration(name, element="uses-permission", attributes=""):
    return f'<{element} android:name="{name}" {attributes} />'


DEADLINE_RECEIVER = runtime_receiver(".runtime.RuntimeDeadlineReceiver")
NOTIFICATION_RECEIVER = runtime_receiver(".runtime.RuntimeNotificationReceiver")
RECOVERY_RECEIVER = runtime_receiver(".runtime.RuntimeRecoveryReceiver", filters=recovery_filter())
PERMISSION_DECLARATIONS = {name: permission_declaration(name) for name, _ in RUNTIME_PERMISSIONS}


def run_tool(*command):
    result = subprocess.run(command, capture_output=True, text=True, errors="replace", timeout=120)
    if result.returncode:
        raise AssertionError(f"{Path(command[0]).name} failed: {result.stderr}")
    return result.stdout


class PolicyTests(unittest.TestCase):
    def test_production_policy_matches_approved_identity(self):
        # Check the approved value recorded in the release documentation without
        # creating another executable copy of the trust anchor.
        documentation = verifier.SCRIPTS.parents[1] / "docs/implementation/android_release_identity.md"
        approved = re.findall(r"`([0-9A-F]{64})`", documentation.read_text(encoding="utf-8"))
        self.assertEqual(len(approved), 1)
        self.assertEqual(
            verifier.production_identity(),
            verifier.ReleaseIdentity(PRODUCTION_PACKAGE, APP_LABEL, approved[0]),
        )

    def test_fingerprint_normalization_requires_exactly_32_bytes(self):
        digest = "ab01" * 16
        separated = ":".join(digest[index:index + 2] for index in range(0, len(digest), 2))
        for valid in (digest, separated, digest.upper()):
            self.assertEqual(verifier.normalize_fingerprint(valid), digest.upper())
        for invalid in ("", digest[2:], digest + "00", "x" + digest[1:], ":" + separated,
                        digest + ":", digest + "\n", digest[:32] + ":" + digest[32:]):
            with self.subTest(invalid=invalid), self.assertRaises(verifier.VerificationError):
                verifier.normalize_fingerprint(invalid)

    def test_cli_rejects_ambiguous_paths_and_policy_overrides(self):
        base = ["candidate.apk", "--version-name", FIRST_VERSION_NAME,
                "--version-code", str(FIRST_VERSION_CODE)]
        for extra in (["other.apk"], ["--signer-sha256", "AB" * 32],
                      ["--application-id", "example.test"], ["--policy", "policy.json"]):
            stdout = io.StringIO()
            with self.subTest(extra=extra), contextlib.redirect_stdout(stdout), \
                    contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as error:
                verifier.main(base + extra)
            self.assertEqual(error.exception.code, 2)
            self.assertEqual(stdout.getvalue(), "")

    def test_missing_and_unsupported_candidates_emit_no_evidence(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            (root / "directory.apk").mkdir()
            (root / "archive.aab").touch()
            for name in ("directory.apk", "archive.aab", "missing.apk", "*.apk"):
                stdout = io.StringIO()
                with self.subTest(name=name), contextlib.redirect_stdout(stdout), \
                        contextlib.redirect_stderr(io.StringIO()):
                    self.assertEqual(verifier.main([
                        str(root / name), "--version-name", FIRST_VERSION_NAME,
                        "--version-code", str(FIRST_VERSION_CODE),
                    ]), 1)
                self.assertEqual(stdout.getvalue(), "")

    def test_changed_candidate_does_not_receive_evidence(self):
        identity = verifier.ReleaseIdentity(PRODUCTION_PACKAGE, APP_LABEL, "AB" * 32)
        with tempfile.TemporaryDirectory() as temporary:
            candidate = Path(temporary) / "candidate.apk"
            candidate.write_bytes(b"initial bytes")

            def inspect(snapshot, *_):
                self.assertEqual(snapshot.read_bytes(), b"initial bytes")
                candidate.write_bytes(b"changed bytes")
                return identity.signer_sha256

            with patch.object(verifier, "inspect_apk", side_effect=inspect), \
                    self.assertRaisesRegex(verifier.VerificationError, "changed during verification"):
                verifier.verify_apk(candidate, identity, FIRST_VERSION_NAME, FIRST_VERSION_CODE)


class ToolFailureTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        build_lib = self.root / "build-tools" / verifier.BUILD_TOOLS_VERSION / "lib"
        cli_lib = self.root / "cmdline-tools" / verifier.COMMAND_LINE_TOOLS_VERSION / "lib"
        for folder, jar in ((build_lib, "apksigner.jar"), (cli_lib, "apkanalyzer-classpath.jar")):
            folder.mkdir(parents=True)
            (folder / jar).touch()
        self.enterContext(patch.object(verifier, "android_sdk", return_value=self.root))
        self.candidate = self.root / "candidate.apk"
        self.candidate.touch()
        self.approved_signer = verifier.production_identity().signer_sha256

    def assert_no_evidence(self):
        stdout = io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(io.StringIO()):
            result = verifier.main([
                str(self.candidate), "--version-name", FIRST_VERSION_NAME,
                "--version-code", str(FIRST_VERSION_CODE),
            ])
        self.assertEqual(result, 1)
        self.assertEqual(stdout.getvalue(), "")

    def test_absent_library_and_unusable_java_fail_closed(self):
        with patch.object(verifier, "java_executable", return_value=self.root / "missing-java"):
            self.assert_no_evidence()
        (self.root / "cmdline-tools" / verifier.COMMAND_LINE_TOOLS_VERSION
         / "lib/apkanalyzer-classpath.jar").unlink()
        self.assert_no_evidence()

    def test_malformed_or_ambiguous_signer_output_fails_closed(self):
        signer = self.approved_signer
        for output in ("", signer[:40], "X" * 64, f"signer={signer}",
                       f"{signer}\n{signer}\n", f"{signer}\nERROR\n", "AB" * 32):
            with self.subTest(output=output), patch.object(
                verifier.subprocess, "run",
                return_value=subprocess.CompletedProcess([], 0, output, ""),
            ):
                self.assert_no_evidence()

    def test_nonzero_inspection_status_fails_even_with_matching_fingerprint(self):
        for status, diagnostic in ((1, ""), (0, "Malformed binary manifest")):
            with self.subTest(status=status), patch.object(
                verifier.subprocess, "run", return_value=subprocess.CompletedProcess(
                    [], status, self.approved_signer + "\n", diagnostic,
                ),
            ):
                self.assert_no_evidence()


class SignedApkTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.fixtures = Path(cls.enterClassContext(tempfile.TemporaryDirectory(prefix="lifetracing-signing-test-")))
        sdk = verifier.android_sdk()
        build_tools = sdk / "build-tools" / verifier.BUILD_TOOLS_VERSION
        suffix = ".exe" if os.name == "nt" else ""
        cls.aapt2 = build_tools / ("aapt2" + suffix)
        cls.platform = sdk / "platforms/android-36/android.jar"
        cls.apksigner = [verifier.java_executable(), "-jar", build_tools / "lib/apksigner.jar"]
        java = verifier.java_executable()
        keytool = Path(java).with_name("keytool" + suffix)
        cls.primary, cls.other = (cls.fixtures / name for name in ("primary.p12", "other.p12"))
        for key in (cls.primary, cls.other):
            run_tool(keytool, "-genkeypair", "-alias", key.stem, "-keyalg", "RSA", "-keysize", "2048",
                     "-validity", "30", "-dname", f"CN={key.stem} disposable test signer",
                     "-storetype", "PKCS12", "-keystore", key, "-storepass", "fixture-password")
        cert = cls.fixtures / "primary.der"
        run_tool(keytool, "-exportcert", "-alias", cls.primary.stem, "-keystore", cls.primary,
                 "-storepass", "fixture-password", "-file", cert)
        digest = hashlib.sha256(cert.read_bytes()).hexdigest()
        if digest.upper() == verifier.production_identity().signer_sha256:
            raise AssertionError("Synthetic signer must differ from the production signer")
        cls.identity = verifier.ReleaseIdentity(PRODUCTION_PACKAGE, APP_LABEL, digest)
        components = (
            (APPLICATION_CLASS, "android.app.Application"),
            (LAUNCHER_CLASS, "android.app.Activity"),
            (DEADLINE_CLASS, "android.content.BroadcastReceiver"),
            (RECOVERY_CLASS, "android.content.BroadcastReceiver"),
            (NOTIFICATION_CLASS, "android.content.BroadcastReceiver"),
        )
        classes = []
        for qualified_name, parent in components:
            package, name = qualified_name.rsplit(".", 1)
            source = cls.fixtures / (name + ".java")
            body = ("public void onReceive(android.content.Context context, android.content.Intent intent) {}"
                    if parent == "android.content.BroadcastReceiver" else "")
            source.write_text(f"package {package}; public class {name} extends {parent} {{ {body} }}",
                              encoding="utf-8")
            classes.append(source)
        javac = Path(java).with_name("javac" + suffix)
        # The fixture has real DEX with the named components and no production behavior.
        run_tool(javac, "--release", "8", "-classpath", cls.platform, "-d", cls.fixtures, *classes)
        run_tool(java, "-cp", build_tools / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "26",
                 "--lib", cls.platform, "--output", cls.fixtures,
                 *(cls.fixtures.joinpath(*name.split(".")).with_suffix(".class")
                   for name, _ in components))
        cls.dex = cls.fixtures / "classes.dex"

    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory(dir=self.fixtures)))

    @staticmethod
    def activity(name=".MainActivity", attributes='android:exported="true"', filters=LAUNCH_FILTER):
        return f'<activity android:name="{name}" {attributes}>{filters}</activity>'

    def package(self, package=PRODUCTION_PACKAGE, version_name=FIRST_VERSION_NAME, version_code=FIRST_VERSION_CODE,
                application_extra="", manifest_extra="", child="", min_sdk=26, label=APP_LABEL,
                localized_label=APP_LABEL, label_attribute='android:label="@string/app_name"',
                application_name=".LifeTracingApplication", activities=None,
                receiver=RECOVERY_RECEIVER, deadline=DEADLINE_RECEIVER, notification=NOTIFICATION_RECEIVER,
                permissions="".join(PERMISSION_DECLARATIONS.values()), target_sdk=TARGET_SDK,
                icon_attribute=ICON_ATTRIBUTE, artwork=LAUNCHER_ARTWORK, icon_overrides=(),
                manifest_warnings=False):
        manifest = self.root / "AndroidManifest.xml"
        name = f'android:name="{application_name}"' if application_name is not None else ""
        target = "" if target_sdk is None else f'android:targetSdkVersion="{target_sdk}"'
        manifest.write_text(
            f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}" '
            f'android:versionName="{version_name}" android:versionCode="{version_code}" {manifest_extra}>'
            f'<uses-sdk android:minSdkVersion="{min_sdk}" {target} />'
            f'<application {name} {label_attribute} {icon_attribute} {application_extra}>'
            f'{self.activity() if activities is None else activities}{deadline}{receiver}{notification}</application>'
            f'{permissions}{child}</manifest>', encoding="utf-8",
        )
        resources = Path(tempfile.mkdtemp(prefix="res-", dir=self.root))
        for config, value in (("values", label), ("values-ru", localized_label)):
            folder = resources / config
            folder.mkdir(parents=True, exist_ok=True)
            (folder / "strings.xml").write_text(
                f'<resources><string name="app_name">{value}</string>'
                '<bool name="fixture_disabled">false</bool></resources>', encoding="utf-8",
            )
        for relative, content in (("drawable/ic_launcher.xml", artwork), *icon_overrides):
            source = resources / relative
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text(content, encoding="utf-8")
        compiled = self.root / "compiled.zip"
        candidate = self.root / "unsigned.apk"
        run_tool(self.aapt2, "compile", "--dir", resources, "-o", compiled)
        validation = ("--warn-manifest-validation",) if manifest_warnings else ()
        run_tool(self.aapt2, "link", *validation, "-I", self.platform, "--manifest", manifest, "-o", candidate, compiled)
        with ZipFile(candidate, "a") as package_zip:
            package_zip.writestr("assets/probe.bin", PAYLOAD)
            package_zip.write(self.dex, "classes.dex")
        return candidate

    @staticmethod
    def signer(key):
        return ["--ks", key, "--ks-pass", "pass:fixture-password"]

    def sign(self, unsigned, *options, key=None, name="signed.apk"):
        signed = self.root / name
        run_tool(*self.apksigner, "sign", *self.signer(key or self.primary), *options,
                 "--out", signed, unsigned)
        return signed

    def verify(self, apk, identity=None):
        return verifier.verify_apk(apk, identity or self.identity, FIRST_VERSION_NAME, FIRST_VERSION_CODE)

    def test_correct_signed_apk_and_exact_file_digest(self):
        apk = self.sign(self.package(
            application_name=APPLICATION_CLASS,
            activities=self.activity(LAUNCHER_CLASS, 'android:exported="true" android:label="@string/app_name"'),
            receiver=runtime_receiver(RECOVERY_CLASS, 'android:exported="false" android:enabled="true"',
                                      recovery_filter()),
        ), "--v1-signing-enabled", "true", "--v3-signing-enabled", "true")
        expected_signer = self.identity.signer_sha256.upper()
        separated = ":".join(expected_signer[index:index + 2] for index in range(0, 64, 2)).lower()
        evidence = self.verify(apk, verifier.ReleaseIdentity(PRODUCTION_PACKAGE, APP_LABEL, separated))
        self.assertEqual(evidence, {
            "verified": True, "path": str(apk.resolve()),
            "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            "applicationId": PRODUCTION_PACKAGE, "applicationLabel": APP_LABEL,
            "versionName": "0.1.0", "versionCode": 1, "debuggable": False,
            "signerCertificateSha256": expected_signer,
        })

    def test_packaged_launcher_requires_the_approved_default_drawable(self):
        for case, changes, error in (
            ("missing icon", {"icon_attribute": ""}, "application launcher icon"),
            ("framework icon", {"icon_attribute": 'android:icon="@android:drawable/ic_menu_add"'}, "launcher icon"),
            ("wrong resource name", {"icon_attribute": 'android:icon="@drawable/other"',
              "icon_overrides": (("drawable/other.xml", LAUNCHER_ARTWORK),)}, "launcher icon resource"),
            ("wrong color", {"artwork": WRONG_ARTWORK}, "approved launcher artwork"),
            ("wrong path", {"artwork": LAUNCHER_ARTWORK.replace("M34,11.5", "M35,11.5")}, "approved launcher artwork"),
            ("night override", {"icon_overrides": (("drawable-night/ic_launcher.xml", WRONG_ARTWORK),)}, "configuration"),
            ("API override", {"icon_overrides": (("drawable-v33/ic_launcher.xml", WRONG_ARTWORK),)}, "configuration"),
        ):
            with self.subTest(case=case):
                self.assert_manifest_rejected(self.sign(self.package(**changes)), error)

    def test_packaged_launcher_rejects_icon_overrides(self):
        round_icon = 'android:roundIcon="@drawable/ic_launcher"'
        for changes in (
            {"application_extra": round_icon},
            {"activities": self.activity(attributes=f'android:exported="true" {round_icon}')},
            {"activities": self.activity(attributes=f'android:exported="true" {ICON_ATTRIBUTE}')},
            {"activities": self.activity(filters=f"<intent-filter {ICON_ATTRIBUTE}>{MAIN}{LAUNCHER}</intent-filter>")},
            {"activities": self.activity(filters=f"<intent-filter {round_icon}>{MAIN}{LAUNCHER}</intent-filter>")},
        ):
            with self.subTest(changes=changes):
                self.assert_manifest_rejected(self.sign(self.package(**changes)), "launcher.*icon override")

    def test_packaged_launcher_rejects_an_unresolved_resource(self):
        unsigned = self.package()
        missing_drawable = self.root / "missing-drawable.apk"
        with ZipFile(unsigned) as original, ZipFile(missing_drawable, "w") as output:
            missing = "res/drawable/ic_launcher.xml"
            self.assertIn(missing, original.namelist())
            for entry in original.infolist():
                if entry.filename != missing:
                    output.writestr(entry, original.read(entry))
        self.assert_manifest_rejected(self.sign(missing_drawable), "Unresolved launcher icon")

    def assert_manifest_rejected(self, apk, diagnostic):
        run_tool(*self.apksigner, "verify", apk)
        stdout, stderr = io.StringIO(), io.StringIO()
        with (
            patch.object(verifier, "production_identity", return_value=self.identity),
            contextlib.redirect_stdout(stdout),
            contextlib.redirect_stderr(stderr),
        ):
            status = verifier.main([str(apk), "--version-name", FIRST_VERSION_NAME,
                                    "--version-code", str(FIRST_VERSION_CODE)])
        self.assertEqual(status, 1)
        self.assertEqual(stdout.getvalue(), "")
        self.assertRegex(stderr.getvalue(), diagnostic)

    def test_synthetic_signing_readiness_verifies_real_fixture_bytes_and_removes_them(self):
        unsigned = self.package()
        output = self.root / "release"
        version = candidate.Version(FIRST_VERSION_NAME, FIRST_VERSION_CODE)
        identity = verifier.ReleaseIdentity(
            PRODUCTION_PACKAGE, APP_LABEL, verifier.normalize_fingerprint(self.identity.signer_sha256),
        )
        signing = dict(zip(candidate.SIGNING_INPUTS, (
            base64.b64encode(self.primary.read_bytes()).decode("ascii"),
            "fixture-password", self.primary.stem, "fixture-password",
        )))
        run = subprocess.run

        def fixture_process(command, **options):
            if command[0] == "./gradlew":
                environment = options["env"]
                self.assertNotIn(candidate.SIGNING_INPUTS[0], environment)
                output.mkdir()
                return run([
                    *self.apksigner, "sign",
                    "--ks", environment["ANDROID_KEYSTORE_PATH"],
                    "--ks-pass", "pass:" + environment["ANDROID_KEYSTORE_PASSWORD"],
                    "--ks-key-alias", environment["ANDROID_KEY_ALIAS"],
                    "--key-pass", "pass:" + environment["ANDROID_KEY_PASSWORD"],
                    "--out", output / candidate.APK_NAME, unsigned,
                ], capture_output=True, timeout=120)
            if len(command) > 1 and command[1] == candidate.VERIFIER:
                evidence = verifier.verify_apk(Path(command[2]), identity, command[4], int(command[6]))
                return subprocess.CompletedProcess(command, 0, json.dumps(evidence))
            return run(command, **options)

        with (
            patch.object(candidate.subprocess, "run", side_effect=fixture_process),
            patch.object(candidate, "production_identity", return_value=identity),
        ):
            apk = candidate.build_candidate(output, self.root, signing)
            digest = verifier.sha256(apk)
            self.assertEqual(list(self.root.glob("lifetracing-signing-*")), [])
            synthetic = {"verification": "synthetic-fixture-verified"} | readiness.verify_and_clean(output, version)

        self.assertTrue(synthetic["verified"])
        self.assertEqual(synthetic["sha256"], digest)
        self.assertEqual(synthetic["verification"], "synthetic-fixture-verified")
        self.assertEqual(synthetic["signerCertificateSha256"], identity.signer_sha256)
        self.assertFalse(output.exists())
        evidence = {key: value for key, value in synthetic.items() if key != "verification"}
        with self.assertRaisesRegex(candidate.ReleaseError, "missing or inconsistent"):
            candidate.validate_evidence(evidence, str(apk), version)

    def test_reviewed_future_release_metadata_can_advance(self):
        apk = self.sign(self.package(
            version_name="0.2.0", version_code=2, label_attribute='android:label="LifeTracing"',
            application_extra='android:debuggable="false" android:testOnly="false"',
            application_name="LifeTracingApplication",
            activities=self.activity("MainActivity", filters=(
                f'<intent-filter android:label="LifeTracing">{MAIN}{LAUNCHER}</intent-filter>'
                '<intent-filter android:label="Other action">'
                '<action android:name="android.intent.action.VIEW" /></intent-filter>'
            )),
        ))
        evidence = verifier.verify_apk(apk, self.identity, "0.2.0", 2)
        self.assertEqual((evidence["versionName"], evidence["versionCode"]), ("0.2.0", 2))

    def test_signed_apk_without_production_manifest_identity_is_rejected(self):
        apk = self.sign(self.package(application_name=None, activities="", receiver="",
                                     application_extra='android:hasCode="false"'))
        with self.assertRaisesRegex(verifier.VerificationError, "Application class"):
            self.verify(apk)

    def test_rejects_invalid_production_application_and_startup_overlay(self):
        for changes, error in (
            ({"application_name": None}, "Application class"),
            ({"application_name": ".OtherApplication"}, "Application class"),
            ({"application_extra": 'android:hasCode="false"'}, "Application must have code"),
            ({"application_extra": 'android:enabled="false"'}, "Application must be enabled"),
            ({"application_extra": 'android:enabled="@bool/fixture_disabled"'}, "Invalid manifest enabled"),
        ):
            with self.subTest(changes=changes), self.assertRaisesRegex(verifier.VerificationError, error):
                self.verify(self.sign(self.package(**changes)))

    def test_rejects_invalid_production_launcher_configuration(self):
        for activities, error in (
            ("", "Missing production launcher"),
            (self.activity(".OtherActivity"), "Unexpected launcher"),
            (self.activity(attributes='android:exported="true" android:enabled="false"'), "Launcher must be enabled"),
            (self.activity(attributes='android:exported="false"'), "Launcher must be exported"),
            (self.activity(attributes='android:exported="true" android:permission="example.permission.START"'),
             "Launcher must be accessible"),
            (self.activity(filters=f"<intent-filter>{MAIN}</intent-filter>"
                                   f"<intent-filter>{LAUNCHER}</intent-filter>"), "Missing production launcher"),
            (self.activity(filters=f'<intent-filter>{MAIN}{LAUNCHER}<data android:scheme="https" />'
                                   '</intent-filter>'), "without data"),
            (self.activity() + self.activity(".OtherActivity"), "Unexpected launcher"),
            (self.activity(filters="") + f'<activity-alias android:name=".LauncherAlias" '
             'android:targetActivity=".MainActivity" android:exported="true">'
             f'{LAUNCH_FILTER}</activity-alias>', "Unexpected launcher"),
            (self.activity() + self.activity(LAUNCHER_CLASS, filters=""), "Duplicate Activity identity"),
            (self.activity(filters=LAUNCH_FILTER * 2), "Duplicate production launcher intent filter"),
            (self.activity(attributes='android:exported="true" android:label="Other"'), "launcher Activity label"),
            (self.activity(filters=f'<intent-filter android:label="Other">{MAIN}{LAUNCHER}</intent-filter>'),
             "launcher intent-filter label"),
        ):
            with self.subTest(activities=activities), self.assertRaisesRegex(verifier.VerificationError, error):
                self.verify(self.sign(self.package(activities=activities)))

    def test_required_runtime_receivers_are_unique_enabled_and_non_exported(self):
        for field, subject, name, declaration, filters in (
            ("deadline", "deadline", DEADLINE_CLASS, DEADLINE_RECEIVER, ""),
            ("receiver", "recovery", RECOVERY_CLASS, RECOVERY_RECEIVER, recovery_filter()),
            ("notification", "notification", NOTIFICATION_CLASS, NOTIFICATION_RECEIVER, ""),
        ):
            for replacement, problem in (
                ("", f"Missing production {subject} receiver"),
                (runtime_receiver(name, 'android:exported="false" android:enabled="false"', filters),
                 f"{subject} receiver must be enabled"),
                (runtime_receiver(name, 'android:exported="true"', filters), f"{subject} receiver must be non-exported"),
                (declaration + runtime_receiver(name, filters=filters), f"Duplicate production {subject} receiver"),
            ):
                with self.subTest(receiver=subject, problem=problem):
                    self.assert_manifest_rejected(self.sign(self.package(**{field: replacement})), problem)

    def test_recovery_requires_each_action_in_a_deliverable_filter(self):
        for action in RECOVERY_ACTIONS:
            other_actions = tuple(name for name in RECOVERY_ACTIONS if name != action)
            for ineffective in ("", recovery_filter((action,), '<data android:scheme="https" />')):
                with self.subTest(action=action, data_restricted=bool(ineffective)):
                    filters = recovery_filter(other_actions) + ineffective
                    self.assert_manifest_rejected(self.sign(self.package(
                        receiver=runtime_receiver(RECOVERY_CLASS, filters=filters),
                    )), re.escape(action))

    def test_recovery_action_on_a_different_receiver_does_not_count(self):
        action, *other_actions = RECOVERY_ACTIONS
        receivers = runtime_receiver(RECOVERY_CLASS, filters=recovery_filter(other_actions))
        receivers += runtime_receiver(DEADLINE_CLASS, filters=recovery_filter((action,)))
        self.assert_manifest_rejected(self.sign(self.package(deadline="", receiver=receivers)), re.escape(action))

    def test_nested_recovery_action_does_not_count(self):
        def mutate(manifest):
            attributes = [fields[0] for fields in self.binary_element_attributes(manifest)
                          if len(fields) == 1 and manifest[fields[0] + 15] == 0x03]
            # Put TIME_SET inside BOOT_COMPLETED by moving the first closing tag past the second.
            boot_end, time_end = (offset + 20 for offset in attributes[2:4])
            self.nest_following_leaf(manifest, boot_end, time_end)

        self.assert_manifest_rejected(self.mutate_manifest(mutate), "Nested elements in intent filter")

    def test_recovery_receiver_sender_permission_cannot_restrict_broadcasts(self):
        recovery = runtime_receiver(RECOVERY_CLASS,
                                    'android:exported="false" android:permission="example.permission.RECOVER"',
                                    recovery_filter())
        self.assert_manifest_rejected(self.sign(self.package(receiver=recovery)), "recovery receiver.*permission")

    def test_runtime_permissions_cover_their_supported_api_ranges(self):
        for permission, first_api in RUNTIME_PERMISSIONS:
            other_permissions = "".join(value for name, value in PERMISSION_DECLARATIONS.items() if name != permission)
            for declaration in ("", permission_declaration(permission, attributes=f'android:maxSdkVersion="{first_api}"')):
                with self.subTest(permission=permission, capped=bool(declaration)):
                    self.assert_manifest_rejected(self.sign(self.package(permissions=other_permissions + declaration)),
                                                  re.escape(permission))

    def test_permission_declaration_must_be_recognized_and_unambiguous(self):
        permission = "android.permission.POST_NOTIFICATIONS"
        other_permissions = "".join(value for name, value in PERMISSION_DECLARATIONS.items() if name != permission)
        for replacement, manifest_warnings in (
            (permission_declaration(permission, "uses-permission-sdk-33"), True),
            (PERMISSION_DECLARATIONS[permission] + permission_declaration(permission, "uses-permission-sdk-23"), False),
            (f'<uses-permission android:name="{permission}">'
             '<required-feature android:name="fixture.feature.unavailable" /></uses-permission>', False),
        ):
            with self.subTest(replacement=replacement):
                self.assert_manifest_rejected(self.sign(self.package(
                    permissions=other_permissions + replacement, manifest_warnings=manifest_warnings,
                )), re.escape(permission))

    def test_malformed_permission_sdk_attribute_is_rejected(self):
        permission = "android.permission.VIBRATE"
        permissions = "".join(PERMISSION_DECLARATIONS.values()).replace(
            PERMISSION_DECLARATIONS[permission],
            permission_declaration(permission, attributes='android:maxSdkVersion="27"'),
        )

        def mutate(manifest):
            caps = [offset for fields in self.binary_element_attributes(manifest) for offset in fields
                    if manifest[offset + 15] == 0x10 and struct.unpack_from("<I", manifest, offset + 16)[0] == 27]
            self.assertEqual(len(caps), 1)
            manifest[caps[0] + 15] = 0x12  # boolean in place of maxSdkVersion's integer

        self.assert_manifest_rejected(self.mutate_manifest(mutate, permissions=permissions), re.escape(permission))

    def test_packaged_target_sdk_must_match_reviewed_configuration(self):
        for target in (32, TARGET_SDK + 1, None, "InvalidSdk"):
            with self.subTest(target=target):
                self.assert_manifest_rejected(self.sign(self.package(target_sdk=target)), "targetSdkVersion")

    def test_reviewed_configuration_can_advance_target_sdk(self):
        next_target = TARGET_SDK + 1
        reviewed_setting = self.root / "android-target-sdk.txt"
        reviewed_setting.write_text(f"{next_target}\n", encoding="utf-8")
        apk = self.sign(self.package(target_sdk=next_target))
        with patch.object(verifier, "TARGET_SDK", reviewed_setting):
            self.assertTrue(self.verify(apk)["verified"])

    def test_applicable_recovery_filters_and_sdk_23_permissions_are_accepted(self):
        filters = "".join(recovery_filter((action,)) for action in RECOVERY_ACTIONS)
        permissions = "".join(permission_declaration(name, "uses-permission-sdk-23")
                              for name in PERMISSION_DECLARATIONS)
        apk = self.sign(self.package(
            receiver=runtime_receiver(RECOVERY_CLASS, filters=filters), permissions=permissions,
        ))
        self.assertTrue(self.verify(apk)["verified"])

    @staticmethod
    def binary_element_attributes(manifest):
        position = struct.unpack_from("<H", manifest, 2)[0]
        while position < len(manifest):
            kind, header_size, size = struct.unpack_from("<HHI", manifest, position)
            if kind == 0x0102:  # start element
                extension = position + header_size
                start, attribute_size, count = struct.unpack_from("<HHH", manifest, extension + 8)
                yield [extension + start + index * attribute_size for index in range(count)]
            position += size

    def nest_following_leaf(self, manifest, first_end, second_end):
        first_kind, _, first_size = struct.unpack_from("<HHI", manifest, first_end)
        second_kind, _, second_size = struct.unpack_from("<HHI", manifest, second_end)
        self.assertEqual((first_kind, second_kind), (0x0103, 0x0103))
        end = second_end + second_size
        manifest[first_end:end] = (manifest[first_end + first_size:end] + manifest[first_end:first_end + first_size])

    def mutate_manifest(self, mutate, **changes):
        unsigned = self.package(**changes)
        malformed = self.root / "malformed-manifest.apk"
        with ZipFile(unsigned) as original, ZipFile(malformed, "w") as output:
            manifest = bytearray(original.read("AndroidManifest.xml"))
            mutate(manifest)
            for entry in original.infolist():
                content = manifest if entry.filename == "AndroidManifest.xml" else original.read(entry)
                output.writestr(entry, content)
        apk = self.sign(malformed)
        run_tool(*self.apksigner, "verify", apk)
        return apk

    def test_rejects_conflicting_raw_launcher_action_in_signed_binary_manifest(self):
        def mutate(manifest):
            # The launcher action and category precede the runtime declarations.
            attributes = [fields[0] for fields in self.binary_element_attributes(manifest)
                          if len(fields) == 1 and manifest[fields[0] + 15] == 0x03]
            action, category = attributes[:2]
            raw_category = struct.unpack_from("<I", manifest, category + 8)[0]
            struct.pack_into("<I", manifest, action + 8, raw_category)

        apk = self.mutate_manifest(mutate)
        with self.assertRaisesRegex(verifier.VerificationError, "Conflicting raw and typed manifest identity"):
            self.verify(apk)

    def test_runtime_permission_identity_follows_typed_name_in_signed_binary_manifest(self):
        permission = "android.permission.VIBRATE"
        alternate = "example.permission.UNRELATED"
        permissions = "".join(declaration for name, declaration in PERMISSION_DECLARATIONS.items()
                              if name != permission)
        permissions += permission_declaration(permission) + permission_declaration(alternate)

        # PackageParser and ParsingPackageUtils obtain permission names through
        # TypedArray.getNonResourceString. Raw intent action names use a different path.
        for field, changed_offset in (("raw", 8), ("typed", 16)):
            with self.subTest(changed_field=field):
                def mutate(manifest):
                    required, unrelated = [fields[0] for fields in self.binary_element_attributes(manifest)
                                           if len(fields) == 1 and manifest[fields[0] + 15] == 0x03][-2:]
                    required_raw, required_typed = struct.unpack_from("<I4xI", manifest, required + 8)
                    alternate_raw, alternate_typed = struct.unpack_from("<I4xI", manifest, unrelated + 8)
                    self.assertEqual(required_raw, required_typed)
                    self.assertEqual(alternate_raw, alternate_typed)
                    self.assertNotEqual(required_typed, alternate_typed)
                    struct.pack_into("<I", manifest, required + changed_offset, alternate_typed)

                apk = self.mutate_manifest(mutate, permissions=permissions)
                declared = run_tool(self.aapt2, "dump", "permissions", apk).splitlines()
                marker = f"uses-permission: name='{permission}'"
                if field == "raw":
                    self.assertIn(marker, declared)
                    self.assertTrue(self.verify(apk)["verified"])
                else:
                    self.assertNotIn(marker, declared)
                    self.assert_manifest_rejected(apk, f"Missing production runtime permission {re.escape(permission)}")

    def test_rejects_out_of_order_launcher_attributes_in_signed_binary_manifest(self):
        def mutate(manifest):
            # The launcher is the only fixture element with name and exported=true.
            launchers = [
                fields for fields in self.binary_element_attributes(manifest)
                if len(fields) == 2 and manifest[fields[0] + 15] == 0x03
                and manifest[fields[1] + 15] == 0x12 and struct.unpack_from("<I", manifest, fields[1] + 16)[0]
            ]
            self.assertEqual(len(launchers), 1)
            name, exported = launchers[0]
            width = exported - name
            manifest[name:exported + width] = manifest[exported:exported + width] + manifest[name:exported]

        apk = self.mutate_manifest(mutate)
        with self.assertRaisesRegex(verifier.VerificationError, "Unsorted or duplicate manifest attribute"):
            self.verify(apk)

    def test_rejects_nested_markers_in_additional_launcher_binary_manifest(self):
        def mutate(manifest):
            actions_and_categories = [
                fields[0] for fields in self.binary_element_attributes(manifest)
                if len(fields) == 1 and manifest[fields[0] + 15] == 0x03
            ]
            # Move the extra activity's </action> after </category> to nest the marker.
            action_end, category_end = (offset + 20 for offset in actions_and_categories[2:4])
            self.nest_following_leaf(manifest, action_end, category_end)

        apk = self.mutate_manifest(mutate, activities=self.activity() + self.activity(".OtherActivity"))
        with self.assertRaisesRegex(verifier.VerificationError, "Nested elements in intent filter"):
            self.verify(apk)

    def test_production_cli_rejects_the_same_synthetic_artifact(self):
        apk = self.sign(self.package())
        self.assertTrue(self.verify(apk)["verified"])
        environment = dict(os.environ, RELEASE_IDENTITY_POLICY=str(self.root / "synthetic-policy.json"),
                           RELEASE_SIGNER_SHA256=self.identity.signer_sha256)
        (self.root / "synthetic-policy.json").write_text(json.dumps({
            "applicationId": PRODUCTION_PACKAGE,
            "applicationLabel": APP_LABEL,
            "signerCertificateSha256": self.identity.signer_sha256,
        }), encoding="utf-8")
        result = subprocess.run(
            [sys.executable, verifier.__file__, apk, "--version-name", FIRST_VERSION_NAME,
             "--version-code", str(FIRST_VERSION_CODE)],
            env=environment, capture_output=True, text=True, timeout=120,
        )
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")
        self.assertIn("signer does not match", result.stderr)

    def test_unsigned_tampered_and_damaged_apks(self):
        unsigned = self.package()
        apk = self.sign(unsigned)
        data = apk.read_bytes()
        self.assertEqual(data.count(PAYLOAD), 1)
        tampered = self.root / "tampered.apk"
        tampered.write_bytes(data.replace(PAYLOAD, b"x" * len(PAYLOAD)))
        damaged = self.root / "damaged.apk"
        damaged.write_bytes(data[:-64])
        for candidate in (unsigned, tampered, damaged):
            with self.subTest(candidate=candidate.name), self.assertRaises(verifier.VerificationError):
                self.verify(candidate)

    def test_unexpected_signer(self):
        apk = self.sign(self.package(), key=self.other)
        run_tool(*self.apksigner, "verify", apk)
        with self.assertRaisesRegex(verifier.VerificationError, "signer does not match"):
            self.verify(apk)

    def test_android_valid_multi_signer_apk(self):
        apk = self.sign(self.package(), "--v3-signing-enabled", "false",
                        "--next-signer", *self.signer(self.other))
        run_tool(*self.apksigner, "verify", apk)
        with self.assertRaisesRegex(verifier.VerificationError, "exactly one verified signer"):
            self.verify(apk)

    def test_android_valid_rotated_apk(self):
        lineage = self.root / "lineage"
        run_tool(*self.apksigner, "rotate", "--out", lineage,
                 "--old-signer", *self.signer(self.primary), "--new-signer", *self.signer(self.other))
        unsigned = self.package()
        for api in ("28", "33"):
            with self.subTest(rotation_api=api):
                apk = self.sign(unsigned, "--next-signer", *self.signer(self.other), "--lineage", lineage,
                                "--rotation-min-sdk-version", api)
                run_tool(*self.apksigner, "verify", apk)
                with self.assertRaisesRegex(verifier.VerificationError, "signing lineage"):
                    self.verify(apk)

    def test_apk_with_signatures_that_only_verify_after_api_26(self):
        apk = self.sign(self.package(), "--min-sdk-version", "28",
                        "--v1-signing-enabled", "false", "--v2-signing-enabled", "false")
        run_tool(*self.apksigner, "verify", "--min-sdk-version", "28", apk)
        with self.assertRaises(AssertionError):
            run_tool(*self.apksigner, "verify", "--min-sdk-version", "26", "--max-sdk-version", "27", apk)
        with self.assertRaisesRegex(verifier.VerificationError, "API 26 requires a verified v1 or v2 signature"):
            self.verify(apk)

    def test_packaged_identity_and_version_must_match(self):
        for changes, error in (
            ({"package": "example.wrong"}, "applicationId"),
            ({"package": PRODUCTION_PACKAGE + ".debug"}, "applicationId"),
            ({"package": PRODUCTION_PACKAGE + ".debug.startup"}, "applicationId"),
            ({"version_name": "0.1.1"}, "versionName"),
            ({"version_code": 2}, "versionCode"),
            ({"manifest_extra": 'android:versionCodeMajor="1"'}, "versionCode"),
            ({"min_sdk": 28}, "starting at API 26"),
        ):
            with self.subTest(changes=changes), self.assertRaisesRegex(verifier.VerificationError, error):
                self.verify(self.sign(self.package(**changes)))

    def test_packaged_debug_test_and_missing_label_declarations_are_rejected(self):
        for changes, error in (
            ({"application_extra": 'android:debuggable="true"'}, "debuggable"),
            ({"application_extra": 'android:testOnly="true"'}, "testOnly"),
            ({"child": '<instrumentation android:name="example.Probe" '
                       f'android:targetPackage="{PRODUCTION_PACKAGE}" />'}, "Instrumentation"),
            ({"label_attribute": ""}, "Missing application label"),
            ({"label": "Wrong name"}, "application label resource"),
            ({"localized_label": "LifeTracing&#10;wrong"}, "application label resource"),
        ):
            with self.subTest(changes=changes), self.assertRaisesRegex(verifier.VerificationError, error):
                self.verify(self.sign(self.package(**changes)))


if __name__ == "__main__":
    unittest.main()
