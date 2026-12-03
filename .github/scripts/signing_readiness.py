"""Admit and verify a production signing readiness run without publication authority."""

import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

from release_candidate import (
    RELEASE_OUTPUT, ReleaseError, read_record, release_version, verify_candidate,
)
from release_trust import (
    GIT_SHA, MAIN_BRANCH, MAIN_REF, REPOSITORY, RUN_ATTEMPT, SIGNING_REF_RULES, GitHubTrust,
    current_main_history, git, github_id,
)


WORKFLOW = ".github/workflows/signing-readiness.yml"
REQUIRED_JOBS = ("admit-source", "compatibility-ci")


def canonical_repository(value):
    return isinstance(value, dict) and value.get("full_name") == REPOSITORY and value.get("fork") is False


@dataclass(frozen=True)
class ReadinessRun:
    commit: str
    run_attempt: str

    @property
    def approval_comment(self):
        return f"Verify signing {self.run_attempt} {self.commit} reviewed-refs=verified signing-scope=verified"

    def require_reviewed(self, history):
        if self.commit not in history:
            raise ReleaseError("Readiness commit is outside the first-parent history of protected main")


def current_run(environment):
    if environment.get("READINESS_SIGNING_ENABLED") != "true":
        raise ReleaseError("Production signing readiness activation is unavailable")
    commit = environment.get("GITHUB_SHA", "")
    run_attempt = environment.get("GITHUB_RUN_ID", "") + ":" + environment.get("GITHUB_RUN_ATTEMPT", "")
    if (
        environment.get("GITHUB_REPOSITORY") != REPOSITORY
        or environment.get("GITHUB_EVENT_NAME") != "workflow_dispatch"
        or environment.get("GITHUB_REF") != MAIN_REF or environment.get("GITHUB_REF_PROTECTED") != "true"
        or not GIT_SHA.fullmatch(commit) or not RUN_ATTEMPT.fullmatch(run_attempt)
        or environment.get("GITHUB_WORKFLOW_REF") != f"{REPOSITORY}/{WORKFLOW}@{MAIN_REF}"
        or environment.get("GITHUB_WORKFLOW_SHA") != commit
    ):
        raise ReleaseError("Expected a manual signing readiness run from the canonical protected main branch")
    event = read_record(Path(environment["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
    if (
        not isinstance(event, dict) or event.get("ref") not in (MAIN_BRANCH, MAIN_REF)
        or not canonical_repository(event.get("repository")) or event.get("inputs") not in (None, {})
    ):
        raise ReleaseError("Readiness event does not identify the canonical main branch without inputs")
    if git("rev-parse", "HEAD") != commit:
        raise ReleaseError("Readiness checkout differs from the event commit")
    return ReadinessRun(commit, run_attempt)


def require_upstream(run, environment):
    jobs = read_record(environment.get("READINESS_JOBS", ""))
    for name in REQUIRED_JOBS:
        job = jobs.get(name) if isinstance(jobs, dict) else None
        if not isinstance(job, dict) or job.get("result") != "success":
            raise ReleaseError(f"Required readiness job {name} did not succeed")
    source = jobs["admit-source"].get("outputs")
    if not isinstance(source, dict) or source.get("commit") != run.commit:
        raise ReleaseError("Current checkout differs from the upstream readiness admission")
    name, code = source.get("version_name"), source.get("version_code")
    if not isinstance(name, str) or not isinstance(code, str):
        raise ReleaseError("Reviewed Android version metadata is unavailable")
    return release_version(f"{name}\n{code}")


def require_admission(trust, run, *, approved):
    trust.require_main_protection()
    run.require_reviewed(current_main_history())
    environment_id, reviewers = trust.signing_environment({SIGNING_REF_RULES})
    if approved:
        record = trust.get(f"/actions/runs/{trust.run_id}/attempts/{trust.attempt}")
        if (
            github_id(record) != trust.run_id or type(record.get("run_attempt")) is not int
            or record["run_attempt"] != trust.attempt or record.get("head_sha") != run.commit
            or record.get("head_branch") != MAIN_BRANCH or record.get("event") != "workflow_dispatch"
            or record.get("path") not in (WORKFLOW, f"{WORKFLOW}@{MAIN_BRANCH}", f"{WORKFLOW}@{MAIN_REF}")
            or not canonical_repository(record.get("repository"))
            or not canonical_repository(record.get("head_repository"))
        ):
            raise ReleaseError("GitHub run metadata disagrees with the admitted readiness execution")
        actors = {github_id(record.get(key)) for key in ("actor", "triggering_actor")}
        if None in actors:
            raise ReleaseError("GitHub readiness run actor metadata is unavailable")
        trust.require_approval(environment_id, reviewers - actors, run.approval_comment)


def verify_and_clean(output, version):
    try:
        return verify_candidate(output, version)
    finally:
        if output.is_symlink():
            output.unlink()
        elif output.exists():
            shutil.rmtree(output)


def report(run, version, evidence, summary):
    record = {
        "operation": "production-signing-readiness",
        "verification": "production-signer-verified",
        "repository": REPOSITORY,
        "workflow": WORKFLOW,
        "runAttempt": run.run_attempt,
        "sourceCommit": run.commit,
        "expectedVersionName": version.name,
        "expectedVersionCode": version.code,
        **{field: evidence[field] for field in (
            "verified", "versionName", "versionCode", "applicationId", "applicationLabel",
            "signerCertificateSha256", "sha256",
        )},
    }
    with summary.open("a", encoding="utf-8") as stream:
        print("## Production signing readiness", file=stream)
        print("```json", json.dumps(record, indent=2), "```", sep="\n", file=stream)
    print(json.dumps(record, separators=(",", ":")))


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("operation", choices=("source", "version", "recheck", "verify"))
    operation = parser.parse_args().operation
    environment = os.environ
    try:
        run = current_run(environment)
        if operation == "version":
            version = release_version(sys.stdin.read())
            with Path(environment["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as stream:
                print(f"version_name={version.name}\nversion_code={version.code}", file=stream)
            return 0
        if operation == "source":
            trust = GitHubTrust(environment.get("GH_TOKEN"), run.run_attempt)
            require_admission(trust, run, approved=False)
            with Path(environment["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as stream:
                print(f"commit={run.commit}", file=stream)
            print("Required reviewer comment template. Use only after verifying the external controls.")
            print(run.approval_comment)
            return 0
        version = require_upstream(run, environment)
        if operation == "recheck":
            trust = GitHubTrust(environment.get("GH_TOKEN"), run.run_attempt)
            require_admission(trust, run, approved=True)
        else:
            if environment.get("READINESS_SIGNING_OUTCOME") != "success":
                raise ReleaseError("Production signing step did not succeed")
            evidence = verify_and_clean(RELEASE_OUTPUT, version)
            report(run, version, evidence, Path(environment["GITHUB_STEP_SUMMARY"]))
    except (ReleaseError, KeyError, OSError, RuntimeError, ValueError, subprocess.SubprocessError) as error:
        print(f"Readiness {operation} failed. {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
