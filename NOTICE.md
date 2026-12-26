# Credits, licensing and attribution

## This project

KT VoLTE is copyright © 2026 Matthew Suhocki and is licensed under the **GNU General Public License v3.0 or later** (see `LICENSE`). The source code is available at <https://github.com/suhock/ktvolte>.

The app has to use the GPL-3.0 because its ADB client library, Kadb, depends on `spake2-java`, which is licensed under the GPL-3.0. Any APK that includes wireless pairing is therefore a combined work under the GPL-3.0.

These credits and the full text of every licence listed below are also included in the app under **About & licences**.

## Thanks: the projects this app builds on

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** by svenuks (MIT, as stated in its README). This app follows the same approach: an embedded Kadb client is paired once over wireless debugging and runs an instrumentation that adopts the shell's permission identity and calls `CarrierConfigManager.overrideConfig`. The ideas of resetting IMS for each SIM slot, guarding `Instrumentation.finish()`, and providing a Quick Settings tile also came from this project.
* **[Pixel IMS / pixel-volte-patch](https://github.com/kyujin-cho/pixel-volte-patch)** by kyujin-cho (GPL-3.0). This project was the reference for how carrier config overrides work and for the broker instrumentation, which uses `INSTR_FLAG_NO_RESTART` and the `UiAutomation` shell identity. Part of the instrumentation is adapted code (see below). It also documented that Android 17 removed `stopDelegateShellPermissionIdentity()`, and showed on a real device that retail builds reject `persistent=true`.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** by m00sfett (AGPL-3.0). This project was the reference for toggling `adb_wifi_enabled` with `WRITE_SECURE_SETTINGS`, for key expiration through `adb_allowed_connection_time`, and for how Android handles trusted networks. The code that finds the random wireless debugging port is adapted from it (see below). That code looks for loopback ports where `bind()` fails, and then confirms the right one by checking for the `CNXN → STLS` reply.

## Adapted code

| In this app | Adapted from | Licence of that part |
|---|---|---|
| `Adb.kt`: `findAdbPort()`, `speaksAdbTls()` | KeepADB, `app/src/main/java/de/hohnepeople/keepadb/selfpair/LoopbackAdbScan.java` (commit `7816e2d`) | **AGPL-3.0**. Section 13 of the GPL-3.0 allows this code to be combined with the rest of the app. Section 13 of the AGPL, which requires offering the source to users who interact with a program over a network, does not come into play because the app does not provide a network service |
| `Broker.kt`: the `onCreate()`/`start()` structure and `connectUiAutomation()` | Pixel IMS, `app/src/main/java/dev/bluehouse/enablevolte/BrokerInstrumentation.kt` (commit `9f67ef5`) | GPL-3.0, the same as this app |

Comments in the source code identify both as adapted code.

## Bundled third-party code

| Component | Version | License | Use |
|---|---|---|---|
| [Kadb](https://github.com/flyfishxu/Kadb) by flyfishxu | 2.1.5 | Apache-2.0 | On-device ADB client: pairing, TLS, shell |
| [spake2-java](https://github.com/Flyfish233/spake2-java) by Flyfish233 | 1.1.1, vendored unmodified in `third_party/spake2-java` | GPL-3.0 | SPAKE2 for ADB pairing (Kadb dependency) |
| [curve25519-elisabeth / ed25519-elisabeth](https://github.com/cryptography-cafe) by Jack Grigg | 0.1.0 | MIT (curve25519-elisabeth also contains BSD-3-Clause code from curve25519-dalek and CC0 code) | Curve arithmetic for spake2-java |
| [Bouncy Castle](https://www.bouncycastle.org/) bcprov/bcpkix/bcutil | 1.86 | MIT | Certificates for ADB TLS (Kadb dependency) |
| [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) by LSPosed | 6.2 | Apache-2.0 | Reflective access to `overrideConfig` / `resetIms` (`@SystemApi`) |
| [Okio](https://github.com/square/okio) by Square | 3.18.2 | Apache-2.0 | Kadb I/O |
| Kotlin stdlib, kotlinx.coroutines by JetBrains | 2.4.21, 1.11.0 | Apache-2.0 | Runtime |
| AndroidX annotation/core/documentfile/lifecycle/collection/arch, listenablefuture, jspecify, JetBrains annotations | various | Apache-2.0 | Transitive (Kadb) |

The licence texts are available in `app/src/main/assets/licenses/` and in the app.

## Android Open Source Project

AOSP (Apache-2.0) was the reference for the platform behaviour that this app relies on:

* The source code of `ActivityManagerService`, `ActivityThread`, `AdbDebuggingManager`, `AdbService`, `CarrierConfigManager`, and `CarrierConfigLoader` was used to verify the behaviour described in `docs/TECHNICAL.md`. It was read through the LineageOS mirror (`lineage-23.0`/`lineage-24.0`).
* Two other details came from general knowledge of AOSP and were verified on the Android 16 emulator. The first is the Settings extras `:settings:fragment_args_key` / `:settings:show_fragment_args` with the `toggle_adb_wireless` key, which open Developer options at Wireless debugging. The second is SystemUI's `WifiDebuggingActivity` ("Allow wireless debugging on this network?").

The status badge (`bg_badge.xml`, `level_good.xml`, `level_attention.xml`) and its green and yellow were copied from the banner in AOSP's Settings library (`SettingsLib`, `android16-release`). The colour values come from [Material Components for Android](https://github.com/material-components/material-components-android) (Apache-2.0).

## Material Icons

The app icon and the notification icon combine the `call` and `lte_mobiledata` icons from Google's [Material Icons](https://github.com/google/material-design-icons) (Apache-2.0).

## Research sources

The following sources explained how Android 17 hides the state of Developer options from third-party apps, so that `development_settings_enabled` and `adb_wifi_enabled` read as 0:

* [porter PR #122](https://github.com/d4rken-org/porter/pull/122): stop Android 17 QPR1 from blocking wireless Start
* [JemRec PR #24](https://github.com/jemcik/JemRec/pull/24): Android 17 hidden debugging settings
* [freeRASP issue #82](https://github.com/talsec/Free-RASP-Android/issues/82): `onAdbEnabled` not reported on Android 17 QPR3 beta
* [LADB issue #151](https://github.com/tytydraco/LADB/issues/151): "Wireless debugging is not enabled!" on Pixel 8 Pro
* [Android 17 QPR1 Developer Settings: What Changed for Apps](https://ssmapps.com/android-17-qpr1-hides-developer-options-from-apps/) (ssmapps)

This behaviour was then confirmed on a Pixel 9 Pro running Android 17 (see `docs/TEST_RESULTS.md`).
