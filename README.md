# KT VoLTE for Pixel

A small, single-purpose Android app. On a **Google Pixel using KT (MCC 450 / MNC 08)** it
applies exactly two carrier-config overrides, and restores them automatically after every reboot.
It needs no root, Shizuku, Pixel IMS or PC.

So far it has only been tested on a Pixel 9 Pro.

```
carrier_volte_available_bool = true
ims.ims_user_agent_string    = TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD
```

There are no presets, no editor and no other settings. The values are fixed in
`app/src/main/java/net/suhock/ktvolte/Policy.kt`.

## How it works, in one paragraph

Android only allows the override with shell privileges, and only until the phone process
restarts (every reboot). The app pairs **once** with Android's own *Wireless debugging*, as an
on-device ADB client. After a reboot it:

1. Turns wireless debugging on, using `WRITE_SECURE_SETTINGS` granted during setup.
2. Connects to `127.0.0.1`.
3. Runs its own instrumentation with `am instrument --no-restart`. The instrumentation adopts
   the shell's permission identity, writes the two values in one call, verifies them, restarts
   IMS once and reads the IMS registration state.
4. Switches wireless debugging back off.

Details, investigation results and the Android 17 limits are in
[docs/TECHNICAL.md](docs/TECHNICAL.md).

## One-time setup (on the phone, no PC)

1. Install the APK and open **KT VoLTE**. Allow the phone permission and notifications.
2. Enable Developer options: Settings → About phone → tap *Build number* 7 times.
3. Connect to your home Wi-Fi. Developer options → **Wireless debugging** → on, and tick
   **"Always allow on this network"**. Do this on every Wi-Fi where restoration should work
   unattended; on mesh networks, once for each access point.
4. In the app, tap **One-time setup**. In Developer options, open **Wireless debugging → Pair
   device with pairing code** and keep the dialog open.
5. In the notification **Pair KT VoLTE**, tap **Enter code** and type the 6-digit code. If
   the app can't find the pairing service, type `PORT CODE` (e.g. `37123 482913`).
6. The app pairs, then grants itself the following over that ADB connection:
   * `WRITE_SECURE_SETTINGS`, to toggle wireless debugging.
   * `READ_PHONE_STATE` and `POST_NOTIFICATIONS`.
   * A battery-optimization exemption (`cmd deviceidle whitelist`), so the boot job is not
     deferred for days.

   It then applies the configuration. The screen should show *Applied / Applied / Registered*.
7. You can turn Wireless debugging off; the app switches it on only for the seconds it needs.

PC alternative for step 6's permission:
`adb shell pm grant net.suhock.ktvolte android.permission.WRITE_SECURE_SETTINGS`. The pairing itself is
still needed.

**Keep Developer options enabled.** Turning them off disables ADB entirely.

## The screen

| Field | Meaning |
|---|---|
| Carrier | KT detected (slot, SIM/eSIM) / not detected |
| VoLTE configuration | Effective value of `carrier_volte_available_bool` read from Android: Applied / Missing |
| SIP user agent | Effective value of `ims.ims_user_agent_string`: Applied / Missing |
| IMS registration | Reported by the IMS stack during the last run in this boot: Registered / Not registered / Unknown. It is *not* inferred from the VoLTE switch |
| Last successful application | When both values were last written **and** verified |
| Automatic restoration | Enabled / Disabled, and any missing setup step |

Buttons: **Apply Now**, **Enable/Disable automatic restoration**, **Restore Defaults** (clears
the overrides on the KT slot and disables automatic restoration), and **Diagnostic log**.

## What still needs you

* After a reboot, restoration needs **trusted Wi-Fi**. Android does not run wireless debugging
  without Wi-Fi. Without Wi-Fi the app waits, and VoLTE stays off until you reach trusted Wi-Fi.
  On a Wi-Fi that is not trusted, Android asks "Allow wireless debugging on this network?".
  Tap **Allow** within a minute and the app applies the configuration for that connection
  (tick "Always allow" to skip the question next time). If you miss it, the app notifies you:
  tap **Apply on this Wi-Fi** in that notification, then Allow. Otherwise it waits for free and
  restores within seconds of the next Wi-Fi connection after you leave (with mobile data on),
  or within 15 minutes otherwise.
* If Android revokes the pairing (e.g. "Revoke USB debugging authorizations"), the app notifies
  you and you run setup again.
* Everything is listed in the limitations table in [docs/TECHNICAL.md](docs/TECHNICAL.md#android-version-specific-limitations).

## Build, tests, hardware test

* Build: [docs/BUILD.md](docs/BUILD.md). `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`
* Unit tests: `app/src/test` covers configuration construction, KT matching, restoration
  decisions, retry/backoff and output parsing. Results are in [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md).
* Manual hardware procedure (calls stay on LTE, reboot, Wi-Fi loss, Restore Defaults):
  [docs/HARDWARE_TEST.md](docs/HARDWARE_TEST.md). Setup, application, IMS registration and
  reboot restoration have passed on a Pixel 9 Pro with Android 17 (app 1.0.2); the call, Wi-Fi
  loss and Restore Defaults steps have not been run on it yet. Emulator and device results are in
  [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md).

## Privacy and security

No analytics, ads, network requests or update checks. The only socket is to `127.0.0.1`.
Permissions:

* `INTERNET`: loopback only.
* `ACCESS_NETWORK_STATE`: for the Wi-Fi job constraint.
* `RECEIVE_BOOT_COMPLETED`.
* `READ_PHONE_STATE`.
* `POST_NOTIFICATIONS`.
* `WRITE_SECURE_SETTINGS`.

The ADB key is encrypted with an Android Keystore key and excluded from backups. Wireless
debugging is restored to its previous state after each run, including after a crash.

## License

GPL-3.0-or-later. A GPL-3.0 dependency, Kadb's SPAKE2, requires it. See [NOTICE.md](NOTICE.md)
for third-party components and credits to IMS for Pixel, Pixel IMS and KeepADB.
