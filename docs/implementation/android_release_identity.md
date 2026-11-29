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

This evidence establishes candidate verification only. Publication authorization
is separate. The current GitHub Release workflow does not use this verifier and
its signing and publication boundaries still require review and integration.

The host suite also requires Android SDK Platform 36 and generates disposable
signers inside temporary directories that it removes on cleanup. The suite uses
no production signing credentials.
