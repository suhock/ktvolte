# KT VoLTE for Pixel

A small, single-purpose Android app. On a **Google Pixel using KT (MCC 450 / MNC 08)** it
applies exactly two carrier-config overrides, and restores them automatically after every reboot.
It needs no root, Shizuku or PC.

So far it has only been tested on a Pixel 9 Pro.

```
carrier_volte_available_bool = true
ims.ims_user_agent_string    = TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD
```

There are no presets, no editor and no other settings. The values are fixed in
`app/src/main/java/net/suhock/ktvolte/Policy.kt`.

## Built on the work of others

This app exists thanks to three open-source projects:

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** by svenuks: the approach this app
  follows (an on-device ADB client paired over wireless debugging, running an instrumentation
  that borrows the shell's permissions to override the carrier config), plus the ideas of
  resetting IMS per SIM slot, guarding `Instrumentation.finish()` and a Quick Settings tile.
* **[Pixel IMS](https://github.com/kyujin-cho/pixel-volte-patch)** by kyujin-cho (GPL-3.0): the
  carrier-config override knowledge, the broker instrumentation, and the Android 17 platform
  changes.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** by m00sfett (AGPL-3.0): turning wireless
  debugging on and off, finding its port on loopback, ADB key expiry and Wi-Fi trust.

**Adapted code:**

* `Adb.kt`, `findAdbPort()` and `speaksAdbTls()`: adapted from KeepADB's `LoopbackAdbScan.java`.
  This part stays under the AGPL-3.0.
* `Broker.kt`, the `onCreate()`/`start()` structure and `connectUiAutomation()`: adapted from
  Pixel IMS's `BrokerInstrumentation.kt` (GPL-3.0).

Libraries, the Android 17 research sources and the licence details are in
[NOTICE.md](NOTICE.md). The app shows all credits and licence texts under **About & licences**.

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

The app shows these steps as a checklist, with a button for each, until setup is done.
The app is in English and Korean (following the phone's language, or the per-app language
setting).

1. Install the APK and open **KT VoLTE**. Allow the phone permission and notifications.
2. Enable Developer options: Settings → About phone → tap *Build number* 7 times.
3. Connect to your home Wi-Fi. Developer options → **Wireless debugging** → on, and tick
   **"Always allow on this network"**. Do this on every Wi-Fi where restoration should work
   unattended; on mesh networks, once for each access point.
4. In the app, tap **Start pairing**. Developer options open with Wireless debugging
   highlighted: open it, then **Pair device with pairing code**, and keep the dialog open.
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

The top line says what state you are in and what to do, for example *VoLTE ready on KT*,
*Waiting for Wi-Fi* or *Not applied: this Wi-Fi isn't trusted*, followed by **Apply now**.
Below it, **Details**:

| Field | Meaning |
|---|---|
| KT SIM | Slot and SIM/eSIM of the KT subscription |
| VoLTE setting | Effective value of `carrier_volte_available_bool` read from Android: Applied / Not applied |
| KT user agent | Effective value of `ims.ims_user_agent_string`: Applied / Not applied |
| VoLTE registration | Reported by the IMS stack during the last run in this boot: Registered / Not registered / Unknown. It is *not* inferred from the VoLTE switch |
| KT's own settings on this phone | KT's values without this app's override, read once per boot before the app writes anything: *VoLTE off* or *VoLTE on but without the KT user agent* (the app is needed), or *already set* (it isn't, and the top line says so). Until the first restart after installing: *Checked at the next restart* |
| Last applied | When both values were last written **and** verified, in the phone's own date and time format |
| Automatic restoration | On / Off |

Buttons: **Turn on/off automatic restoration**, **Restore defaults** (clears the overrides on
the KT slot and turns automatic restoration off), **Show diagnostic log** and **Share diagnostic
log** (the log plus app and Android version and SIM state; no phone numbers or IDs).

**Quick Settings tile:** add *KT VoLTE* from the Quick Settings editor. It shows *Ready*,
*Applied* or *Tap to apply*; a tap applies the settings and opens the app, so Android's Allow
dialog on an untrusted Wi-Fi is visible.

**Notifications** use two channels: *Needs your action* (setup, untrusted Wi-Fi, pairing) and a
silent *Status* channel (applied, not registered yet, a one-time tip to trust a Wi-Fi you use
often). A successful automatic restore posts nothing.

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
  decisions, the status line, retry/backoff and output parsing. Results are in [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md).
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

GPL-3.0-or-later. A GPL-3.0 dependency, Kadb's SPAKE2, requires it. The code adapted from
KeepADB stays under the AGPL-3.0. See [NOTICE.md](NOTICE.md) for credits, adapted code and
third-party components.
