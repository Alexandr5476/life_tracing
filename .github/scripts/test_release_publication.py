import base64
from contextlib import chdir, redirect_stderr, redirect_stdout
import hashlib
import io
import json
import os
from pathlib import Path
import stat
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, patch

import publish_release as publication
import release_candidate as candidate
from verify_release_apk import production_identity


SHA = "1" * 40
TAG_OBJECT = "2" * 40
TAG = "v0.1.0"
REF = "refs/tags/" + TAG
VERSION = candidate.Version("0.1.0", 1)
BYTES = b"disposable orchestration fixture"
DIGEST = hashlib.sha256(BYTES).hexdigest()
SOURCE = publication.Source(TAG, SHA, TAG_OBJECT)
GATES = {gate: {"result": "success", "outputs": {}} for gate in publication.REQUIRED_GATES}


def push_event(**changes):
    return dict({"ref": REF, "after": TAG_OBJECT, "before": "0" * 40,
                 "created": True, "deleted": False, "forced": False}, **changes)


def artifact_evidence(path=candidate.APK_NAME, **changes):
    identity = production_identity()
    return dict({
        "path": path, "verified": True, "sha256": DIGEST, "debuggable": False,
        "versionName": VERSION.name, "versionCode": VERSION.code,
        "applicationId": identity.application_id, "applicationLabel": identity.application_label,
        "signerCertificateSha256": identity.signer_sha256,
    }, **changes)


class SourceTests(unittest.TestCase):
    def source(self, event_name="push", ref=REF, sha=SHA, event=None, tag=(TAG_OBJECT, SHA)):
        return publication.release_source(
            publication.REPOSITORY, event_name, ref, sha,
            push_event() if event is None else event, tag,
        )

    def test_new_tag_matches_exact_commit_and_reviewed_main(self):
        self.assertEqual(self.source(), SOURCE)
        self.assertEqual(self.source(event=push_event(after=SHA), tag=(SHA, SHA)).tag_object, SHA)
        SOURCE.require_reviewed(iter(["3" * 40, SHA]))

    def test_rejects_other_events_refs_and_unreviewed_revision(self):
        for values in [
            {"event_name": "workflow_dispatch"}, {"event_name": "pull_request_target"},
            {"ref": "refs/heads/main"}, {"ref": "refs/tags/v0.1.0-suffix"},
            {"sha": "4" * 40}, {"tag": ("4" * 40, SHA)}, {"tag": None},
            {"event": push_event(created=False)}, {"event": push_event(deleted=True)},
            {"event": push_event(forced=True)}, {"event": push_event(before=SHA)},
            {"event": push_event(ref="refs/tags/v0.1.1")},
        ]:
            with self.subTest(values=values), self.assertRaises(candidate.ReleaseError):
                self.source(**values)
        with self.assertRaises(candidate.ReleaseError):
            SOURCE.require_reviewed(iter(["3" * 40]))

    def test_version_and_required_job_results_fail_closed(self):
        self.assertEqual(candidate.release_version("1.2.3\n42"), candidate.Version("1.2.3", 42))
        SOURCE.require_version(VERSION)
        publication.require_gates(GATES)
        with self.assertRaises(candidate.ReleaseError):
            SOURCE.require_version(candidate.Version("0.2.0", 2))
        for version in ("0.1.0", "0.1.0\n0", "0.1.0\n2147483648", "0.1.0\n1\n2"):
            with self.subTest(version=version), self.assertRaises(candidate.ReleaseError):
                candidate.release_version(version)
        for gate in GATES:
            for result in ("failure", "cancelled", "skipped", "", None):
                outcomes = GATES.copy()
                if result is None:
                    del outcomes[gate]
                else:
                    outcomes[gate] = {"result": result}
                with self.subTest(gate=gate, result=result), self.assertRaises(candidate.ReleaseError):
                    publication.require_gates(outcomes)

    def test_remote_ref_resolves_lightweight_and_annotated_tag(self):
        for metadata, expected in [
            ("", None),
            (f"{SHA}\t{REF}", (SHA, SHA)),
            (f"{TAG_OBJECT}\t{REF}\n{SHA}\t{REF}^{{}}", (TAG_OBJECT, SHA)),
        ]:
            with self.subTest(metadata=metadata), patch.object(publication, "git", return_value=metadata) as git:
                self.assertEqual(publication.remote_tag(TAG), expected)
                git.assert_called_once_with("ls-remote", publication.GIT_REMOTE, REF, REF + "^{}")
        with patch.object(publication, "git", return_value=f"{SHA}\t{REF}^{{}}"):
            with self.assertRaises(candidate.ReleaseError):
                publication.remote_tag(TAG)


class LiveGitSourceTests(unittest.TestCase):
    def test_exact_checkout_and_annotated_tag_survive_main_advancement_but_not_lost_membership(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary).resolve()
            remote = root / "remote.git"
            checkout = root / "checkout"
            event = root / "event.json"

            def fixture_git(repo, *arguments, stdin=None):
                result = subprocess.run(
                    ["git", "-C", str(repo), *arguments],
                    input=stdin.encode("ascii") if stdin is not None else None,
                    capture_output=True, timeout=20, check=False,
                )
                self.assertEqual(result.returncode, 0, result.stderr.decode(errors="replace"))
                return result.stdout.decode("ascii").strip()

            fixture_git(root, "init", "--bare", str(remote))
            main_commit = (
                "commit refs/heads/main\ncommitter Fixture <fixture@example.invalid> 1700000000 +0000\n"
                "data 5\nmain\n\n"
            )
            fixture_git(remote, "fast-import", "--quiet", stdin=main_commit)
            commit = fixture_git(remote, "rev-parse", "refs/heads/main")
            fixture_git(remote, "fast-import", "--quiet", stdin=(
                f"tag {TAG}\nfrom {commit}\ntagger Fixture <fixture@example.invalid> 1700000000 +0000\n"
                "data 4\ntag\n"
            ))
            annotated = fixture_git(remote, "rev-parse", REF)
            fixture_git(root, "clone", "--quiet", "--branch", "main", "--no-tags", str(remote), str(checkout))
            event.write_text(json.dumps(push_event(after=annotated)), encoding="utf-8")
            environment = {
                "RELEASE_PUBLICATION_ENABLED": "true", "GITHUB_REF_PROTECTED": "true",
                "GITHUB_REPOSITORY": publication.REPOSITORY, "GITHUB_EVENT_NAME": "push",
                "GITHUB_REF": REF, "GITHUB_SHA": commit, "GITHUB_EVENT_PATH": str(event),
            }
            with chdir(checkout), patch.object(publication, "GIT_REMOTE", str(remote)):
                source = publication.current_source(environment)
                self.assertEqual(source, publication.Source(TAG, commit, annotated))
                source.require_reviewed(publication.current_main_history())

                fixture_git(remote, "fast-import", "--quiet", stdin=main_commit.rstrip() + f"\nfrom {commit}\n\n")
                history = publication.current_main_history()
                self.assertNotEqual(history[0], commit)
                source.require_reviewed(history)
                self.assertEqual(publication.current_source(environment), source)
                self.assertEqual(publication.git("rev-parse", "refs/remotes/origin/main"), commit)

                replacement = main_commit.replace("1700000000", "1700000001")
                fixture_git(remote, "fast-import", "--quiet", "--force", stdin="reset refs/heads/main\n\n" + replacement)
                with self.assertRaisesRegex(candidate.ReleaseError, "outside the first-parent history"):
                    source.require_reviewed(publication.current_main_history())
                self.assertEqual(publication.current_source(environment), source)

                fixture_git(remote, "update-ref", "-d", REF)
                with self.assertRaisesRegex(candidate.ReleaseError, "live tag"):
                    publication.current_source(environment)

            with chdir(checkout), patch.object(publication, "GIT_REMOTE", str(root / "unavailable")):
                with self.assertRaisesRegex(candidate.ReleaseError, "Could not establish Git source"):
                    publication.current_main_history()


class SigningTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name).resolve()
        self.output = self.root / "outputs"
        self.environment = dict(zip(candidate.SIGNING_INPUTS, (
            base64.b64encode(b"synthetic keystore").decode(), "store-secret", "alias-secret", "key-secret",
        )))

    def test_absent_partial_and_invalid_are_distinct_and_never_build(self):
        all_blank = dict.fromkeys(candidate.SIGNING_INPUTS, "")
        cases = [
            ({}, "unavailable"), (all_blank, "unavailable"),
            ({candidate.SIGNING_INPUTS[0]: "YQ=="}, "incomplete"),
            (dict(self.environment, ANDROID_KEY_ALIAS="  "), "invalid"),
            (dict(self.environment, ANDROID_KEYSTORE_BASE64="%%%"), "invalid"),
        ]
        for env, message in cases:
            with self.subTest(message=message), patch.object(candidate.subprocess, "run") as build:
                with self.assertRaisesRegex(candidate.ReleaseError, message):
                    candidate.build_candidate(self.output, self.root, env)
                build.assert_not_called()
                self.assertEqual(list(self.root.iterdir()), [])

    def test_material_is_private_and_removed_on_success_and_failed_build(self):
        for exit_code in (0, 1):
            with self.subTest(exit_code=exit_code), tempfile.TemporaryDirectory(dir=self.root) as scratch:
                output = Path(scratch) / "outputs"
                used = []

                def build(command, *, env, **kwargs):
                    self.assertNotIn("ANDROID_KEYSTORE_BASE64", env)
                    self.assertNotIn("GITHUB_ENV", env)
                    self.assertNotIn("GITHUB_OUTPUT", env)
                    self.assertTrue(all(secret not in command for secret in self.environment.values()))
                    self.assertEqual(kwargs["stdout"], subprocess.DEVNULL)
                    self.assertEqual(kwargs["stderr"], subprocess.DEVNULL)
                    store = Path(env["ANDROID_KEYSTORE_PATH"])
                    used.append(store)
                    self.assertEqual(store.read_bytes(), b"synthetic keystore")
                    if os.name == "posix":
                        self.assertEqual(stat.S_IMODE(store.stat().st_mode), 0o600)
                        self.assertEqual(stat.S_IMODE(store.parent.stat().st_mode), 0o700)
                    if exit_code == 0:
                        output.mkdir()
                        (output / candidate.APK_NAME).write_bytes(BYTES)
                    return subprocess.CompletedProcess(command, exit_code)

                with patch.object(candidate.subprocess, "run", side_effect=build):
                    env = dict(self.environment, GITHUB_ENV="unused", GITHUB_OUTPUT="unused")
                    if exit_code:
                        with self.assertRaisesRegex(candidate.ReleaseError, "^Signed release build failed$"):
                            candidate.build_candidate(output, self.root, env)
                    else:
                        self.assertEqual(candidate.build_candidate(output, self.root, env).read_bytes(), BYTES)
                self.assertFalse(used[0].parent.exists())
                self.assertEqual(set(env), set(self.environment) | {"GITHUB_ENV", "GITHUB_OUTPUT"})

    def test_no_stale_missing_unsigned_or_ambiguous_outputs(self):
        self.output.mkdir()
        with patch.object(candidate.subprocess, "run") as build:
            with self.assertRaisesRegex(candidate.ReleaseError, "already exists"):
                candidate.build_candidate(self.output, self.root, self.environment)
            build.assert_not_called()
        unsigned = self.output / "app-release-unsigned.apk"
        for files in ([], [unsigned], [unsigned, self.output / candidate.APK_NAME]):
            with self.subTest(files=files):
                for path in files:
                    path.write_bytes(BYTES)
                with self.assertRaises(candidate.ReleaseError):
                    candidate.select_candidate(self.output)

    def test_verifier_failure_or_wrong_original_path_produces_no_handoff(self):
        self.output.mkdir()
        apk = self.output / candidate.APK_NAME
        apk.write_bytes(BYTES)
        for evidence in ("", json.dumps(artifact_evidence("/different/path/app-release.apk"))):
            result = subprocess.CompletedProcess([], 1 if not evidence else 0, evidence)
            with self.subTest(evidence=evidence), patch.object(candidate.subprocess, "run", return_value=result):
                with self.assertRaises(candidate.ReleaseError):
                    candidate.verify_candidate(self.output, VERSION)


class HandoffTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        self.apk = self.root / candidate.APK_NAME
        self.apk.write_bytes(BYTES)
        self.evidence = artifact_evidence(str(self.apk))
        self.record = publication.handoff_record(SOURCE, "123:1", self.evidence)

    def read(self, record=None):
        return publication.admit_bytes(self.root, VERSION, SOURCE, "123:1", self.record if record is None else record)

    def test_exact_bytes_and_context(self):
        self.assertEqual(self.read(), BYTES)
        for record in ("", "{", self.record.replace('"verified":true', '"verified":true,"verified":true'),
                       publication.handoff_record(SOURCE, "124:1", self.evidence),
                       publication.handoff_record(SOURCE, "123:2", self.evidence),
                       publication.handoff_record(publication.Source(TAG, SHA, SHA), "123:1", self.evidence)):
            with self.subTest(record=record), self.assertRaises(candidate.ReleaseError):
                self.read(record)

    def test_invalid_identity_or_evidence_is_rejected(self):
        for replacement in [
            {"verified": 1}, {"debuggable": 0}, {"sha256": "abc"}, {"versionCode": True},
            {"versionName": "0.2.0"}, {"versionCode": 2}, {"applicationId": "unexpected"},
            {"applicationLabel": "unexpected"}, {"signerCertificateSha256": "F" * 64},
            {"path": "elsewhere/app-release.apk"},
        ]:
            with self.subTest(replacement=replacement), self.assertRaises(candidate.ReleaseError):
                self.read(publication.handoff_record(SOURCE, "123:1", self.evidence | replacement))

    def test_content_or_file_selection_substitution_is_rejected(self):
        self.apk.write_bytes(b"other bytes")
        with self.assertRaises(candidate.ReleaseError):
            self.read()
        self.apk.unlink()
        (self.root / "replacement.apk").write_bytes(BYTES)
        with self.assertRaises(candidate.ReleaseError):
            self.read()


def release(**changes):
    return dict({"tag_name": TAG, "body": SOURCE.provenance, "id": 7, "draft": False,
                 "prerelease": False, "immutable": True}, **changes)


def asset(**changes):
    return dict({"name": candidate.APK_NAME, "label": "LifeTracing " + TAG, "state": "uploaded",
                 "size": len(BYTES), "digest": "sha256:" + DIGEST, "id": 8}, **changes)


class FakeRemote:
    def __init__(self, releases=(), assets=()):
        self.release_rows = list(releases)
        self.asset_rows = list(assets)
        self.operations = []
        self.tags = [(TAG_OBJECT, SHA)]
        self.fail = None

    def record(self, operation, *arguments):
        self.operations.append((operation, *arguments))
        if self.fail == operation:
            raise candidate.ReleaseError("Remote request failed")

    def tag(self, name):
        self.record("tag", name)
        return self.tags.pop(0) if len(self.tags) > 1 else self.tags[0]

    def releases(self, tag):
        self.record("lookup", tag)
        return self.release_rows

    def assets(self, release_id):
        self.record("assets", release_id)
        return self.asset_rows

    def create_draft(self, source):
        self.record("create", source)
        draft = release(draft=True, immutable=False)
        self.release_rows = [draft]
        return draft

    def upload(self, release_id, label, content):
        self.record("upload", release_id, label, content)
        self.asset_rows = [asset()]
        return self.asset_rows[0]

    def publish_draft(self, release_id):
        self.record("publish", release_id)
        self.release_rows = [release()]
        return self.release_rows[0]


def trust_metadata():
    environment = {
        "name": "production-release", "id": 17,
        "deployment_branch_policy": {"protected_branches": False, "custom_branch_policies": True},
        "protection_rules": [{
            "type": "required_reviewers", "prevent_self_review": True,
            "reviewers": [{"type": "User", "reviewer": {"id": 42}}],
        }],
    }
    approval = {
        "environments": [{"name": "production-release", "id": 17}],
        "user": {"id": 42}, "state": "approved",
        "comment": (f"Admit 123:1 {SHA} {TAG_OBJECT} "
                    "signing-scope=verified immutable-releases=enabled release-writers=excluded"),
    }
    return {
        "/branches/main": {"protected": True},
        "/environments/production-release": environment,
        "/environments/production-release/deployment-branch-policies?per_page=100": {
            "total_count": 1, "branch_policies": [{"name": "v*.*.*", "type": "tag"}],
        },
        "/actions/runs/123/approvals": [approval],
    }


class ProductionTrustTests(unittest.TestCase):
    def test_shared_environment_preserves_publication_specific_approval(self):
        metadata = trust_metadata()
        rules = metadata["/environments/production-release/deployment-branch-policies?per_page=100"]
        rules["total_count"] = 2
        rules["branch_policies"].append({"name": "main", "type": "branch"})
        gate = publication.GitHubReleaseAdmission("disposable-test-token", "123:1")
        with (
            patch.object(gate, "get", side_effect=metadata.__getitem__),
            patch.object(publication, "current_main_history", return_value=[SHA]),
        ):
            gate.require(SOURCE)
            approval = metadata["/actions/runs/123/approvals"][0]
            comment = approval["comment"]
            approval["comment"] = f"Verify signing 123:1 {SHA} reviewed-refs=verified signing-scope=verified"
            with self.assertRaisesRegex(candidate.ReleaseError, "Independent production approval"):
                gate.require(SOURCE)
            approval["comment"] = comment
            rules["branch_policies"][1]["name"] = "*"
            with self.assertRaisesRegex(candidate.ReleaseError, "Unexpected production signing environment"):
                gate.require(SOURCE)

    def test_github_enforcement_and_bound_required_review_gate_publication(self):
        for problem in (None, "main", "environment", "self-review", "ref-policy", "wrong-type", "no-review",
                        "wrong-reviewer", "wrong-environment", "rejected", "old-attempt", "disabled",
                        "unverified", "secret-scope", "writers", "lookup-failed"):
            with self.subTest(problem=problem):
                metadata = trust_metadata()
                environment = metadata["/environments/production-release"]
                approval = metadata["/actions/runs/123/approvals"][0]
                if problem == "main":
                    metadata["/branches/main"]["protected"] = False
                elif problem == "environment":
                    environment["protection_rules"] = []
                elif problem == "self-review":
                    environment["protection_rules"][0]["prevent_self_review"] = False
                elif problem == "ref-policy":
                    environment["deployment_branch_policy"] = None
                elif problem == "wrong-type":
                    metadata["/environments/production-release/deployment-branch-policies?per_page=100"][
                        "branch_policies"][0]["type"] = "branch"
                elif problem == "no-review":
                    metadata["/actions/runs/123/approvals"] = []
                elif problem == "wrong-reviewer":
                    approval["user"]["id"] = 43
                elif problem == "wrong-environment":
                    approval["environments"][0]["id"] = 18
                elif problem == "rejected":
                    approval["state"] = "rejected"
                elif problem == "old-attempt":
                    approval["comment"] = approval["comment"].replace("123:1", "123:2")
                elif problem in ("disabled", "unverified"):
                    approval["comment"] = approval["comment"].replace("immutable-releases=enabled",
                                                                      "immutable-releases=" + problem)
                elif problem == "secret-scope":
                    approval["comment"] = approval["comment"].replace("signing-scope=verified", "signing-scope=unknown")
                elif problem == "writers":
                    approval["comment"] = approval["comment"].replace("release-writers=excluded", "release-writers=unknown")

                def read_metadata(path):
                    if problem == "lookup-failed":
                        raise candidate.ReleaseError("GitHub GET request failed (HTTP 403)")
                    return metadata[path]

                gate = publication.GitHubReleaseAdmission("disposable-test-token", "123:1")
                remote = FakeRemote()
                with (
                    patch.object(gate, "get", side_effect=read_metadata),
                    patch.object(publication, "current_main_history", return_value=["4" * 40, SHA]),
                ):
                    def publish():
                        return publication.publish_verified(
                            remote, SOURCE, "LifeTracing", BYTES, lambda: gate.require(SOURCE),
                        )

                    if problem is None:
                        self.assertEqual(publish(), "published")
                    else:
                        with self.assertRaises(candidate.ReleaseError):
                            publish()
                        self.assertEqual(remote.operations, [])


class RemotePolicyTests(unittest.TestCase):
    def publish(self, remote, admission=None):
        return publication.publish_verified(
            remote, SOURCE, production_identity().application_label, BYTES, admission or Mock(),
        )

    def test_draft_mutations_require_admission_and_publication_requires_fresh_admission(self):
        for approvals, expected in (
            ([candidate.ReleaseError("Immutable-release enforcement unavailable")], []),
            ([None, candidate.ReleaseError("Release commit is outside reviewed main")], ["create", "upload"]),
        ):
            with self.subTest(approvals=approvals):
                remote = FakeRemote()
                with self.assertRaises(candidate.ReleaseError):
                    self.publish(remote, Mock(side_effect=approvals))
                self.assertEqual([op[0] for op in remote.operations if op[0] in {"create", "upload", "publish"}],
                                 expected)

    def test_post_publication_failure_does_not_claim_that_publication_was_prevented(self):
        remote = FakeRemote()
        publish = remote.publish_draft

        def publish_mutable(identifier):
            state = publish(identifier) | {"immutable": False}
            remote.release_rows = [state]
            return state

        with patch.object(remote, "publish_draft", side_effect=publish_mutable):
            with self.assertRaisesRegex(candidate.ReleaseError, "Public publication may already have occurred"):
                self.publish(remote)
        self.assertFalse(remote.release_rows[0]["draft"])
        self.assertIn(("publish", 7), remote.operations)

    def test_absent_release_uses_draft_then_one_exact_upload_then_publish(self):
        remote = FakeRemote()
        self.assertEqual(self.publish(remote), "published")
        self.assertEqual(remote.operations, [
            ("tag", TAG), ("lookup", TAG), ("tag", TAG), ("create", SOURCE),
            ("lookup", TAG), ("assets", 7), ("tag", TAG), ("upload", 7, "LifeTracing " + TAG, BYTES),
            ("lookup", TAG), ("assets", 7), ("tag", TAG), ("publish", 7), ("tag", TAG), ("assets", 7),
        ])

    def test_identical_immutable_release_is_read_only(self):
        remote = FakeRemote([release()], [asset()])
        self.assertEqual(self.publish(remote), "existing")
        self.assertEqual(remote.operations, [("tag", TAG), ("lookup", TAG), ("assets", 7), ("tag", TAG)])

    def test_existing_conflicts_or_unknown_state_never_mutate(self):
        cases = [
            ([release()], [asset(digest="sha256:" + "f" * 64)]),
            ([release()], [asset(digest=None)]),
            ([release()], [asset(digest="sha1:" + DIGEST)]),
            ([release(body="LifeTracing source commit " + "4" * 40)], [asset()]),
            ([release(body="")], [asset()]),
            ([release(tag_name="v0.2.0")], [asset()]),
            ([release()], [asset(name="unexpected.apk")]),
            ([release()], [asset(), asset(id=99)]),
            ([release()], []),
            ([release(draft=True, immutable=False)], [asset()]),
            ([release(immutable=False)], [asset()]),
            ([release(), release(id=9)], [asset()]),
        ]
        for releases, assets in cases:
            with self.subTest(releases=releases, assets=assets):
                remote = FakeRemote(releases, assets)
                with self.assertRaises(candidate.ReleaseError):
                    self.publish(remote)
                self.assertTrue(set(op[0] for op in remote.operations) <= {"tag", "lookup", "assets"})

    def test_failed_lookup_and_concurrent_mutation_do_not_resume_or_replace(self):
        for failure, expected_mutations in [
            ("lookup", []), ("create", ["create"]), ("upload", ["create", "upload"]),
            ("publish", ["create", "upload", "publish"]),
        ]:
            with self.subTest(failure=failure):
                remote = FakeRemote()
                remote.fail = failure
                with self.assertRaises(candidate.ReleaseError):
                    self.publish(remote)
                mutations = [op[0] for op in remote.operations if op[0] not in {"tag", "lookup", "assets"}]
                self.assertEqual(mutations, expected_mutations)

    def test_missing_or_changed_tag_stops_at_recheck(self):
        for changed in (None, ("6" * 40, SHA), (TAG_OBJECT, "6" * 40)):
            for earlier_checks, expected in [(0, []), (1, []), (2, ["create"]), (3, ["create", "upload"])]:
                with self.subTest(changed=changed, earlier_checks=earlier_checks):
                    remote = FakeRemote()
                    remote.tags = [(TAG_OBJECT, SHA)] * earlier_checks + [changed]
                    with self.assertRaises(candidate.ReleaseError):
                        self.publish(remote)
                    mutations = [op[0] for op in remote.operations if op[0] in {"create", "upload", "publish"}]
                    self.assertEqual(mutations, expected)

    def test_concurrent_asset_change_on_draft_blocks_publishing(self):
        remote = FakeRemote()
        real_upload = remote.upload

        def changed_after_upload(*args):
            uploaded = real_upload(*args)
            remote.asset_rows = [asset(id=99)]
            return uploaded

        with patch.object(remote, "upload", side_effect=changed_after_upload):
            with self.assertRaisesRegex(candidate.ReleaseError, "asset identity changed"):
                self.publish(remote)
        self.assertEqual([op[0] for op in remote.operations if op[0] in {"create", "upload", "publish"}],
                         ["create", "upload"])

    def test_draft_metadata_change_blocks_publication_with_partial_draft_evidence(self):
        remote = FakeRemote()
        real_upload = remote.upload

        def edited_after_upload(*args):
            uploaded = real_upload(*args)
            remote.release_rows = [remote.release_rows[0] | {"body": SOURCE.provenance + "\nExternal edit"}]
            return uploaded

        with patch.object(remote, "upload", side_effect=edited_after_upload):
            with self.assertRaisesRegex(candidate.ReleaseError, "Draft 7 may remain.*metadata changed"):
                self.publish(remote)
        self.assertNotIn(("publish", 7), remote.operations)

    def test_remote_http_errors_cannot_establish_absence(self):
        remote = publication.GitHubReleases("disposable-test-token")
        for code in (401, 403, 404, 429, 500):
            connection = Mock()
            connection.getresponse.return_value.status = code
            with (
                self.subTest(status=code),
                patch.object(remote, "tag", return_value=(TAG_OBJECT, SHA)),
                patch.object(publication.http.client, "HTTPSConnection", return_value=connection),
                self.assertRaisesRegex(candidate.ReleaseError, f"HTTP {code}"),
            ):
                self.publish(remote)
            self.assertEqual(connection.request.call_count, 1)
            self.assertEqual(connection.request.call_args.args[:2], (
                "GET", f"/repos/{publication.REPOSITORY}/releases?per_page=100&page=1",
            ))

    def test_remote_listing_inspects_later_pages_for_existing_drafts(self):
        remote = publication.GitHubReleases("disposable-test-token")
        with patch.object(remote, "request", side_effect=[
            ([release(tag_name="v0.0.8")], '<next>; rel="next"'),
            ([release(draft=True, immutable=False)], ""),
        ]) as request:
            self.assertEqual(remote.releases(TAG), [release(draft=True, immutable=False)])
        self.assertEqual([entry.args for entry in request.call_args_list],
                         [("GET", f"?per_page=100&page={page}", 200) for page in (1, 2)])


class WorkflowAdmissionTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        event = self.root / "event.json"
        event.write_text(json.dumps(push_event()), encoding="utf-8")
        directory = self.root / "release"
        directory.mkdir()
        self.apk = directory / candidate.APK_NAME
        self.apk.write_bytes(BYTES)
        self.evidence = artifact_evidence(str(self.apk))
        self.outputs = self.root / "step-output"
        self.environment = {
            "RELEASE_PUBLICATION_ENABLED": "true", "GITHUB_REF_PROTECTED": "true",
            "GITHUB_REF": REF, "GITHUB_SHA": SHA, "GITHUB_REPOSITORY": publication.REPOSITORY,
            "GITHUB_EVENT_NAME": "push", "GITHUB_EVENT_PATH": str(event), "GITHUB_RUN_ID": "123",
            "GITHUB_RUN_ATTEMPT": "1", "GITHUB_OUTPUT": str(self.outputs),
            "GH_TOKEN": "disposable-test-token",
            "RELEASE_COMMIT": SHA, "RELEASE_TAG_OBJECT": TAG_OBJECT,
            "RELEASE_VERSION_NAME": VERSION.name, "RELEASE_VERSION_CODE": str(VERSION.code),
            "RELEASE_GATES": json.dumps(GATES), "VERIFICATION_OUTCOME": "success",
            "VERIFIED_HANDOFF": publication.handoff_record(SOURCE, "123:1", self.evidence),
        }

    def invoke(self, operation, stdin="", *, history=None, tag=(TAG_OBJECT, SHA), **changes):
        remote = FakeRemote()
        with (
            patch.dict(os.environ, self.environment | changes, clear=True),
            patch.object(publication.sys, "argv", ["publish_release.py", operation]),
            patch.object(publication.sys, "stdin", io.StringIO(stdin)),
            patch.object(publication, "git", return_value=SHA),
            patch.object(publication, "remote_tag", return_value=tag),
            patch.object(publication, "current_main_history", return_value=[SHA] if history is None else history),
            patch.object(publication.GitHubReleaseAdmission, "get", side_effect=trust_metadata().__getitem__),
            patch.object(publication, "RELEASE_OUTPUT", self.apk.parent),
            patch.object(publication, "GitHubReleases", return_value=remote) as client,
            redirect_stdout(io.StringIO()),
            redirect_stderr(io.StringIO()),
        ):
            result = publication.main()
            return result, client.called, remote.operations

    def test_source_and_upstream_admission_precedes_signing_and_publication(self):
        self.assertEqual(self.invoke("recheck"), (0, False, []))
        for changes in [
            {"RELEASE_PUBLICATION_ENABLED": ""}, {"RELEASE_PUBLICATION_ENABLED": "false"},
            {"GITHUB_REF_PROTECTED": "false"},
            {"GH_TOKEN": ""},
            {"GITHUB_EVENT_NAME": "workflow_dispatch"}, {"GITHUB_REF": "refs/heads/main"},
            {"GITHUB_REPOSITORY": "fork/life_tracing"}, {"RELEASE_COMMIT": "f" * 40},
            {"RELEASE_VERSION_NAME": "0.2.0"}, {"RELEASE_GATES": "{}"},
        ]:
            with self.subTest(changes=changes):
                self.assertEqual(self.invoke("recheck", **changes), (1, False, []))
                self.assertEqual(self.invoke("publish", **changes), (1, False, []))

    def test_signing_and_publication_recheck_even_after_initial_source_was_admitted(self):
        self.assertEqual(self.invoke("source"), (0, False, []))
        self.assertEqual(self.invoke("recheck", history=["3" * 40, SHA]), (0, False, []))
        for changes in ({"history": ["3" * 40]}, {"tag": None}, {"tag": ("f" * 40, SHA)}):
            with self.subTest(changes=changes):
                self.assertEqual(self.invoke("recheck", **changes), (1, False, []))
                result, _, operations = self.invoke("publish", **changes)
                self.assertEqual((result, operations), (1, []))

    def test_publish_invokes_remote_only_after_content_admission(self):
        self.assertEqual(self.invoke("handoff"), (1, False, []))
        self.assertFalse(self.outputs.exists())
        self.assertEqual(self.invoke("handoff", stdin=json.dumps(self.evidence)), (0, False, []))
        record = self.outputs.read_text(encoding="utf-8").removeprefix("record=").strip()
        result, client_used, operations = self.invoke("publish", VERIFIED_HANDOFF=record)
        self.assertEqual(result, 0)
        self.assertTrue(client_used)
        self.assertEqual([op for op in operations if op[0] == "upload"],
                         [("upload", 7, "LifeTracing " + TAG, BYTES)])
        for outcome in ("", "failure", "cancelled", "skipped"):
            with self.subTest(outcome=outcome):
                self.assertEqual(self.invoke("publish", VERIFICATION_OUTCOME=outcome), (1, False, []))
        self.assertEqual(self.invoke("publish", VERIFIED_HANDOFF=""), (1, False, []))
        self.apk.write_bytes(b"substituted")
        self.assertEqual(self.invoke("publish"), (1, False, []))
