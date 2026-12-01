# LifeTracing

LifeTracing is an Android application for recording, planning, and analysing personal activities. The v1 app includes Daily, reusable Activity and Sequence templates, a Library with archive management, live Timer and Stopwatch tracking, Plan, editable History with manual entry, Statistics, and Settings for appearance, language, and runtime permissions.

## Authoritative specifications

Read the relevant documents in [`docs/spec`](docs/spec) together with the [implementation clarifications](docs/spec/lifetracing_implementation_clarifications.md) before changing a feature.

- `lifetracing_product_spec_v0.16.md`
- `lifetracing_domain_model_v0.10.md`
- `lifetracing_database_schema_v0.6.md`

## Modules

- `:domain` — pure Kotlin domain models, rules, services, and fast JVM tests.
- `:data` — Android persistence boundary with Room entities, DAOs, migrations, mappers, and repositories implementing domain contracts.
- `:app` — Android app and Compose UI. It may depend on both modules but must not expose persistence entities to UI.

## Prerequisites

- JDK 21 (Gradle/Kotlin toolchain)
- Android SDK Platform 36 and build tools, configured by Android Studio or `ANDROID_HOME`. The host release-policy suite also requires Python 3.11+, Build Tools 36.0.0, and Command-line Tools 21.0.
- Git for the optional local hook

The app supports Android 8.0 (API 26) and later and targets API 36. Android targets Java 17 bytecode for runtime compatibility while builds use a JDK 21 toolchain.

## Appearance and language

The Compose UI supports System, Light, and Dark modes, accent presets, interface and text scaling, and English and Russian. See the [design references](docs/design/README.md).

## Build and verify

```powershell
.\gradlew.bat build
.\gradlew.bat :domain:test :data:testDebugUnitTest :app:testDebugUnitTest
.\gradlew.bat ktlintCheck detekt lintDebug
.\gradlew.bat coverageReport coverageVerify
.\gradlew.bat :app:assembleDebug
```

For example, run the ordinary managed-device suites on API 35 with the following tasks. The complete gate also requires the other four APIs and independent production-startup checks. See the [Android compatibility gate](docs/implementation/android_compatibility_gate.md) for the required invocations and evidence.

```powershell
.\gradlew.bat :data:pixel2Api35DebugAndroidTest :app:pixel2Api35DebugAndroidTest
```

Activate the optional fast pre-push check once per clone:

```powershell
git config core.hooksPath .githooks
```

## CI and releases

[CI](.github/workflows/ci.yml) runs on pull requests targeting `main`, pushes to `main`, manual dispatch, and reusable workflow calls. Required checks include host Python test discovery, JVM tests, ktlint, Detekt, Android lint, coverage verification, and debug assembly. CI retains coverage reports and a debug APK.

The managed-device matrix is mandatory on API 26, 31, 33, 35, and 36. Each row runs the complete data and app instrumentation suites and independent production-startup verification. The [mandatory testcase inventory](.github/scripts/instrumentation-inventory.json) pins the required cases. The [compatibility gate](docs/implementation/android_compatibility_gate.md) defines the exact-revision evidence.

`coverageVerify` delegates to Kover's native `:domain:koverVerify` task and currently enforces at least 80% domain line coverage. Future domain rules can add package, class, or branch bounds without applying a whole-project threshold to Android/Compose glue.

Ordinary development can assemble an unsigned release APK with `.\gradlew.bat :app:assembleRelease` when no release signing inputs are supplied. Production distribution uses a signed APK through [GitHub Releases](.github/workflows/release.yml). The signing job gates publication on exact-revision verification, an independent APK check, and a separately authorized protected version tag. Published releases are immutable.

The owner reports that the production key exists and the four GitHub signing secrets are provisioned. Exclusive protected secret scope and the live GitHub protections still require operational evidence. The [manual production signing readiness workflow](.github/workflows/signing-readiness.yml) verifies the actual production signer on trusted `main` and has read-only repository permissions. Production-signer readiness and publication are both **NOT RUN**. See the [release identity, runbooks, and readiness checklist](docs/implementation/android_release_identity.md). First public distribution requires separate authorization.

Android App Bundle and Google Play distribution are deferred.
