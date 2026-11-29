# Android release identity

The permanent production application ID is `com.alexandr5476.lifetracing`, the
display name is `LifeTracing`, and the approved public signing certificate
SHA-256 is `DBDD25DF42C4D01C2B1BBCD0D118D4D13A85BD13C9A0DE4B109EFF62FF3FFAF5`.
The executable authority is [release_identity.json](../../.github/scripts/release_identity.json).
Ordinary updates must preserve the application ID and signer.

The first public release uses `versionName = 0.1.0` and `versionCode = 1`.
Release versions are set in [app/build.gradle.kts](../../app/build.gradle.kts).
Advance `versionCode` for each forward update. Ordinary debug builds use the
`.debug` package suffix, and the isolated production-startup build uses
`.debug.startup`. They install separately from the production package.

## Verify an APK

Use Python 3.11 or newer, JDK 21, and a trusted Android SDK with Build Tools
36.0.0 and Command-line Tools 21.0. Set `ANDROID_HOME` to that SDK.
Supply the expected versions from reviewed release configuration.

```sh
python3 .github/scripts/verify_release_apk.py path/to/candidate.apk --version-name 0.1.0 --version-code 1
```

The verifier uses Android's apksig and APK Analyzer resource reader to check
signatures from API 26, signer identity and lineage, and the packaged manifest.
It requires an enabled `LifeTracingApplication` declaration with code enabled
and an enabled, exported `MainActivity` with a single applicable MAIN/LAUNCHER
filter. The application label and any launcher Activity or launcher filter
label override must resolve to `LifeTracing` in every packaged configuration.
The production `RuntimeRecoveryReceiver` must be enabled. The isolated
startup manifest disables it.

The verifier accepts one standalone APK and emits one JSON record on success. The
record names the resolved candidate path and SHA-256 of the verified bytes.
Failures exit nonzero and leave stdout without an evidence record. The verifier
needs only the public identity policy and the candidate APK. See the
[apksigner](https://developer.android.com/tools/apksigner) and
[APK Analyzer](https://developer.android.com/tools/apkanalyzer) documentation.

This evidence establishes candidate verification. The verifier has read access
to the selected APK, public identity policy, and Android tooling.

The host suite also requires Android SDK Platform 36 and generates disposable
signers inside temporary directories that it removes on cleanup. The suite uses
no production signing credentials.

## Tag-triggered publication

[Release foundation](../../.github/workflows/release.yml) admits a new protected
`vMAJOR.MINOR.PATCH` tag push in `Alexandr5476/life_tracing`. It matches the
push payload and checked-out Actions commit to the live tag object and its
peeled commit. The commit must be on the first-parent history of `main`.
The workflow builds that commit even when `main` advances.

The existing reusable compatibility workflow uses the same Actions commit. Its
host discovery, managed-device API 26, 31, 33, 35 and 36 jobs, mandatory testcase
inventory, and production-startup checks retain their release authority. The
separate release build runs the existing JVM, coverage, lint, static analysis,
and unsigned assembly gates. `:app:printReleaseVersion` supplies both expected
values from the reviewed Gradle configuration. The release tag must match the
printed versionName exactly. Advance both release versions through normal
review, with an increased versionCode for an ordinary forward update.

The `sign-and-publish` job waits for `production-release` approval. Its admission
step verifies the upstream results, the current protected branch and
environment metadata, and GitHub's recorded review for the exact release
attempt. Each production admission fetches the current `refs/heads/main`
from the canonical GitHub repository and checks its first-parent history.
The runner keeps the admitted commit checked out. Normal advancement of
`main` preserves eligibility when the commit remains in that history. Loss of
membership, a changed or missing tag, or an unavailable lookup blocks
admission.

Only the assembly step receives `ANDROID_KEYSTORE_BASE64`,
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`.
The candidate builder decodes the keystore in a unique private runner directory
and gives Gradle the temporary path, two passwords, and alias through its
environment contract. The signing step uses disposable Gradle state and
deletes the directory at exit. Build failure is reported without Gradle's
credential-bearing diagnostics. Fully unsigned development assembly is
supported. An absent, incomplete, invalid or unusable production configuration
fails the signing job.

The next step verifies the sole `app-release.apk` with the accepted verifier.
Its step output binds the evidence to the workflow run and attempt, source
commit, tag object, and resolved APK path. The signed APK stays on the protected runner
through publication because signed-in readers can download workflow artifacts
from this public repository. GitHub grants write permission at job scope.
Only the publication job has that permission. The pre-signing admission step
uses the job token for read-only metadata requests and receives no signing
inputs. The final shell step checks the verifier's outcome and hashes the
explicit APK path against the evidence. It uploads the same byte buffer it
hashed. The standalone candidate builder and verifier have no
release mutation interface. [Workflow artifact access](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts).

The release API must successfully list releases, including drafts, before the
workflow can establish absence. Current production admission is required
before draft creation. For a new release the workflow rechecks the live tag,
creates a draft with explicit source provenance and uploads once to that draft
ID. Before publishing, it repeats production admission and compares the
current draft identity, source provenance, title, body, target and exact
asset ID and SHA-256. The last tag check precedes the publication request.
An identical retry is read-only and requires the same live tag object and
source, one immutable published release, and matching GitHub SHA-256 metadata
for its sole intended asset. A conflicting or unknown state, including a
pre-existing draft or a release missing an APK, requires operational resolution.
The workflow preserves detected partial drafts for investigation and performs
no replacement, rollback, or automatic repair. After the public request is
attempted, a failed request or post-publication check leaves public state
uncertain. Use the draft ID and tag to inspect GitHub before any retry.

## GitHub enforcement and evidence

Keep `RELEASE_PUBLICATION_ENABLED` unset until the Controller or repository
owner has verified the following controls. The variable gates execution of
this workflow. Workflow code in the repository can still reference any
repository-wide or applicable organization-wide signing secrets regardless of
that variable. GitHub's independently enforced secret scope, ref protections,
and environment review provide the trust boundary. [Deployment environments](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments),
[repository rulesets](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/available-rules-for-rulesets).

- **Signing secret scope.** Record name-only inventories for the
  `production-release` environment, repository and any applicable organization.
  The four existing signing names must be present only in the protected
  environment. If a broader copy exists, release activation and any future
  signing-readiness execution remain blocked until the owner separately
  authorizes and verifies a scope change. Preserve the approved key and input
  names. Keep secret values out of the evidence. [Secret metadata endpoints](https://docs.github.com/en/rest/actions/secrets).
- **Source and deployment protection.** Record active rules requiring review
  on `main` and preventing unreviewed pushes, force pushes, and review bypass.
  Record separate tag rules for restricted creation and for blocked updates and
  deletion. The Actions token needs no tag bypass because GitHub's release API
  can otherwise create a missing tag. Record the selected `v*.*.*` **tag** policy
  on `production-release`, directly configured trusted required reviewers who
  can verify the controls, self-review prevention, and administrator bypass
  disabled. The workflow checks the visible `main` protection flag, selected
  deployment policy, and required reviewer configuration. The administrator
  must establish the underlying branch and tag rules and bypass restrictions.
- **Immutable releases.** Before approval, retain repository settings evidence
  or an authorized read of `GET /repos/Alexandr5476/life_tracing/immutable-releases`
  returning HTTP 200 with `enabled: true`. Keep that policy enabled through
  publication. The endpoint requires Administration read access, which the
  workflow's `GITHUB_TOKEN` cannot request. A draft's `immutable` field gives
  its current state. The post-publication field confirms the result after the
  public request. [Immutable releases endpoint](https://docs.github.com/en/rest/repos/repos#check-if-immutable-releases-are-enabled-for-a-repository).
- **Release writer exclusion.** Record who can mutate releases and assets,
  including people, Apps, credentials, and other workflows. The owner must
  enforce and hold an exclusive release window from the approval until the
  release outcome is confirmed. Remove or suspend competing write access and
  automation as needed. Privileged operators must honor the window and hold
  the verified ref, environment, and immutable-release controls in place.
  Block approval if exclusion cannot be established. Actions concurrency
  serializes this workflow for the ref. GitHub supports no conditional release
  update that compares the checked draft and asset state at publication.
  Separate GET and PATCH requests leave a race against any writer outside the
  window. [Conditional requests](https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api#use-conditional-requests),
  [Managing releases](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases).

After verifying those controls and the exact reviewed tag and commit, the
designated reviewer records the following comment using GitHub's required
`production-release` deployment approval for that attempt.

```text
Admit <run-id>:<attempt> <commit-sha> <tag-object-sha> signing-scope=verified immutable-releases=enabled release-writers=excluded
```

Use the exact numeric run and attempt, checked-out commit SHA, and raw tag
object SHA. For a lightweight tag the two SHAs are equal. The initial source
job prints a comment template. For a rerun, use the current attempt number.
GitHub supplies the environment ID, reviewer ID and review outcome through
its review-history API. The workflow requires that approved record from a
currently configured required reviewer before signing and again before draft
creation and public publication. A missing, stale or inaccessible record
blocks the operation. The reviewer confirms the privileged checks with the
external evidence above. The workflow token has `actions: read` for those
GitHub records. [Deployment review history](https://docs.github.com/en/rest/actions/workflow-runs#get-the-review-history-for-a-workflow-run).

S2C1 read-only inspection found `main` marked protected and no visible rulesets
in the repository listing, including parent rulesets. The integration returned
403 for detailed branch protection and did not expose the environment or
immutable-release settings endpoints. The CLI metadata requests returned 403.
The Parent reports that the four signing names were provisioned in GitHub.
Their actual scope, the detailed ref protections, environment restrictions,
immutable-release setting and release writer exclusion still require Controller
evidence. Activation and signing readiness remain blocked pending that evidence.

Local S2C1 host discovery passed 145 tests, including the accepted signed-APK
fixtures. The focused policy tests exercised current ancestry against a
disposable Git repository and draft publication against synthetic GitHub
responses. Workflow lint passed. The Controller owns mandatory managed-device
and GitHub CI evidence.

Actual production-signer verification and actual release publication are
deferred. The two protected production-key copies are on the same physical
disk. Independent physical backup remains outstanding.
