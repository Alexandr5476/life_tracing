"""Admit a protected tag and publish only the independently verified APK bytes."""

import argparse
from dataclasses import dataclass
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urlencode

from release_candidate import (
    APK_NAME, FILE_SHA256, RELEASE_OUTPUT, ReleaseError, VERSION_NAME, read_record, release_version, select_candidate,
    validate_evidence, version_from_environment,
)
from verify_release_apk import production_identity


REPOSITORY = "Alexandr5476/life_tracing"
GIT_REMOTE = "https://github.com/" + REPOSITORY + ".git"
PRODUCTION_ENVIRONMENT = "production-release"
VERSION_TAG_POLICY = "v*.*.*"
GIT_SHA = re.compile(r"[0-9a-f]{40}")
RUN_ATTEMPT = re.compile(r"[1-9][0-9]*:[1-9][0-9]*")
REQUIRED_GATES = ("admit-source", "compatibility-ci", "verify-and-build")
RELEASE_ERRORS = (ReleaseError, KeyError, OSError, RuntimeError, ValueError, subprocess.SubprocessError)


@dataclass(frozen=True)
class Source:
    tag: str
    commit: str
    tag_object: str

    @property
    def provenance(self):
        return f"LifeTracing source commit {self.commit}\nLifeTracing tag object {self.tag_object}"

    def require_reviewed(self, main_history):
        if self.commit not in main_history:
            raise ReleaseError("Release commit is outside the first-parent history of protected main")

    def require_version(self, version):
        if self.tag != "v" + version.name:
            raise ReleaseError("Release tag does not match the reviewed Android versionName")

    def require_live_tag(self, lookup):
        if lookup(self.tag) != (self.tag_object, self.commit):
            raise ReleaseError("Release tag is missing or changed")


def release_source(repository, event_name, ref, sha, event, live_tag):
    if (
        repository != REPOSITORY or event_name != "push" or not ref.startswith("refs/tags/v")
        or not VERSION_NAME.fullmatch(ref.removeprefix("refs/tags/v")) or not GIT_SHA.fullmatch(sha)
    ):
        raise ReleaseError("Expected a production version tag push from the release repository")
    if (
        not isinstance(event, dict) or event.get("ref") != ref or event.get("created") is not True
        or event.get("before") != "0" * 40 or event.get("deleted") is not False
        or event.get("forced") is not False
    ):
        raise ReleaseError("Release event must be creation of the exact tag ref")
    if not live_tag or live_tag[1] != sha or event.get("after") not in live_tag:
        raise ReleaseError("Release event, live tag and checked source commit disagree")
    return Source(ref.removeprefix("refs/tags/"), sha, live_tag[0])


def require_gates(outcomes):
    if not isinstance(outcomes, dict):
        raise ReleaseError("Required upstream release jobs did not all succeed")
    for gate in REQUIRED_GATES:
        job = outcomes.get(gate)
        if not isinstance(job, dict) or job.get("result") != "success":
            raise ReleaseError(f"Required upstream job {gate} did not succeed")


def git(*arguments):
    environment = {name: value for name, value in os.environ.items() if name != "GH_TOKEN"}
    result = subprocess.run(
        ["git", *arguments], env=environment, capture_output=True, text=True, timeout=90, check=False,
    )
    if result.returncode:
        raise ReleaseError("Could not establish Git source or remote ref")
    return result.stdout.strip()


def remote_tag(tag):
    ref = "refs/tags/" + tag
    peeled = ref + "^{}"
    rows = {}
    for line in git("ls-remote", GIT_REMOTE, ref, peeled).splitlines():
        value, separator, name = line.partition("\t")
        if not separator or name not in (ref, peeled) or name in rows or not GIT_SHA.fullmatch(value):
            raise ReleaseError("Unexpected remote tag ref metadata")
        rows[name] = value
    if not rows:
        return None
    if ref not in rows:
        raise ReleaseError("Remote annotated tag is missing its tag object")
    return rows[ref], rows.get(peeled, rows[ref])


def current_source(environment):
    if environment.get("RELEASE_PUBLICATION_ENABLED") != "true" or environment.get("GITHUB_REF_PROTECTED") != "true":
        raise ReleaseError("Production release activation or GitHub ref protection is unavailable")
    ref = environment.get("GITHUB_REF", "")
    tag = ref.removeprefix("refs/tags/v")
    if not VERSION_NAME.fullmatch(tag):
        raise ReleaseError("Expected a production version tag ref")
    event = read_record(Path(environment["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
    source = release_source(
        environment.get("GITHUB_REPOSITORY"), environment.get("GITHUB_EVENT_NAME"), ref,
        environment.get("GITHUB_SHA", ""), event, remote_tag("v" + tag),
    )
    if git("rev-parse", "HEAD") != source.commit:
        raise ReleaseError("Release checkout differs from the event commit")
    return source


def current_main_history():
    # Fetch only live main. Do not change HEAD or use a cached origin/main.
    git("fetch", "--no-tags", "--no-recurse-submodules", "--refmap=", GIT_REMOTE, "refs/heads/main")
    return git("rev-list", "--first-parent", "FETCH_HEAD").splitlines()


def approval_comment(source, run_attempt):
    return (f"Admit {run_attempt} {source.commit} {source.tag_object} "
            "signing-scope=verified immutable-releases=enabled release-writers=excluded")


def handoff_context(source, run_attempt):
    return {
        "tag": source.tag, "sourceCommit": source.commit, "tagObject": source.tag_object,
        "runAttempt": run_attempt,
    }


def handoff_record(source, run_attempt, evidence):
    return json.dumps(handoff_context(source, run_attempt) | {"evidence": evidence}, separators=(",", ":"))


def validate_handoff(source, version, run_attempt, path, text):
    record = read_record(text)
    if not RUN_ATTEMPT.fullmatch(run_attempt) or not isinstance(record, dict):
        raise ReleaseError("APK handoff does not match this release run and source")
    evidence = record.pop("evidence", None)
    if record != handoff_context(source, run_attempt):
        raise ReleaseError("APK handoff does not match this release run and source")
    return validate_evidence(evidence, str(path), version)


def admit_bytes(directory, version, source, run_attempt, text):
    path = select_candidate(directory)
    digest = validate_handoff(source, version, run_attempt, path, text)
    # Upload the same byte buffer checked here. Publication never reopens the path.
    content = path.read_bytes()
    if hashlib.sha256(content).hexdigest() != digest:
        raise ReleaseError("Publication APK SHA-256 differs from verification evidence")
    return content


def github_request(token, method, path, status, body=None, *, upload=False):
    host = "uploads.github.com" if upload else "api.github.com"
    connection = http.client.HTTPSConnection(host, timeout=60)
    try:
        connection.request(method, f"/repos/{REPOSITORY}{path}", body, headers={
            "Authorization": "Bearer " + token,
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "LifeTracing-release",
            "Content-Type": "application/vnd.android.package-archive" if upload else "application/json",
            "Cache-Control": "no-cache",
        })
        response = connection.getresponse()
        if response.status != status:
            raise ReleaseError(f"GitHub {method} request failed (HTTP {response.status})")
        return read_record(response.read().decode("utf-8")), response.getheader("Link", "")
    except (OSError, http.client.HTTPException, ValueError):
        raise ReleaseError(f"GitHub {method} request or response failed") from None
    finally:
        connection.close()


def github_objects(value):
    if not isinstance(value, list) or any(not isinstance(row, dict) for row in value):
        raise ReleaseError("GitHub metadata is missing or malformed")
    return value


class GitHubReleaseAdmission:
    """Read GitHub's protection and review records. Only external reviewers can approve."""

    def __init__(self, token, run_attempt):
        if not token or not RUN_ATTEMPT.fullmatch(run_attempt):
            raise ReleaseError("GitHub trust metadata token or run attempt is unavailable")
        self.token = token
        self.run_attempt = run_attempt

    def get(self, path):
        return github_request(self.token, "GET", path, 200)[0]

    def require(self, source):
        main = self.get("/branches/main")
        if not isinstance(main, dict) or main.get("protected") is not True:
            raise ReleaseError("Current main protection could not be established")
        source.require_reviewed(current_main_history())

        environment_path = "/environments/" + PRODUCTION_ENVIRONMENT
        environment = self.get(environment_path)
        if not isinstance(environment, dict) or environment.get("name") != PRODUCTION_ENVIRONMENT:
            raise ReleaseError("Production release environment could not be established")
        environment_id = environment.get("id")
        if type(environment_id) is not int or environment_id < 1:
            raise ReleaseError("Production release environment ID is unavailable")
        reviewers = required_reviewer_ids(environment)
        ref_policy = environment.get("deployment_branch_policy")
        if (
            not isinstance(ref_policy, dict) or ref_policy.get("protected_branches") is not False
            or ref_policy.get("custom_branch_policies") is not True
        ):
            raise ReleaseError("Production release environment needs selected version tags")
        policies = self.get(environment_path + "/deployment-branch-policies?per_page=100")
        if (
            not isinstance(policies, dict) or type(policies.get("total_count")) is not int
            or policies["total_count"] != 1
        ):
            raise ReleaseError("Production release environment needs a version-tag-only deployment policy")
        rows = github_objects(policies.get("branch_policies"))
        if len(rows) != 1 or rows[0].get("type") != "tag" or rows[0].get("name") != VERSION_TAG_POLICY:
            raise ReleaseError("Production release environment needs a version-tag-only deployment policy")

        run_id = self.run_attempt.split(":")[0]
        approvals = github_objects(self.get(f"/actions/runs/{run_id}/approvals"))
        expected_comment = approval_comment(source, self.run_attempt)
        # The comment binds GitHub's run-level review history to a single attempt.
        # It records the required reviewer's external checks; it does not read admin settings.
        matches = [
            approval for approval in approvals
            if approval.get("comment") == expected_comment
            and any(entry.get("id") == environment_id and entry.get("name") == PRODUCTION_ENVIRONMENT
                    for entry in github_objects(approval.get("environments")))
        ]
        if len(matches) != 1 or matches[0].get("state") != "approved":
            raise ReleaseError("Independent production approval for this run attempt is unavailable")
        reviewer = matches[0].get("user")
        reviewer_id = reviewer.get("id") if isinstance(reviewer, dict) else None
        if type(reviewer_id) is not int or reviewer_id not in reviewers:
            raise ReleaseError("Production approval did not come from a configured required reviewer")


def required_reviewer_ids(environment):
    rules = github_objects(environment.get("protection_rules"))
    required = [rule for rule in rules if rule.get("type") == "required_reviewers"]
    if len(required) != 1 or required[0].get("prevent_self_review") is not True:
        raise ReleaseError("Production release environment needs required reviewers and self-review prevention")
    reviewers = set()
    for entry in github_objects(required[0].get("reviewers")):
        reviewer = entry.get("reviewer")
        if entry.get("type") == "User" and isinstance(reviewer, dict) and type(reviewer.get("id")) is int:
            reviewers.add(reviewer["id"])
    if not reviewers:
        raise ReleaseError("Production release environment needs a directly configured required reviewer")
    return reviewers


class GitHubReleases:
    """Only the repository's Releases API and its matching asset upload endpoint."""

    def __init__(self, token):
        if not token:
            raise ReleaseError("GitHub publication token is unavailable")
        self.token = token

    @staticmethod
    def tag(tag):
        return remote_tag(tag)

    def request(self, method, path, status, body=None, *, upload=False):
        return github_request(self.token, method, f"/releases{path}", status, body, upload=upload)

    def list_rows(self, path):
        page = 1
        while True:
            rows, links = self.request("GET", f"{path}?per_page=100&page={page}", 200)
            yield from github_objects(rows)
            if 'rel="next"' not in links:
                return
            page += 1

    def releases(self, tag):
        releases = []
        for row in self.list_rows(""):
            name = row.get("tag_name")
            if not isinstance(name, str):
                raise ReleaseError("Release listing lacks tag identity")
            if name.casefold() == tag.casefold():
                releases.append(row)
        return releases

    def assets(self, release_id):
        return list(self.list_rows(f"/{release_id}/assets"))

    def create_draft(self, source):
        return self.request("POST", "", 201, json.dumps({
            "tag_name": source.tag, "target_commitish": source.commit, "draft": True, "prerelease": False,
            "generate_release_notes": True, "body": source.provenance,
        }))[0]

    def upload(self, release_id, label, content):
        query = urlencode({"name": APK_NAME, "label": label})
        return self.request("POST", f"/{release_id}/assets?{query}", 201, content, upload=True)[0]

    def publish_draft(self, release_id):
        print(f"Sending the public publication request for draft {release_id}.", flush=True)
        return self.request("PATCH", f"/{release_id}", 200, json.dumps({"draft": False}))[0]


def release_id(release, source, *, draft):
    if not isinstance(release, dict):
        raise ReleaseError("Release response did not include release metadata")
    body = release.get("body")
    if not isinstance(body, str) or not body.startswith("LifeTracing source commit "):
        raise ReleaseError("Release source provenance is unavailable")
    if release.get("tag_name") != source.tag or "\n".join(body.splitlines()[:2]) != source.provenance:
        raise ReleaseError("Release tag or source provenance conflicts with the admitted source")
    if (
        release.get("draft") is not draft or release.get("prerelease") is not False
        or release.get("immutable") is not (not draft)
        or type(release.get("id")) is not int or release["id"] < 1
    ):
        raise ReleaseError("Release metadata or immutable state is inconsistent")
    return release["id"]


def asset_id(assets, label, content_size, digest):
    if not assets:
        raise ReleaseError("Release is missing its intended APK asset")
    if len(assets) != 1:
        raise ReleaseError("Release asset inventory is ambiguous")
    asset = assets[0]
    if not isinstance(asset, dict):
        raise ReleaseError("Release asset metadata is unavailable")
    if asset.get("name") != APK_NAME or asset.get("label") != label or asset.get("state") != "uploaded":
        raise ReleaseError("Release has an unexpected or incomplete APK asset")
    remote_digest = asset.get("digest")
    if (
        not isinstance(remote_digest, str) or not remote_digest.startswith("sha256:")
        or not FILE_SHA256.fullmatch(remote_digest.removeprefix("sha256:"))
    ):
        raise ReleaseError("Release APK SHA-256 equivalence could not be established")
    if remote_digest != "sha256:" + digest:
        raise ReleaseError("Release APK bytes conflict with the verified APK")
    if (
        type(asset.get("id")) is not int or asset["id"] < 1 or type(asset.get("size")) is not int
        or asset["size"] != content_size
    ):
        raise ReleaseError("Release asset metadata is inconsistent")
    return asset["id"]


def publish_verified(remote, source, application_label, content, require_admission):
    label = f"{application_label} {source.tag}"
    digest = hashlib.sha256(content).hexdigest()
    require_admission()
    source.require_live_tag(remote.tag)
    releases = remote.releases(source.tag)
    if releases:
        if len(releases) != 1 or releases[0].get("draft") is True:
            raise ReleaseError("Existing draft or ambiguous release requires operational resolution")
        identifier = release_id(releases[0], source, draft=False)
        asset_id(remote.assets(identifier), label, len(content), digest)
        source.require_live_tag(remote.tag)
        return "existing"

    # Only a successful listing that includes drafts can establish absence.
    source.require_live_tag(remote.tag)
    try:
        draft = remote.create_draft(source)
        identifier = release_id(draft, source, draft=True)
    except RELEASE_ERRORS as error:
        raise ReleaseError(f"Draft creation may have occurred for {source.tag}. {error}") from None
    try:
        require_current_draft(remote, source, identifier, draft)
        if remote.assets(identifier):
            raise ReleaseError("New draft already has assets")
        source.require_live_tag(remote.tag)
        uploaded = asset_id([remote.upload(identifier, label, content)], label, len(content), digest)

        require_admission()
        require_current_draft(remote, source, identifier, draft)
        if asset_id(remote.assets(identifier), label, len(content), digest) != uploaded:
            raise ReleaseError("Draft APK asset identity changed before publication")
        source.require_live_tag(remote.tag)
    except RELEASE_ERRORS as error:
        raise ReleaseError(f"Draft {identifier} may remain with uploaded assets. {error}") from None

    # GitHub has no conditional publish against this checked draft/asset state.
    # The required review confirms exclusion of other writers through publication.
    try:
        if release_id(remote.publish_draft(identifier), source, draft=False) != identifier:
            raise ReleaseError("Unexpected published release ID")
        source.require_live_tag(remote.tag)
        if asset_id(remote.assets(identifier), label, len(content), digest) != uploaded:
            raise ReleaseError("Published APK asset identity did not match the verified upload")
    except RELEASE_ERRORS as error:
        raise ReleaseError(f"Public publication may already have occurred for draft {identifier}. {error}") from None
    return "published"


def require_current_draft(remote, source, identifier, draft):
    releases = remote.releases(source.tag)
    if len(releases) != 1 or release_id(releases[0], source, draft=True) != identifier:
        raise ReleaseError("Concurrent release state change detected")
    if any(releases[0].get(field) != draft.get(field) for field in ("name", "body", "target_commitish")):
        raise ReleaseError("Draft release metadata changed before publication")


def output(**fields):
    with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as stream:
        for name, value in fields.items():
            print(f"{name}={value}", file=stream)


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("operation", choices=("source", "version", "recheck", "handoff", "publish"))
    args = parser.parse_args()
    environment = os.environ
    try:
        source = current_source(environment)
        if args.operation == "source":
            source.require_reviewed(current_main_history())
            output(commit=source.commit, tag_object=source.tag_object)
            run_attempt = environment["GITHUB_RUN_ID"] + ":" + environment["GITHUB_RUN_ATTEMPT"]
            print("Required reviewer comment template. Use only after verifying the external controls.")
            print(approval_comment(source, run_attempt))
            return 0
        if source.commit != environment.get("RELEASE_COMMIT") or source.tag_object != environment.get("RELEASE_TAG_OBJECT"):
            raise ReleaseError("Release source differs from the upstream admission")
        if args.operation == "version":
            version = release_version(sys.stdin.read())
            source.require_version(version)
            output(name=version.name, code=version.code)
            return 0
        version = version_from_environment(environment)
        source.require_version(version)
        require_gates(read_record(environment.get("RELEASE_GATES", "")))
        run_attempt = environment["GITHUB_RUN_ID"] + ":" + environment["GITHUB_RUN_ATTEMPT"]
        if args.operation == "recheck":
            admission = GitHubReleaseAdmission(environment.get("GH_TOKEN"), run_attempt)
            admission.require(source)
            source.require_live_tag(remote_tag)
            return 0
        if args.operation == "handoff":
            record = handoff_record(source, run_attempt, read_record(sys.stdin.read()))
            validate_handoff(source, version, run_attempt, select_candidate(RELEASE_OUTPUT), record)
            output(record=record)
            return 0
        if environment.get("VERIFICATION_OUTCOME") != "success":
            raise ReleaseError("Independent verification step did not succeed")
        content = admit_bytes(RELEASE_OUTPUT, version, source, run_attempt, environment.get("VERIFIED_HANDOFF", ""))
        token = environment.get("GH_TOKEN")
        admission = GitHubReleaseAdmission(token, run_attempt)
        result = publish_verified(GitHubReleases(token), source, production_identity().application_label, content,
                                  lambda: admission.require(source))
        print("Published immutable release." if result == "published" else "Identical immutable release already exists.")
    except RELEASE_ERRORS as error:
        print(f"Release {args.operation} failed. {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
