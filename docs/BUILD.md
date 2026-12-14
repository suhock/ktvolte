# Reproducible build

Requirements: JDK 17+ (built with OpenJDK 21), Android SDK with platform `android-37`
(compileSdk 37, minor 37.2 used) and build-tools 36. Network access to Google Maven and Maven
Central; no JitPack is needed, because `spake2-java` is vendored.

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew testDebugUnitTest :spake2:test lintDebug assembleDebug   # tests, lint, debug APK
```

Pinned toolchain: Gradle 9.9.4 (wrapper, distribution SHA-256
`b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b`), Android Gradle Plugin
9.5.3, Kotlin 2.4.21 (Kadb 2.1.5 is compiled with Kotlin 2.4), Kadb 2.1.5, HiddenApiBypass 6.2,
kotlinx-coroutines 1.11.0.

## Release APK

The release build must be signed. Updates must keep the same key, and the instrumentation
needs the same signature as the app; it is the same APK, so this is automatic.

```sh
keytool -genkeypair -keystore release.keystore -storetype PKCS12 -alias ktvolte \
        -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=KT VoLTE"
cat > keystore.properties <<EOF
storeFile=release.keystore
storePassword=...
keyAlias=ktvolte
keyPassword=...
EOF
./gradlew assembleRelease
# → app/build/outputs/apk/release/app-release.apk
```

`release.keystore` and `keystore.properties` are git-ignored. Back them up: without them you
cannot install an update over the existing app. Uninstalling and reinstalling means pairing
and the one-time setup again.

Release builds are not debuggable, which matters: on a debuggable build, any ADB host could
`run-as` the app and use its paired key.

## Publishing a release

`.github/workflows/release.yml` builds the signed APK on GitHub and publishes it as a release
when a `v<versionName>` tag is pushed:

```sh
git tag v1.0.9 && git push origin v1.0.9
```

The tag must match `versionName` in `app/build.gradle.kts`. The release carries
`KtVolte-<version>.apk` and its `.sha256`. Running the workflow by hand (Actions → Release →
Run workflow) builds the same files as a workflow artifact and publishes nothing.

The workflow signs with three repository secrets:

```sh
base64 -w0 release.keystore | gh secret set KEYSTORE_BASE64
gh secret set KEYSTORE_PASSWORD   # storePassword from keystore.properties
gh secret set KEY_PASSWORD        # keyPassword from keystore.properties
```

## Install

```sh
adb install app/build/outputs/apk/release/app-release.apk
```

You can also copy the APK to the phone and open it (allow "Install unknown apps" for your file
manager). Play Protect may show a warning for an unknown developer; follow its prompts, which
the app does not bypass.
