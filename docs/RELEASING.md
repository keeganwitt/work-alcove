# Releasing Work Alcove

Work Alcove is distributed through:

- **GitHub Releases** (direct downloads and Obtainium)
- **IzzyOnDroid** (pulls the signed APK from GitHub Releases and syncs `fastlane/metadata/android/`)
- **F-Droid** (builds from source and verifies reproducibility against the signed GitHub Release APK)

All three channels share the same application ID (`com.github.keeganwitt.workalcove`) and signing key so users can update seamlessly across channels without recreating their work profile.

## Release signing

Create a signing key dedicated to Work Alcove and keep its backup secure. Android uses the signing certificate to identify future updates.

Place the keystore in the ignored `release/` directory and configure the ignored `release/keystore.properties` file:

```properties
storeFile=work-alcove-release.jks
storePassword=...
keyAlias=work-alcove
keyPassword=...
```

Debug builds use the Android debug keystore. Unsigned release builds remain allowed by default for F-Droid's source-build pipeline; pass `-PrequireReleaseSigning=true` when building a signed release so missing credentials fail fast:

```sh
./gradlew :app:assembleRelease -PrequireReleaseSigning=true
```

## Release checklist

1. Bump `versionCode` and `versionName` in `app/build.gradle`.
2. Update `CHANGELOG.md` and add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.
3. Build the signed release APK with `-PrequireReleaseSigning=true`.
4. Verify the signed APK and record its full SHA-256 certificate fingerprint in the release notes:

```sh
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

5. Push a matching Git tag (e.g., `v1.0.0`) and publish the signed APK to GitHub Releases.
