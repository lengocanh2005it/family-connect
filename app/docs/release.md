# Release APK

Pushing a tag such as `v1.0.0-rc1` or `v1.0.0` runs
[`.github/workflows/release.yml`](../../.github/workflows/release.yml). It builds the
`release` variant, signs it with the release keystore, checks the signature with
`apksigner verify` and attaches `familyconnect-<tag>.apk` to a GitHub Release
(`-rcN` tags are marked as pre-releases). Work plan: Section 11.4, task `W4-T2`.

## What the release build does

| Setting | Source | Notes |
|---|---|---|
| `API_BASE_URL` | `RELEASE_API_BASE_URL` (Gradle property or env) | Must start with `https://`, or the build fails. A trailing `/` is added if missing. |
| Cleartext HTTP | `src/main/res/xml/network_security_config.xml` sets `cleartextTrafficPermitted="false"` | The debug source set overrides the same resource to allow cleartext to the local API. A Network Security Config is the documented way to control cleartext on API 24+ (`usesCleartextTraffic` is being deprecated). |
| `versionName` | `APP_VERSION_NAME` | CI uses the tag without the `v`, for example `1.0.0-rc1`. |
| `versionCode` | `APP_VERSION_CODE` | CI computes `(major*10000 + minor*100 + patch)*100 + n`, where `n` is the rc number (1–98) or 99 for a final release. So `v1.0.0-rc1` is `1000001` and `v1.0.0` is `1000099`, and the final APK installs over every rc. |
| Signing | `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` | Without `ANDROID_KEYSTORE_PATH` the release APK is built unsigned (Android CI does this on every PR). |

Nothing secret is stored in git, in `gradle.properties` or in the APK.

## One-time human setup

These steps need a person; an agent must never see the keystore or its passwords.

1. **Create the release keystore** (once, on a trusted machine, JDK 17):

   ```sh
   keytool -genkeypair -keystore familyconnect-release.jks -storetype PKCS12 \
     -alias familyconnect -keyalg RSA -keysize 4096 -validity 10000
   ```

   Keep the file outside the repository. Put the file and both passwords in a password
   manager shared by two members. Losing it means a new APK can no longer update the
   installed one.

2. **Add repository secrets** (Settings → Secrets and variables → Actions → Secrets):

   | Secret | Value |
   |---|---|
   | `ANDROID_KEYSTORE_BASE64` | Output of `base64 -i familyconnect-release.jks` (macOS) or `base64 -w0 familyconnect-release.jks` (Linux) |
   | `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
   | `ANDROID_KEY_ALIAS` | `familyconnect` (or the alias you chose) |
   | `ANDROID_KEY_PASSWORD` | Key password (same as the keystore password for PKCS12) |

3. **Add a repository variable** (same page → Variables): `RELEASE_API_BASE_URL` =
   `https://<domain>/`. It is not secret; it is baked into the APK.

4. **Record the release fingerprints**:

   ```sh
   keytool -list -v -keystore familyconnect-release.jks -alias familyconnect
   ```

   - SHA-256 goes into `/.well-known/assetlinks.json` on the server (`W4-N4`).
   - SHA-1: the map currently uses MapLibre and needs no Google key. If a Google Maps
     key is added later, restrict it to package `com.familyconnect.app` with both the debug
     and the release SHA-1, and test the map on the release APK (a wrong restriction shows
     a blank map).

## Cutting a release

```sh
git switch main && git pull
git tag -a v1.0.0-rc1 -m "Release candidate 1"
git push origin v1.0.0-rc1
```

Then check the run under Actions → Release APK and the new entry under Releases.
The repository is private, so also upload the APK to a link the instructor can open
(for example a shared drive folder) and put that link in the release notes.

Testers must allow "install unknown apps" for the app that opens the APK.

## Building a signed APK locally

Use a throwaway keystore, never the real one:

```sh
keytool -genkeypair -keystore /tmp/throwaway.jks -storetype PKCS12 -alias throwaway \
  -keyalg RSA -keysize 2048 -validity 1 -storepass throwaway -keypass throwaway -dname "CN=Test"
ANDROID_KEYSTORE_PATH=/tmp/throwaway.jks ANDROID_KEYSTORE_PASSWORD=throwaway \
ANDROID_KEY_ALIAS=throwaway ANDROID_KEY_PASSWORD=throwaway \
RELEASE_API_BASE_URL=https://staging.example.org/ \
  ./gradlew :app:assembleRelease
"$ANDROID_HOME"/build-tools/<version>/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```
