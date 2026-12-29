# Android release identity

The permanent production application ID is `com.alexandr5476.lifetracing`, the
display name is `LifeTracing`, and the approved public signing certificate
SHA-256 is `DBDD25DF42C4D01C2B1BBCD0D118D4D13A85BD13C9A0DE4B109EFF62FF3FFAF5`.
The executable authority is [release_identity.json](../../.github/scripts/release_identity.json).
Ordinary updates must preserve the application ID and signer.

The first public release is planned as a signed GitHub Release APK with
`versionName = 0.1.0`, `versionCode = 1`, and tag `v0.1.0`.
[app/build.gradle.kts](../../app/build.gradle.kts) owns both version values.
`:app:printVersionName` prints the name alone and `:app:printReleaseVersion`
supplies both values to readiness and publication. Advance `versionCode`
in reviewed source for each forward update and keep the tag equal to
`v<versionName>`.

Ordinary debug builds use `com.alexandr5476.lifetracing.debug`. The
`lifetracing.compatibility.productionStartup` Gradle property selects the isolated
debug package `com.alexandr5476.lifetracing.debug.startup`. The two packages
install separately from production. Local AAPT2 inspection confirmed both
package IDs in the respective assembled debug APKs. The isolated build
retains the production Application and launcher and disables the recovery
receiver, which stays enabled in the production APK. The owner reports no
prior public production APK and requires no migration of development
installations. Android in-place production upgrade verification is **NOT RUN**.

With all release signing inputs absent, `:app:assembleRelease` produces
`app-release-unsigned.apk` for development verification. The protected
workflows use the [candidate builder](../../.github/scripts/release_candidate.py)
and Gradle's `releaseFromEnvironment` configuration for production signing.

## Launcher artwork

The production launcher inherits its icon from the application manifest.
The default native [vector](../../app/src/main/res/drawable/ic_launcher.xml)
uses three white nodes connected along a rising diagonal on a deep-green
circle. The 48 dp canvas has a 2 dp outer margin and the white motif is
centered inside the circle. A single default drawable supplies the supported
configurations. Runtime notifications retain the previous artwork in
[`ic_runtime_notification`](../../app/src/main/res/drawable/ic_runtime_notification.xml).

- **Source geometry.** The #14543B background surrounds three white nodes
  of equal size and a continuous 3-unit connector. The outer nodes sit at
  equal distances from the center node.
- **Desktop preview.** A rendering from the vector's geometry was reviewed
  at 32, 48, and 72 pixels against light and dark backgrounds. The three
  nodes were distinguishable at each size.
- **Packaged APK.** Android Build Tools 36.0.0 `aapt2 dump badging`,
  `dump resources`, and `dump xmltree --file` inspected the assembled unsigned
  release APK. The binary manifest declares `com.alexandr5476.lifetracing`
  at `0.1.0` / `1`, `LifeTracingApplication`, and the exported
  `MainActivity` with its MAIN/LAUNCHER filter. The Activity and filter
  inherit `LifeTracing` from `string/app_name` in the default and Russian
  configurations. The application icon resolves through `drawable/ic_launcher`
  to the compiled timeline vector for all five densities reported by
  badging (160 through 640 dpi). The manifest specifies no round or
  launcher-specific override. The runtime notification drawable resolves
  separately and retains the former geometry and colors.
- **Launcher observation.** Emulator and physical-device observations are
  **NOT RUN**.

To repeat the package inspection, run `aapt2 dump badging` and
`aapt2 dump xmltree --file AndroidManifest.xml` on the release APK. Look up
the manifest's icon and label IDs with `aapt2 dump resources`, then run
`aapt2 dump xmltree --file <resolved-icon-path> <apk>`. Use the path from
the resource table because release optimization can shorten file names.

## Verify an APK

Use Python 3.11 or newer, JDK 21, and a trusted Android SDK with Build Tools
36.0.0 and Command-line Tools 21.0. Set `ANDROID_HOME` to that SDK.
Supply the expected versions from reviewed release configuration.

```sh
python3 .github/scripts/verify_release_apk.py path/to/candidate.apk --version-name 0.1.0 --version-code 1
```

The [independent verifier](../../.github/scripts/verify_release_apk.py) uses
Android's apksig and APK Analyzer resource reader to check signatures from API
26, signer identity and lineage, and the packaged manifest.
It requires an enabled `LifeTracingApplication` declaration with code enabled
and an enabled, exported `MainActivity` with a single applicable MAIN/LAUNCHER
filter. The application label and any launcher Activity or launcher filter
label override must resolve to `LifeTracing` in every packaged configuration.
The application icon must resolve to the single default `drawable/ic_launcher`
entry in the APK. The verifier checks the compiled vector's canvas, colors and
paths against the reviewed timeline artwork. It rejects a round icon, an icon
override on the launcher Activity or its MAIN/LAUNCHER filter, and any
configuration-specific variant of the drawable. A reviewed artwork change
must update the vector and these verifier expectations together.
The packaged `uses-sdk` must declare minSdk 26, the reviewed integer target
SDK (currently 36), and no maxSdk. Gradle and the verifier both read the
[reviewed target SDK setting](../../gradle/android-target-sdk.txt). A reviewed
target SDK advance updates that setting independently of the permanent package and signer.

The manifest must declare exactly one enabled, explicitly non-exported
`RuntimeDeadlineReceiver`, `RuntimeNotificationReceiver` and `RuntimeRecoveryReceiver`,
without a sender permission. Recovery must be able to match `BOOT_COMPLETED`,
`MY_PACKAGE_REPLACED`, `LOCALE_CHANGED`, `TIME_SET`,
`TIMEZONE_CHANGED`, and `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` by
action on the recovery receiver itself, without a URI or MIME-type constraint.
The isolated startup manifest disables the recovery receiver.

The verifier requires one unconditional, top-level declaration each for
`RECEIVE_BOOT_COMPLETED` and `VIBRATE` (API 26 onward),
`SCHEDULE_EXACT_ALARM` (API 31 onward), and `POST_NOTIFICATIONS` (API 33
onward). Android's recognized SDK-23 declaration forms cover the same
supported range. SDK caps, feature conditions, and duplicates fail verification.
These checks establish packaged declarations. Permission grants and broadcast
delivery still depend on the device and its settings.
[Android permission declarations](https://developer.android.com/guide/topics/manifest/uses-permission-sdk-23-element)
· [Android manifest permission parser](https://android.googlesource.com/platform/frameworks/base/+/6ea939f3bf58c47c72444cdb8aa4add2ec4a989d/core/java/android/content/pm/parsing/ParsingPackageUtils.java)

The verifier accepts one standalone APK and emits one JSON record on success. The
record names the resolved candidate path and SHA-256 of the verified bytes.
Failures exit nonzero and leave stdout without an evidence record. The verifier
uses the public identity policy, reviewed SDK setting, and candidate APK. See the
[apksigner](https://developer.android.com/tools/apksigner) and
[APK Analyzer](https://developer.android.com/tools/apkanalyzer) documentation.

This evidence establishes candidate verification. The verifier has read access
to the selected APK, public release configuration, and Android tooling.

The host suite also requires Android SDK Platform 36 and generates disposable
signers inside temporary directories that it removes on cleanup. The suite uses
no production signing credentials.

## Production signing readiness

Production signing readiness is a manual, input-free workflow for the
protected `main` branch of `Alexandr5476/life_tracing`. GitHub dispatch supplies
the exact commit and workflow identity. The source job checks out that commit, confirms membership
in the current first-parent history of canonical `main` and checks the
signing environment's selected refs and reviewer settings. It reads both
expected versions with `:app:printReleaseVersion` from that checkout. Later
reviewed version advances use the same path. [Readiness workflow](../../.github/workflows/signing-readiness.yml),
[manual workflow events](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch),
[Actions run context](https://docs.github.com/en/actions/reference/workflows-and-actions/contexts#github-context).

The exact-commit reusable compatibility CI must pass before the protected
`verify-production-signer` job can request approval. That job checks out the
admitted commit and, after deployment approval, checks live `main` membership
and protection again. Advancing `main` preserves the original checkout and
eligibility while the commit remains in its first-parent history. The job
also matches the GitHub run-attempt record and approval to the workflow,
repository, attempt, reviewed commit, environment and an eligible directly
configured reviewer. A dispatcher or rerun initiator cannot supply that approval.
[Workflow run attempt and review history](https://docs.github.com/en/rest/actions/workflow-runs#get-a-workflow-run-attempt).

Only the signing step maps the four environment secrets. The accepted
candidate builder removes its private keystore and temporary Gradle state.
The next step runs the independent production APK verifier and rechecks its
exact-file SHA-256. It removes the release output before writing the summary.
A final cleanup step covers partial build output, and the disposable
GitHub-hosted runner clears remaining build intermediates. The production
candidate stays on that runner. The job has `contents: read` and `actions: read`,
and emits no artifact or publication handoff. Compatibility CI retains its
existing debug APK and test reports. Its five API checks, mandatory testcase
inventory, and independent production-startup checks remain mandatory for
publication. [Token permissions](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#permissions),
[workflow artifact access](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts).

### Shared signing environment

Readiness requires the existing `production-release` environment with
**Selected branches and tags** and exactly two rules, branch `main` and tag
`v*.*.*`. This adds one reviewed branch to the signing boundary and keeps
one protected copy of the four GitHub signing secrets. Publication admission
accepts the original tag-only policy or the exact two-rule policy, and still
requires a new protected version tag, its live tag object and all existing
publication gates. Adding `main` to the environment grants no release write
permission to the readiness job. [Environment deployment restrictions](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments#deployment-branches-and-tags),
[typed deployment rules](https://docs.github.com/en/rest/deployments/branch-policies#list-deployment-branch-policies).

Before enabling readiness, the Controller or owner must establish and retain
the signing-scope and source/deployment evidence under **GitHub enforcement
and evidence** below. The selected refs must all be trusted before they can
expose signing credentials. Restrict creation and block updates and deletion
for every tag matched by `v*.*.*`, including names outside semantic version
syntax. Only trusted release operators may create matching tags, after
checking the exact target against reviewed first-parent `main`.
Prevent unreviewed pushes, force pushes, deletion, and
review bypass on `main`. Keep admin deployment bypass disabled and require
independent, directly configured reviewers for both ref types. Review the
workflows and code that can run with this environment as part of the
reviewed-source controls. The GitHub rules guard access independently of any
workflow condition.

The four signing names must exist only in `production-release`. Verify
name-only inventory for the environment, repository and all applicable
organization exposures. Repository or applicable organization copies
require separately authorized scope remediation with the existing key.
Keep `READINESS_SIGNING_ENABLED` unset until the evidence is established.
The workflow reads current ref protection, the selected deployment rules
and reviewer settings. Detailed rules and bypass restrictions, name-only
secret inventory, and verified exclusivity of secret scope require owner
evidence. The readiness approval covers reviewed refs and signing scope.
Immutable releases, release writer exclusion and draft or published release
state are conditions of the publication path.

### Post-merge execution and evidence

1. Merge through the reviewed `main` boundary after Controller verification.
   Confirm the source and deployment protections above. With separate
   authorization, add the exact `main` branch rule to the existing environment
   and resolve any secret-scope discrepancy. Retain the evidence for both
   allowed ref types. Set the repository variable `READINESS_SIGNING_ENABLED`
   to `true` only after verifying that boundary. Publication has a separate
   activation variable and approval contract.
2. Select `main` in **Actions → Production signing readiness → Run workflow**.
   The equivalent dispatch is
   `gh workflow run signing-readiness.yml --repo Alexandr5476/life_tracing --ref main`.
   Record the Actions run URL, current attempt and admitted commit. The source
   job prints the approval template.
3. After the required exact-commit checks pass, a designated independent
   reviewer confirms the pending `verify-production-signer` deployment and
   the external controls. Approve the `production-release` deployment in
   GitHub with the following exact comment for this run and attempt.

   ```text
   Verify signing <run-id>:<attempt> <commit-sha> reviewed-refs=verified signing-scope=verified
   ```

   Verify the live protections and use a fresh comment for every attempt.
   Publication uses a different comment and requires its own approval.
4. Record the production readiness job's successful conclusion and summary
   together. Its `production-signer-verified` record identifies the canonical
   repository, workflow, run and attempt, exact source commit, expected and
   verified versionName/versionCode, application ID and label, public signer
   certificate SHA-256, exact APK SHA-256 and independent verification result.
   Failure, skip, cancellation, or missing evidence cannot establish readiness.
   The evidence grants only signing readiness for that exact candidate.

The S3 repository implementation provides the entrypoint. Local synthetic
signing and verification passed with a disposable key and a real signed APK
fixture. Trusted production-signer execution is **NOT RUN** and production
readiness remains unverified. The integration confirmed `main` is the default
branch. Detailed deployment/ref protection and signing-secret-scope evidence
is **UNVERIFIED**. The read-only integration did not expose those settings
and the CLI requests returned HTTP 403. Activation and operational settings
require the separately authorized post-merge procedure. Publication is
**NOT RUN**.

## Tag-triggered publication

[The release workflow](../../.github/workflows/release.yml) admits a new protected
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
  on `production-release` and the exact `main` **branch** rule if readiness
  is enabled. Record directly configured trusted required reviewers who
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

## Signing key custody

The owner controls the permanent production signing key and reports that it
already exists, that both protected copies were opened and tested by signing
and verifying a challenge, and that the four GitHub signing secrets were
provisioned. These reports do not establish which GitHub scopes can expose the
secrets or provide evidence of production workflow signing.

Both copies reside on one physical disk. Disk failure, theft, or destructive
corruption could affect both copies. An independent protected backup remains
an owner-controlled obligation. Recovery must use owner-controlled backup
material and must never depend on extracting the original key from GitHub
Actions secrets.

## Release-readiness checklist

| Evidence | Current status |
| --- | --- |
| Repository implementation | Permanent identity, independent APK verification, tag admission and immutable publication, non-publishing signing readiness, and the launcher update are implemented. |
| Host policy tests | **Local PASS.** Python unittest discovery in `.github/scripts` passed 172 tests. Windows skipped one Linux runner shell test. |
| Real synthetic signed APKs | **Local PASS.** The same discovery run exercised the independent verifier with real APKs signed by disposable test keys. |
| Unsigned release assembly | **Local PASS.** `:app:assembleRelease` packaged the release APK with signing inputs absent. APK inspection confirmed the launcher identity and `apksigner verify` confirmed the APK was unsigned. |
| Actual release manifest and SDK | **Local PASS.** The verifier accepted a temporarily signed copy of the assembled release APK using a disposable certificate. The packaged manifest passed both receiver checks, all four recovery action and permission checks, minSdk 26, and targetSdk 36. |
| Required compatibility | Controller must validate the candidate revision with fast checks and all five managed-device APIs, including the mandatory data, app, and independent startup cases. Prior successes and unresolved failures retain their original scope. [Compatibility gate](android_compatibility_gate.md) |
| Trusted production signer | **NOT RUN.** After merge, retain a trusted, attributable readiness run against the approved fingerprint using the runbook above. |
| External GitHub protections | **UNVERIFIED.** Establish reviewed `main`, protected version tags, the exact shared environment rules, eligible independent reviewers, self-review and administrator bypass restrictions, and exclusive secret scope. Publication additionally requires immutable releases and writer exclusion. Keep the operation-specific activation variables disabled pending the required evidence. |
| Independent physical key backup | **Outstanding.** Both reported copies share one disk. |
| Manual and physical device | **Outstanding** as itemized below. |
| First public distribution | **Authorization outstanding.** Parent completion, merge, compatibility PASS, and signing readiness do not grant publication authority. |
| Release publication | **NOT RUN.** No release tag or GitHub Release was created or mutated in this slice. |

### Manual and physical device evidence

| Check | Evidence and remaining work |
| --- | --- |
| Android permission dialog and return | **Pending.** Existing Activity routes exercise simulated ActivityResult outcomes and installed destination resolution. Verify real permission-dialog submission and return and the exact-alarm Settings round trip on Android. [Runtime authorization evidence](android_compatibility_gate.md#runtime-authorization-s4-evidence-map) |
| Background scheduling and recovery | **Physical-device validation pending.** System-service probes cover real alarm registration/cancellation and notification lifecycle. Validate background delivery and durable recovery on a physical device. [System service evidence](android_compatibility_gate.md#system-alarm-and-notification-evidence) |
| Audible cue and physical vibration | **Physical checks pending.** The retained S1 Controller probe reached MediaPlayer start, completion, and release on APIs 26 and 33. Vibrator API probes do not establish felt output. Follow the physical cue procedure, including normal, silent, DND, and no default cue, and confirm hardware vibration. [Sound procedure](android_compatibility_gate.md#physical-audible-output-procedure) · [Runtime authorization evidence](android_compatibility_gate.md#runtime-authorization-s4-evidence-map) |
| Display/font scaling, themes, and localization | **Manual visual and physical verification pending.** The appearance matrix preserves its historical Controller passes, native input failures, and scoped repairs. Exercise real OS display/font settings, app scales, accents, themes, EN/RU and System language, process restart with retained data, orientation/IME and keyboard focus, and the DST, number, state and retry journeys. [Appearance matrix and manual protocol](localization_appearance_release_matrix.md#manual-protocol) |
| Launcher appearance | **Physical observation pending.** See the launcher inspection above for the scope of desktop and packaged evidence. |
| TalkBack and Switch Access | **Manual walkthroughs pending.** Exercise labels, state announcements, traversal, focus recovery, and native and Compose actions across the documented routes. [Daily](daily_accessibility.md) · [Start Activity](start_activity_accessibility.md) · [Plan](plan_schedule_accessibility.md) · [History](history_accessibility.md) · [Sequence](expanded_sequence_accessibility.md) |
