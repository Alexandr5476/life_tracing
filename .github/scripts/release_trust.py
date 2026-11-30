"""Read-only Git and GitHub trust checks shared by production signing jobs."""

import http.client
import os
import re
import subprocess

from release_candidate import ReleaseError, read_record


REPOSITORY = "Alexandr5476/life_tracing"
GIT_REMOTE = "https://github.com/" + REPOSITORY + ".git"
PRODUCTION_ENVIRONMENT = "production-release"
MAIN_BRANCH = "main"
MAIN_REF = "refs/heads/" + MAIN_BRANCH
VERSION_TAG_RULES = frozenset({("tag", "v*.*.*")})
SIGNING_REF_RULES = VERSION_TAG_RULES | {("branch", MAIN_BRANCH)}
GIT_SHA = re.compile(r"[0-9a-f]{40}")
RUN_ATTEMPT = re.compile(r"[1-9][0-9]*:[1-9][0-9]*")


def git(*arguments):
    environment = {name: value for name, value in os.environ.items() if name != "GH_TOKEN"}
    result = subprocess.run(
        ["git", *arguments], env=environment, capture_output=True, text=True, timeout=90, check=False,
    )
    if result.returncode:
        raise ReleaseError("Could not establish Git source or remote ref")
    return result.stdout.strip()


def current_main_history(remote=GIT_REMOTE):
    # Fetch live main without changing HEAD or trusting a cached tracking ref.
    git("fetch", "--no-tags", "--no-recurse-submodules", "--refmap=", remote, MAIN_REF)
    return git("rev-list", "--first-parent", "FETCH_HEAD").splitlines()


def github_objects(value):
    if not isinstance(value, list) or any(not isinstance(row, dict) for row in value):
        raise ReleaseError("GitHub metadata is missing or malformed")
    return value


def github_id(value):
    identifier = value.get("id") if isinstance(value, dict) else None
    return identifier if type(identifier) is int and identifier > 0 else None


def required_reviewer_ids(environment):
    rules = github_objects(environment.get("protection_rules"))
    required = [rule for rule in rules if rule.get("type") == "required_reviewers"]
    if len(required) != 1 or required[0].get("prevent_self_review") is not True:
        raise ReleaseError("Production signing environment needs required reviewers and self-review prevention")
    reviewers = {
        github_id(entry.get("reviewer")) for entry in github_objects(required[0].get("reviewers"))
        if entry.get("type") == "User"
    } - {None}
    if not reviewers:
        raise ReleaseError("Production signing environment needs a directly configured required reviewer")
    return reviewers


class GitHubTrust:
    """Use only GET against the canonical repository's GitHub metadata."""

    def __init__(self, token, run_attempt):
        if not token or not RUN_ATTEMPT.fullmatch(run_attempt):
            raise ReleaseError("GitHub trust metadata token or run attempt is unavailable")
        self.token = token
        self.run_id, self.attempt = map(int, run_attempt.split(":"))
        self.run_attempt = run_attempt

    def get(self, path):
        connection = http.client.HTTPSConnection("api.github.com", timeout=60)
        try:
            connection.request("GET", f"/repos/{REPOSITORY}{path}", headers={
                "Authorization": "Bearer " + self.token,
                "Accept": "application/vnd.github+json",
                "X-GitHub-Api-Version": "2022-11-28",
                "User-Agent": "LifeTracing-release-trust",
                "Cache-Control": "no-cache",
            })
            response = connection.getresponse()
            if response.status != 200:
                raise ReleaseError(f"GitHub trust metadata request failed (HTTP {response.status})")
            return read_record(response.read().decode("utf-8"))
        except (OSError, http.client.HTTPException, ValueError):
            raise ReleaseError("GitHub trust metadata request or response failed") from None
        finally:
            connection.close()

    def require_main_protection(self):
        main = self.get("/branches/" + MAIN_BRANCH)
        if not isinstance(main, dict) or main.get("protected") is not True:
            raise ReleaseError("Current main protection could not be established")

    def signing_environment(self, allowed_rule_sets):
        path = "/environments/" + PRODUCTION_ENVIRONMENT
        environment = self.get(path)
        environment_id = github_id(environment)
        if environment_id is None or environment.get("name") != PRODUCTION_ENVIRONMENT:
            raise ReleaseError("Production signing environment could not be established")
        reviewers = required_reviewer_ids(environment)
        ref_policy = environment.get("deployment_branch_policy")
        if (
            not isinstance(ref_policy, dict) or ref_policy.get("protected_branches") is not False
            or ref_policy.get("custom_branch_policies") is not True
        ):
            raise ReleaseError("Production signing environment needs selected deployment refs")
        policies = self.get(path + "/deployment-branch-policies?per_page=100")
        if not isinstance(policies, dict) or type(policies.get("total_count")) is not int:
            raise ReleaseError("Production signing environment deployment rules are unavailable")
        rows = github_objects(policies.get("branch_policies"))
        rules = [(row.get("type"), row.get("name")) for row in rows]
        if (
            len(rules) != policies["total_count"]
            or any(not isinstance(value, str) for rule in rules for value in rule)
            or len(set(rules)) != len(rules) or frozenset(rules) not in allowed_rule_sets
        ):
            raise ReleaseError("Unexpected production signing environment deployment rules")
        return environment_id, reviewers

    def require_approval(self, environment_id, reviewers, expected_comment):
        approvals = github_objects(self.get(f"/actions/runs/{self.run_id}/approvals"))
        # GitHub exposes run-level history. The exact comment binds the review to the attempt and operation.
        matches = [
            approval for approval in approvals
            if approval.get("comment") == expected_comment
            and any(github_id(entry) == environment_id and entry.get("name") == PRODUCTION_ENVIRONMENT
                    for entry in github_objects(approval.get("environments")))
        ]
        if len(matches) != 1 or matches[0].get("state") != "approved":
            raise ReleaseError("Independent production approval for this run attempt is unavailable")
        if github_id(matches[0].get("user")) not in reviewers:
            raise ReleaseError("Production approval did not come from an eligible required reviewer")
