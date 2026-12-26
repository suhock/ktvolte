# Reproducible build

To build the app, you need JDK 17 or later (OpenJDK 21 was used for development) and the Android SDK with platform `android-37` (compileSdk 37; minor version 37.2 was used) and build-tools 36. You also need network access to Google Maven and Maven Central. JitPack is not needed because `spake2-java` is included in the repository.

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew testDebugUnitTest :spake2:test lintDebug assembleDebug   # tests, lint, debug APK
```

The build uses these pinned versions: Gradle 9.9.4 (wrapper, distribution SHA-256 `b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b`), Android Gradle Plugin 9.5.3, Kotlin 2.4.21 (Kadb 2.1.5 is compiled with Kotlin 2.4), Kadb 2.1.5, HiddenApiBypass 6.2, and kotlinx-coroutines 1.11.0.

Debug builds also add a **Preview** icon to the launcher. It opens the main screen with made-up states, so you can check how each one looks without a KT SIM.

## Dependency verification

Gradle checks every plugin and library it downloads against the SHA-256 checksums in `gradle/verification-metadata.xml`. It checks the Gradle distribution itself against `distributionSha256Sum` in `gradle/wrapper/gradle-wrapper.properties`. After you change a dependency, a plugin, or the Gradle version, regenerate the metadata file and review the changes:

```sh
./gradlew --write-verification-metadata sha256 \
        testDebugUnitTest :spake2:test lintDebug assembleDebug assembleRelease spotlessCheck
```

## Release APK

The release build must be signed, and every update must be signed with the same key. The instrumentation must also have the same signature as the app, but it is part of the same APK, so this happens automatically.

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

Git ignores `release.keystore` and `keystore.properties`, so make sure to back them up. Without them, you can't install an update over the existing app. You would have to uninstall the app, reinstall it, and go through pairing and setup again.

Release builds are not debuggable. This is important because any ADB host could use `run-as` on a debuggable build to access the app's data and use its paired key.

## Publishing a release

When you push a `v<versionName>` tag, `.github/workflows/release.yml` builds the signed APK on GitHub and publishes it as a release:

```sh
git tag v1.1.0 && git push origin v1.1.0
```

The tag must match `versionName` in `app/build.gradle.kts`, and `CHANGELOG.md` must have an entry for that version, which is used as the release notes. The release includes `KtVolte-<version>.apk` and its `.sha256` file. If you run the workflow manually (Actions → Release → Run workflow), it builds the same files and saves them as a workflow artifact, but does not publish a release.

The workflow needs three repository secrets to sign the APK:

```sh
base64 -w0 release.keystore | gh secret set KEYSTORE_BASE64
gh secret set KEYSTORE_PASSWORD   # storePassword from keystore.properties
gh secret set KEY_PASSWORD        # keyPassword from keystore.properties
```

## Install

```sh
adb install app/build/outputs/apk/release/app-release.apk
```

You can also copy the APK to the phone and open it there. You will need to allow your file manager to "Install unknown apps". Play Protect may warn you that the developer is unknown. If it does, follow the instructions on the screen.
