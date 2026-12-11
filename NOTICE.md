# Licensing and attribution

## This project

KT VoLTE is licensed under the **GNU General Public License v3.0 or later** (see `LICENSE`).

GPL-3.0 is not optional here. The ADB client library Kadb depends on `spake2-java`, which is
GPL-3.0, so any APK that contains wireless pairing is a combined work under GPL-3.0. Kadb itself
is Apache-2.0 and the other dependencies are permissive; Apache-2.0 is compatible with GPL-3.0.

All application code in `app/src` was written for this project. No code was copied from the
reference projects below; their techniques were studied and are credited here.

## Bundled third-party code

| Component | Version | License | Use |
|---|---|---|---|
| [Kadb](https://github.com/flyfishxu/Kadb) | 2.1.5 | Apache-2.0 | On-device ADB client: pairing, TLS, shell |
| [spake2-java](https://github.com/Flyfish233/spake2-java) | 1.1.1, vendored unmodified in `third_party/spake2-java` | GPL-3.0 | SPAKE2 for ADB pairing (Kadb dependency) |
| [curve25519-elisabeth / ed25519-elisabeth](https://github.com/cryptography-cafe) | 0.1.0 | MIT | Curve arithmetic for spake2-java |
| [Bouncy Castle](https://www.bouncycastle.org/) bcprov/bcpkix/bcutil | 1.86 | Bouncy Castle Licence (MIT-style) | Certificates for ADB TLS (Kadb dependency) |
| [HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) | 6.2 | Apache-2.0 | Reflective access to `overrideConfig` / `resetIms` (`@SystemApi`) |
| [Okio](https://github.com/square/okio) | 3.18.2 | Apache-2.0 | Kadb I/O |
| Kotlin stdlib, kotlinx.coroutines | 2.4.21, 1.11.0 | Apache-2.0 | Runtime |
| AndroidX annotation/core/documentfile/lifecycle/collection/arch, listenablefuture, jspecify, JetBrains annotations | various | Apache-2.0 | Transitive (Kadb) |

## Reference projects (studied, not copied)

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** (README says MIT; the repository
  has no LICENSE file). Source of the overall approach: an embedded Kadb client paired with
  wireless debugging, plus an instrumentation that adopts the shell identity and calls
  `CarrierConfigManager.overrideConfig`.
* **[Pixel IMS / pixel-volte-patch](https://github.com/kyujin-cho/pixel-volte-patch)** (GPL-3.0).
  Source of the carrier-config override knowledge; the broker instrumentation with
  `INSTR_FLAG_NO_RESTART` and `UiAutomation` shell identity; the Android 17
  `stopDelegateShellPermissionIdentity()` removal; and the on-device evidence that
  `persistent=true` is refused on retail builds.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** (AGPL-3.0). Source of the techniques for
  toggling `adb_wifi_enabled` with `WRITE_SECURE_SETTINGS`; finding the random wireless-debugging
  port on loopback with a failing `bind()` probe confirmed by the `CNXN → STLS` reply; the
  `adb_allowed_connection_time` key expiry; and Android's trusted-network behaviour.
* **AOSP** (Apache-2.0): `ActivityManagerService`, `ActivityThread`, `AdbDebuggingManager`,
  `AdbService`, `CarrierConfigManager`, and `CarrierConfigLoader` (via the LineageOS mirror,
  `lineage-23.0`/`lineage-24.0`) were read to verify the behaviour described in
  `docs/TECHNICAL.md`.
