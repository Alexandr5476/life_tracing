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

The `sign-and-publish` job waits for `production-release` approval and rechecks
the successful upstream jobs and source before using the four existing signing
inputs. Only the assembly step receives `ANDROID_KEYSTORE_BASE64`,
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`.
The candidate builder decodes the keystore in a unique private runner directory
and gives Gradle the temporary path, two passwords, and alias through its
environment contract. The signing step uses disposable Gradle state and
deletes the directory at exit. Build failure is reported without Gradle's
credential-bearing diagnostics. Fully unsigned development assembly is
supported. An absent, incomplete, invalid or unusable production configuration
fails the signing job.

The next step verifies the sole `app-release.apk` with the accepted verifier.
Its step output binds the evidence to the workflow run and attempt, source commit, tag
object, and resolved APK path. The signed APK stays on the protected runner
through publication because signed-in readers can download workflow artifacts
from this public repository. GitHub grants write permission at job scope.
Only the publication job has that permission, and only its final shell step
maps the publication token. That step checks the verifier's outcome and
hashes the explicit APK path against the evidence. It uploads the same byte
buffer it hashed. The standalone candidate builder and verifier have no
release mutation interface. [Workflow artifact access](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts).

The release API must successfully list releases, including drafts, before the
workflow can establish absence. For a new release it rechecks the live tag,
creates a draft with explicit source provenance, uploads once to that draft ID,
and checks the returned and listed asset SHA-256 before publishing the draft.
An identical retry is read-only and requires the same live tag object and
source, one immutable published release, and matching GitHub SHA-256 metadata
for its sole intended asset. A conflicting or unknown state, including a
pre-existing draft or a release missing an APK, requires operational resolution.
The workflow rechecks release and tag state around writes and fails on API
errors and conflicts. Detected partial drafts are preserved for investigation.
There is no asset replacement or automatic draft recovery.

## GitHub enforcement and evidence

Keep `RELEASE_PUBLICATION_ENABLED` unset until the Controller has evidence of
the following GitHub settings. The variable is a release activation switch.
GitHub's independently enforced rules and environment approvals provide the
trust boundary. [Deployment environments](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments),
[repository rulesets](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-rulesets/available-rules-for-rulesets).

- Require reviewed changes on `main`, including the workflow, signing and
  verifier code. Prevent unreviewed pushes, force pushes and review bypass.
- Restrict creation of matching version tags to designated release operators.
  Use a separate active rule for updates and deletion so the creation
  allowance grants neither. The Actions publication token must have no tag
  creation, update or deletion bypass. GitHub's release API can otherwise
  create a missing tag between ref verification and release creation.
- Preconfigure `production-release` for matching version tags only, with
  required reviewers, prevention of self-review, and administrator bypass
  disabled. Reviewers approve the exact run and commit after checking its
  reviewed source and current tag. Signing secret names must resolve only
  in this protected environment. Repository-wide or organization-wide copies
  would remain available to other workflow code. If that scope is observed,
  keep release disabled and surface it to the Controller for separate
  operational authorization.
- Enable GitHub immutable releases and verify that setting before approving
  publication. Restrict release writers to trusted operators and automation.
  Keep external writers off the version's draft during the publication
  operation. Actions concurrency serializes this workflow by ref. GitHub's
  draft asset checks and publication call are separate API operations, and
  the repository setting freezes assets and the tag when published.
  [Managing releases](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases).

S2 inspected read-only GitHub metadata. GitHub reported a protected `main`.
The visible repository ruleset list was empty and the integration was denied
access to detailed branch protection. Environment restrictions, secret scope,
tag rules and immutable-release settings still require Controller evidence.
Local S2 checks passed host unittest discovery with the disposable signed-APK
fixtures, the focused publication policy tests, workflow lint, and unsigned
release and debug assembly. Packaged identity checks confirmed the production,
debug, and isolated startup package IDs. A Gradle invocation with a partial
synthetic signing environment failed at configuration as intended. The
Controller owns the mandatory managed-device and GitHub CI evidence.

Actual production-signer verification and actual release publication are
deferred. The two protected production-key copies are on the same physical
disk. Independent physical backup remains outstanding.
