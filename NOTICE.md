# Credits, licensing and attribution

## This project

KT VoLTE is copyright © 2026 Matthew Suhocki and licensed under the **GNU General Public
License v3.0 or later** (see `LICENSE`). The source is at <https://github.com/suhock/ktvolte>.

GPL-3.0 is required here: the ADB client library Kadb depends on `spake2-java`, which is
GPL-3.0, so any APK that contains wireless pairing is a combined work under GPL-3.0.

The app shows these credits and the full text of every licence below under **About &
licences**, so they travel with the APK.

## Thanks: the projects this app builds on

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** by svenuks. The approach this app
  follows: an embedded Kadb client paired once over wireless debugging, running an
  instrumentation that adopts the shell's permission identity and calls
  `CarrierConfigManager.overrideConfig`. Also the ideas of resetting IMS per SIM slot, guarding
  `Instrumentation.finish()`, and a Quick Settings tile. (MIT, as stated in its README.)
* **[Pixel IMS / pixel-volte-patch](https://github.com/kyujin-cho/pixel-volte-patch)** by
  kyujin-cho (GPL-3.0). The carrier-config override knowledge; the broker instrumentation with
  `INSTR_FLAG_NO_RESTART` and the `UiAutomation` shell identity, part of which is adapted code
  (below); the Android 17 removal of `stopDelegateShellPermissionIdentity()`; and the on-device
  evidence that `persistent=true` is refused on retail builds.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** by m00sfett (AGPL-3.0). Toggling
  `adb_wifi_enabled` with `WRITE_SECURE_SETTINGS`; finding the random wireless-debugging port on
  loopback with a failing `bind()` probe confirmed by the `CNXN → STLS` reply, which is adapted
  code (below); the `adb_allowed_connection_time` key expiry; and Android's trusted-network
  behaviour.

## Adapted code

| In this app | Adapted from | Licence of that part |
|---|---|---|
| `Adb.kt`: `findAdbPort()`, `speaksAdbTls()` | KeepADB, `app/src/main/java/de/hohnepeople/keepadb/selfpair/LoopbackAdbScan.java` (commit `7816e2d`) | **AGPL-3.0**. Combined with the GPL-3.0 rest of the app as GPL-3.0 section 13 allows; AGPL section 13 (offering source to users who interact with the program over a network) has nothing to apply to here, since the app offers no network service |
| `Broker.kt`: the `onCreate()`/`start()` structure and `connectUiAutomation()` | Pixel IMS, `app/src/main/java/dev/bluehouse/enablevolte/BrokerInstrumentation.kt` (commit `9f67ef5`) | GPL-3.0, the same as this app |

Both are marked as adapted code in the source.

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

The licence texts are in `app/src/main/assets/licenses/` and in the app.

## Android Open Source Project

AOSP (Apache-2.0) is the reference for the platform behaviour this app relies on:

* Read to verify the behaviour described in `docs/TECHNICAL.md`: `ActivityManagerService`,
  `ActivityThread`, `AdbDebuggingManager`, `AdbService`, `CarrierConfigManager` and
  `CarrierConfigLoader` (via the LineageOS mirror, `lineage-23.0`/`lineage-24.0`).
* Used from knowledge of AOSP and verified on the Android 16 emulator: the Settings extras
  `:settings:fragment_args_key` / `:settings:show_fragment_args` with the `toggle_adb_wireless`
  key (opening Developer options at Wireless debugging), and SystemUI's `WifiDebuggingActivity`
  ("Allow wireless debugging on this network?").

## Research sources

How Android 17 hides Developer options state from third-party apps (`development_settings_enabled`
and `adb_wifi_enabled` read as 0) was explained by:

* [porter PR #122](https://github.com/d4rken-org/porter/pull/122): stop Android 17 QPR1 from blocking wireless Start
* [JemRec PR #24](https://github.com/jemcik/JemRec/pull/24): Android 17 hidden debugging settings
* [freeRASP issue #82](https://github.com/talsec/Free-RASP-Android/issues/82): `onAdbEnabled` not reported on Android 17 QPR3 beta
* [LADB issue #151](https://github.com/tytydraco/LADB/issues/151): "Wireless debugging is not enabled!" on Pixel 8 Pro
* [Android 17 QPR1 Developer Settings: What Changed for Apps](https://ssmapps.com/android-17-qpr1-hides-developer-options-from-apps/) (ssmapps)

The behaviour was then confirmed on a Pixel 9 Pro with Android 17 (`docs/TEST_RESULTS.md`).
