# Release signing

Work Alcove release APKs use the application ID `com.github.keeganwitt.workalcove`. Create a signing key dedicated to Work Alcove and keep its backup secure. Android uses the signing certificate to identify future updates.

Place the keystore in the ignored `release/` directory. Configure the ignored `release/keystore.properties` file with the matching values.

```properties
storeFile=work-alcove-release.jks
storePassword=...
keyAlias=work-alcove
keyPassword=...
```

Release packaging requires signing properties. Debug builds use the Android debug keystore.

Before publishing, verify the signed APK and record its full SHA-256 certificate fingerprint in the release notes.

```sh
apksigner verify --print-certs app-release.apk
```
