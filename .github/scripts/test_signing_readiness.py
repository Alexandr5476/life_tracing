import base64
from contextlib import chdir, redirect_stderr, redirect_stdout
import io
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import publish_release as publication
import release_candidate as candidate
import release_trust as trust
import signing_readiness as readiness
from test_release_publication import BYTES, artifact_evidence, trust_metadata


SHA = "a" * 40
RUN_ATTEMPT = "123:2"
VERSION = candidate.Version("0.1.0", 1)
REPOSITORY = {"full_name": trust.REPOSITORY, "fork": False}
ENVIRONMENT_PATH = "/environments/production-release"
POLICIES_PATH = ENVIRONMENT_PATH + "/deployment-branch-policies?per_page=100"
APPROVAL_PATH = "/actions/runs/123/approvals"
ATTEMPT_PATH = "/actions/runs/123/attempts/2"


def readiness_metadata(commit=SHA):
    metadata = trust_metadata()
    metadata[POLICIES_PATH]["total_count"] = 2
    metadata[POLICIES_PATH]["branch_policies"].append({"type": "branch", "name": "main"})
    metadata[APPROVAL_PATH][0]["comment"] = (
        f"Verify signing {RUN_ATTEMPT} {commit} reviewed-refs=verified signing-scope=verified"
    )
    metadata[ATTEMPT_PATH] = {
        "id": 123, "run_attempt": 2, "head_sha": commit, "event": "workflow_dispatch",
        "head_branch": "main", "path": readiness.WORKFLOW + "@main",
        "repository": REPOSITORY.copy(), "head_repository": REPOSITORY.copy(),
        "actor": {"id": 11}, "triggering_actor": {"id": 12},
    }
    return metadata


class ReadinessTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory())).resolve()
        self.event = self.root / "event.json"
        self.payload = {"ref": "main", "repository": REPOSITORY.copy(), "inputs": None}
        self.event.write_text(json.dumps(self.payload), encoding="utf-8")
        self.summary = self.root / "summary"
        self.output = self.root / "release"
        self.apk = self.output / candidate.APK_NAME
        self.jobs = {
            "admit-source": {
                "result": "success",
                "outputs": {"commit": SHA, "version_name": VERSION.name, "version_code": str(VERSION.code)},
            },
            "compatibility-ci": {"result": "success"},
        }
        self.environment = {
            "READINESS_SIGNING_ENABLED": "true", "GITHUB_REPOSITORY": trust.REPOSITORY,
            "GITHUB_REF": trust.MAIN_REF, "GITHUB_REF_PROTECTED": "true", "GITHUB_SHA": SHA,
            "GITHUB_EVENT_NAME": "workflow_dispatch", "GITHUB_EVENT_PATH": str(self.event),
            "GITHUB_WORKFLOW_REF": f"{trust.REPOSITORY}/{readiness.WORKFLOW}@{trust.MAIN_REF}",
            "GITHUB_WORKFLOW_SHA": SHA, "GITHUB_RUN_ID": "123", "GITHUB_RUN_ATTEMPT": "2",
            "GITHUB_STEP_SUMMARY": str(self.summary), "GITHUB_OUTPUT": str(self.root / "outputs"),
            "READINESS_SIGNING_OUTCOME": "success", "GH_TOKEN": "fixture-read-token",
        }

    def invoke(self, operation, *, checkout=SHA, history=None, metadata=None, stdin="", **changes):
        with (
            patch.dict(os.environ, self.environment | {"READINESS_JOBS": json.dumps(self.jobs)} | changes, clear=True),
            patch.object(readiness.sys, "argv", ["signing_readiness.py", operation]),
            patch.object(readiness.sys, "stdin", io.StringIO(stdin)),
            patch.object(readiness, "git", return_value=checkout),
            patch.object(readiness, "current_main_history", return_value=[SHA] if history is None else history),
            patch.object(trust.GitHubTrust, "get",
                         side_effect=(readiness_metadata() if metadata is None else metadata).__getitem__),
            patch.object(readiness, "RELEASE_OUTPUT", self.output),
            redirect_stdout(io.StringIO()) as stdout,
            redirect_stderr(io.StringIO()) as stderr,
        ):
            result = readiness.main()
        return result, stdout.getvalue(), stderr.getvalue()

    def test_source_and_reviewed_version_outputs_precede_the_signed_job(self):
        result, comment, _ = self.invoke("source")
        self.assertEqual(result, 0)
        self.assertIn(f"Verify signing {RUN_ATTEMPT} {SHA}", comment)
        self.assertEqual(self.invoke("version", stdin="0.3.0\n9\n")[0], 0)
        outputs = Path(self.environment["GITHUB_OUTPUT"]).read_text(encoding="utf-8").splitlines()
        self.assertEqual(outputs, [f"commit={SHA}", "version_name=0.3.0", "version_code=9"])
        self.assertEqual(self.invoke("recheck")[0], 0)
        self.assertFalse(self.summary.exists())

    def test_source_rejects_untrusted_dispatches_and_malformed_or_inconsistent_identity(self):
        for changes in (
            {"READINESS_SIGNING_ENABLED": ""}, {"GITHUB_REPOSITORY": "fork/life_tracing"},
            {"GITHUB_EVENT_NAME": "pull_request"}, {"GITHUB_EVENT_NAME": "push"},
            {"GITHUB_REF": "refs/heads/unreviewed"}, {"GITHUB_REF": "refs/tags/main"},
            {"GITHUB_REF": "refs/tags/v0.1.0"}, {"GITHUB_REF_PROTECTED": "false"},
            {"GITHUB_SHA": ""}, {"GITHUB_SHA": "HEAD"}, {"GITHUB_WORKFLOW_SHA": "b" * 40},
            {"GITHUB_WORKFLOW_REF": "some-other-workflow"}, {"GITHUB_RUN_ID": ""},
            {"GITHUB_RUN_ATTEMPT": "0"}, {"checkout": "b" * 40}, {"history": ["b" * 40]},
            {"GITHUB_EVENT_PATH": str(self.root / "missing")},
        ):
            with self.subTest(changes=changes):
                self.assertEqual(self.invoke("source", **changes)[0], 1)
                self.assertEqual(self.invoke("recheck", **changes)[0], 1)
        for payload in (
            [], self.payload | {"ref": "feature"}, self.payload | {"repository": REPOSITORY | {"fork": True}},
            self.payload | {"repository": {}}, self.payload | {"inputs": {"operation": "publish"}},
            self.payload | {"inputs": {"candidate": "../foreign.apk", "ref": "refs/heads/unreviewed"}},
        ):
            with self.subTest(payload=payload):
                self.event.write_text(json.dumps(payload), encoding="utf-8")
                self.assertEqual(self.invoke("source")[0], 1)
        self.assertFalse(Path(self.environment["GITHUB_OUTPUT"]).exists())

    def test_trust_checks_fail_closed_on_unavailable_or_overbroad_protection(self):
        for path, value in (
            ("/branches/main", None), ("/branches/main", {"protected": False}),
            (ENVIRONMENT_PATH, {}), (ENVIRONMENT_PATH, {"name": "production-release", "id": 17}),
            (POLICIES_PATH, None), (POLICIES_PATH, trust_metadata()[POLICIES_PATH]),
            (POLICIES_PATH, {"total_count": 2, "branch_policies": [
                {"type": "tag", "name": "v*.*.*"}, {"type": "branch", "name": "*"},
            ]}),
            (POLICIES_PATH, {"total_count": 3, "branch_policies": readiness_metadata()[POLICIES_PATH]["branch_policies"]}),
        ):
            with self.subTest(path=path, value=value):
                self.assertEqual(self.invoke("source", metadata=readiness_metadata() | {path: value})[0], 1)
        environment = readiness_metadata()[ENVIRONMENT_PATH]
        environment["protection_rules"][0]["prevent_self_review"] = False
        self.assertEqual(self.invoke("recheck", metadata=readiness_metadata() | {ENVIRONMENT_PATH: environment})[0], 1)
        with patch.object(trust.http.client, "HTTPSConnection") as connection:
            response = connection.return_value.getresponse.return_value
            response.status = 403
            with self.assertRaisesRegex(candidate.ReleaseError, "HTTP 403"):
                trust.GitHubTrust("fixture-read-token", RUN_ATTEMPT).require_main_protection()
            connection.return_value.request.assert_called_once()
            self.assertEqual(connection.return_value.request.call_args.args[:2],
                             ("GET", "/repos/" + trust.REPOSITORY + "/branches/main"))

    def test_recheck_requires_exact_current_run_metadata_and_independent_approval(self):
        for key, value in (
            ("id", 124), ("run_attempt", 1), ("head_sha", "b" * 40), ("head_branch", "feature"),
            ("path", ".github/workflows/release.yml@main"), ("event", "push"),
            ("repository", {}), ("head_repository", REPOSITORY | {"fork": True}), ("triggering_actor", None),
        ):
            with self.subTest(key=key):
                metadata = readiness_metadata()
                metadata[ATTEMPT_PATH][key] = value
                self.assertEqual(self.invoke("recheck", metadata=metadata)[0], 1)
        for key, value in (
            ("state", "rejected"), ("user", {"id": 43}), ("environments", [{"id": 17, "name": "other"}]),
            ("environments", [{"id": 18, "name": "production-release"}]),
            ("comment", readiness.ReadinessRun(SHA, "123:1").approval_comment),
            ("comment", readiness.ReadinessRun(SHA, "124:2").approval_comment),
            ("comment", readiness.ReadinessRun("b" * 40, RUN_ATTEMPT).approval_comment),
            ("comment", publication.approval_comment(publication.Source("v0.1.0", SHA, SHA), RUN_ATTEMPT)),
        ):
            with self.subTest(key=key, value=value):
                metadata = readiness_metadata()
                metadata[APPROVAL_PATH][0][key] = value
                self.assertEqual(self.invoke("recheck", metadata=metadata)[0], 1)
        for actor in ("actor", "triggering_actor"):
            metadata = readiness_metadata()
            metadata[ATTEMPT_PATH][actor]["id"] = 42
            self.assertEqual(self.invoke("recheck", metadata=metadata)[0], 1)
        self.assertEqual(self.invoke("recheck", metadata=readiness_metadata() | {APPROVAL_PATH: []})[0], 1)
        self.assertEqual(self.invoke("recheck", GH_TOKEN="")[0], 1)

    def test_recheck_and_verification_are_blocked_by_failed_or_missing_upstream_jobs(self):
        for name in readiness.REQUIRED_JOBS:
            for result in ("failure", "cancelled", "skipped", None):
                with self.subTest(name=name, result=result):
                    jobs = self.jobs.copy()
                    if result is None:
                        del jobs[name]
                    else:
                        jobs[name] = {"result": result}
                    self.assertEqual(self.invoke("recheck", READINESS_JOBS=json.dumps(jobs))[0], 1)
                    self.assertEqual(self.invoke("verify", READINESS_JOBS=json.dumps(jobs))[0], 1)
        for output_changes in ({"commit": "b" * 40}, {"version_name": ""}, {"version_code": 1}):
            jobs = self.jobs | {"admit-source": {
                "result": "success", "outputs": self.jobs["admit-source"]["outputs"] | output_changes,
            }}
            self.assertEqual(self.invoke("recheck", READINESS_JOBS=json.dumps(jobs))[0], 1)
        self.assertFalse(self.summary.exists())

    def test_live_git_source_survives_main_advancement_but_loses_admission_on_history_replacement(self):
        remote, checkout = (self.root / name for name in ("remote.git", "checkout"))

        def fixture_git(directory, *args, stdin=None):
            result = subprocess.run(
                ["git", "-C", str(directory), *args],
                input=stdin.encode("ascii") if stdin is not None else None,
                capture_output=True, timeout=20, check=False,
            )
            self.assertEqual(result.returncode, 0, result.stderr.decode(errors="replace"))
            return result.stdout.decode("ascii").strip()

        fixture_git(self.root, "init", "--bare", str(remote))
        initial = ("commit refs/heads/main\ncommitter Fixture <fixture@example.invalid> 1700000000 +0000\n"
                   "data 5\nmain\n\n")
        fixture_git(remote, "fast-import", "--quiet", stdin=initial)
        commit = fixture_git(remote, "rev-parse", "refs/heads/main")
        fixture_git(self.root, "clone", "--quiet", "--branch", "main", str(remote), str(checkout))
        metadata = readiness_metadata(commit)
        reader = trust.GitHubTrust("fixture-read-token", RUN_ATTEMPT)
        environment = self.environment | {"GITHUB_SHA": commit, "GITHUB_WORKFLOW_SHA": commit}
        with (
            chdir(checkout), patch.object(reader, "get", side_effect=metadata.__getitem__),
            patch.object(readiness, "current_main_history", side_effect=lambda: trust.current_main_history(str(remote))),
        ):
            run = readiness.current_run(environment)
            readiness.require_admission(reader, run, approved=False)
            fixture_git(remote, "fast-import", "--quiet", stdin=initial.rstrip() + f"\nfrom {commit}\n\n")
            new_head = fixture_git(remote, "rev-parse", "refs/heads/main")
            self.assertNotEqual(new_head, commit)
            self.assertEqual(readiness.current_run(environment), run)
            readiness.require_admission(reader, run, approved=True)
            fixture_git(checkout, "checkout", "--quiet", "--detach", "FETCH_HEAD")
            with self.assertRaisesRegex(candidate.ReleaseError, "checkout differs"):
                readiness.current_run(environment)
            fixture_git(checkout, "checkout", "--quiet", "--detach", commit)
            fixture_git(remote, "fast-import", "--quiet", "--force", stdin=(
                "reset refs/heads/main\n\n" + initial.replace("1700000000", "1700000001")
            ))
            self.assertEqual(readiness.current_run(environment), run)
            with self.assertRaisesRegex(candidate.ReleaseError, "outside the first-parent history"):
                readiness.require_admission(reader, run, approved=True)

    def test_failed_or_missing_signing_configuration_never_produces_readiness_evidence(self):
        signing = dict(zip(candidate.SIGNING_INPUTS, (
            base64.b64encode(b"fixture material").decode(), "fixture-password", "fixture-alias", "fixture-key",
        )))
        for inputs, should_build in (
            ({}, False), ({candidate.SIGNING_INPUTS[0]: signing[candidate.SIGNING_INPUTS[0]]}, False),
            (signing | {candidate.SIGNING_INPUTS[0]: "invalid!"}, False), (signing, True),
        ):
            with (
                self.subTest(configured=len(inputs), should_build=should_build),
                patch.dict(os.environ, inputs | {"RUNNER_TEMP": str(self.root)}, clear=True),
                patch.object(candidate.sys, "argv", ["release_candidate.py", "build"]),
                patch.object(candidate, "RELEASE_OUTPUT", self.output),
                patch.object(candidate.signal, "signal"),
                patch.object(candidate.subprocess, "run", return_value=subprocess.CompletedProcess([], 1)) as gradle,
                redirect_stderr(io.StringIO()) as stderr,
            ):
                self.assertEqual(candidate.main(), 1)
                self.assertEqual(gradle.called, should_build)
                self.assertNotIn("fixture-", stderr.getvalue())
                self.assertEqual(list(self.root.glob("lifetracing-signing-*")), [])
        for outcome in ("", "failure", "cancelled", "skipped"):
            with self.subTest(outcome=outcome), patch.object(readiness, "verify_and_clean") as verify:
                self.assertEqual(self.invoke("verify", READINESS_SIGNING_OUTCOME=outcome)[0], 1)
                verify.assert_not_called()
        self.assertFalse(self.summary.exists())

    def test_candidate_selection_and_verification_failures_leave_no_evidence_and_remove_output(self):
        for names in ((), ("app-release-unsigned.apk",), (candidate.APK_NAME, "duplicate.apk")):
            with self.subTest(names=names), patch.object(candidate.subprocess, "run") as verifier:
                if names:
                    self.output.mkdir()
                for name in names:
                    (self.output / name).write_bytes(BYTES)
                self.assertEqual(self.invoke("verify")[0], 1)
                verifier.assert_not_called()
                self.assertFalse(self.output.exists())
        self.output.mkdir()
        self.apk.write_bytes(BYTES)
        with patch.object(candidate.subprocess, "run") as gradle:
            with self.assertRaisesRegex(candidate.ReleaseError, "already exists"):
                candidate.build_candidate(self.output, self.root, dict(zip(candidate.SIGNING_INPUTS, ("eA==", "x", "x", "x"))))
            gradle.assert_not_called()
        self.output.rename(self.root / "stale-output")
        for status, output in (
            (1, ""), (0, "{"), (0, "{}"), (0, json.dumps(artifact_evidence(str(self.apk), verified=False))),
            (0, json.dumps(artifact_evidence(str(self.apk), signerCertificateSha256="F" * 64))),
            (0, json.dumps(artifact_evidence(str(self.apk), applicationId="different.package"))),
            (0, json.dumps(artifact_evidence(str(self.apk), versionCode=5))),
            (0, json.dumps(artifact_evidence(str(self.apk), sha256="b" * 64))),
        ):
            with self.subTest(status=status, output=output):
                self.output.mkdir()
                self.apk.write_bytes(BYTES)
                with patch.object(candidate.subprocess, "run", return_value=subprocess.CompletedProcess([], status, output)):
                    self.assertEqual(self.invoke("verify")[0], 1)
                self.assertFalse(self.output.exists())
        self.assertFalse(self.summary.exists())

    def test_stubbed_verifier_output_exercises_the_public_summary_contract_without_publication_handoff(self):
        self.output.mkdir()
        self.apk.write_bytes(BYTES)
        evidence = artifact_evidence(str(self.apk))
        with patch.object(candidate.subprocess, "run",
                          return_value=subprocess.CompletedProcess([], 0, json.dumps(evidence))) as verifier:
            result, log, _ = self.invoke("verify")
        self.assertEqual(result, 0)
        self.assertEqual(verifier.call_args.args[0][1:], [
            candidate.VERIFIER, self.apk, "--version-name", VERSION.name, "--version-code", str(VERSION.code),
        ])
        record = json.loads(log)
        self.assertEqual(record, {
            "repository": trust.REPOSITORY, "workflow": readiness.WORKFLOW, "runAttempt": RUN_ATTEMPT,
            "sourceCommit": SHA, "operation": "production-signing-readiness",
            "verification": "production-signer-verified", "expectedVersionName": VERSION.name,
            "expectedVersionCode": VERSION.code, **{key: value for key, value in evidence.items()
                                                   if key not in ("debuggable", "path")},
        })
        summary = self.summary.read_text(encoding="utf-8")
        self.assertIn(record["sha256"], summary)
        self.assertNotIn(str(self.apk), summary)
        self.assertNotIn(self.environment["GH_TOKEN"], summary)
        self.assertFalse(self.output.exists())
        self.assertFalse(Path(self.environment["GITHUB_OUTPUT"]).exists())
        source = publication.Source("v0.1.0", SHA, "f" * 40)
        with self.assertRaises(candidate.ReleaseError):
            publication.validate_handoff(source, VERSION, RUN_ATTEMPT, self.apk, log)


class WorkflowAuthorityTests(unittest.TestCase):
    def test_readiness_cli_has_no_mutation_operation_or_signer_override(self):
        script = Path(readiness.__file__)
        for args in (("publish",), ("verify", "--candidate", "arbitrary.apk"), ("verify", "--signer", "a" * 64)):
            with self.subTest(args=args):
                result = subprocess.run([readiness.sys.executable, script, *args], capture_output=True, timeout=20)
                self.assertEqual(result.returncode, 2)
                self.assertEqual(result.stdout, b"")

    @unittest.skipUnless(os.name == "posix", "Exercises the GitHub Linux runner shell")
    def test_workflows_install_verifier_packages_when_sdkmanager_is_absent_from_path(self):
        workflows = Path(readiness.__file__).resolve().parents[1] / "workflows"
        with tempfile.TemporaryDirectory() as temporary:
            sdk = Path(temporary) / "Android SDK"
            manager = sdk / "cmdline-tools/latest/bin/sdkmanager"
            manager.parent.mkdir(parents=True)
            manager.write_text("#!/bin/sh\nprintf '%s\\n' \"$@\"\n", encoding="utf-8")
            manager.chmod(0o700)
            for name in ("ci.yml", "signing-readiness.yml", "release.yml"):
                with self.subTest(workflow=name):
                    lines = (workflows / name).read_text(encoding="utf-8").splitlines()
                    commands = [line.strip().removeprefix("run: ") for line in lines if "sdkmanager" in line]
                    self.assertEqual(len(commands), 1)
                    result = subprocess.run(
                        ["/bin/bash", "-eu", "-c", commands[0]],
                        env={"ANDROID_HOME": str(sdk), "PATH": "/nonexistent"},
                        capture_output=True, text=True, check=True,
                    )
                    self.assertEqual(result.stdout.splitlines(), [
                        f"--sdk_root={sdk}", "build-tools;36.0.0", "platforms;android-36", "cmdline-tools;21.0",
                    ])

    def test_actual_workflow_permissions_and_signing_mapping(self):
        workflows = Path(readiness.__file__).resolve().parents[1] / "workflows"
        document = (workflows / "signing-readiness.yml").read_text(encoding="utf-8")
        ci = (workflows / "ci.yml").read_text(encoding="utf-8")
        self.assertIn("on:\n  workflow_dispatch:\n\npermissions:\n  contents: read\n", document)
        self.assertEqual(re.findall(r"^ *([a-z-]+): (?:read|write)$", document, re.MULTILINE),
                         ["contents", "actions", "contents", "actions", "contents"])
        self.assertNotRegex(document + ci, r"(?m)^\s+(?:permissions:.*write|[a-z-]+: write)$")
        self.assertEqual(re.findall(r"uses: ([^@\s]+)", document), [
            "actions/checkout", "actions/setup-java", "./.github/workflows/ci.yml",
            "actions/checkout", "actions/setup-java",
        ])
        self.assertIn("needs: [admit-source, compatibility-ci]", document)
        self.assertIn("environment: production-release", document)
        signing_step = document.split("id: signing\n", 1)[1].split("      - name:", 1)[0]
        self.assertIn("steps.admission.outcome == 'success'", signing_step)
        self.assertIn("release_candidate.py build", signing_step)
        self.assertIn("steps.signing.outcome == 'success'", document)
        self.assertEqual(re.findall(r"secrets\.([A-Z0-9_]+)", signing_step), list(candidate.SIGNING_INPUTS))
        self.assertEqual(document.count("secrets."), len(candidate.SIGNING_INPUTS))
        self.assertNotIn("upload-artifact", document)
        self.assertNotIn("secrets:", document + ci)
        self.assertNotIn("secrets.", ci)
        self.assertNotIn("environment:", ci)
        self.assertNotIn("outputs/apk/release", ci)
