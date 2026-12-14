# KT VoLTE for Pixel

**English** | [한국어](README.ko.md)

An Android app that gets VoLTE working on a Google Pixel with a KT SIM (MCC 450 / MNC 08), and
brings it back after every reboot. It needs no root, Shizuku or PC.

<img src="docs/screenshots/status.png" width="300" alt="The app's main screen: VoLTE ready on KT, settings applied and registered"> <img src="docs/screenshots/sim-settings.png" width="300" alt="Android's SIM settings for KT with the VoLTE switch turned on">

So far it has only been tested on a Pixel 9 Pro.

It sets two carrier-config values on the KT SIM and nothing else:

```
carrier_volte_available_bool = true
ims.ims_user_agent_string    = TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD
```

There is nothing to configure. The values live in
`app/src/main/java/net/suhock/ktvolte/Policy.kt`.

## Built on the work of others

This app exists thanks to three open-source projects:

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** by svenuks. The approach is
  theirs: an ADB client on the phone itself, paired over wireless debugging, runs an
  instrumentation that borrows the shell's permissions to override the carrier config. So are
  the ideas of resetting IMS per SIM slot, guarding `Instrumentation.finish()` and having a
  Quick Settings tile.
* **[Pixel IMS](https://github.com/kyujin-cho/pixel-volte-patch)** by kyujin-cho (GPL-3.0), for
  what it knows about carrier-config overrides, the broker instrumentation and the changes in
  Android 17.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** by m00sfett (AGPL-3.0), for turning
  wireless debugging on and off, finding its port on loopback, ADB key expiry and Wi-Fi trust.

Two pieces of code are adapted from them:

* `findAdbPort()` and `speaksAdbTls()` in `Adb.kt` come from KeepADB's `LoopbackAdbScan.java`.
  That part stays under the AGPL-3.0.
* The `onCreate()`/`start()` structure and `connectUiAutomation()` in `Broker.kt` come from
  Pixel IMS's `BrokerInstrumentation.kt` (GPL-3.0).

[NOTICE.md](NOTICE.md) has the libraries, the sources for the Android 17 research and the
licence details. The app shows the same credits and the licence texts under **About &
licences**.

## How it works

Android accepts these overrides only from the shell, and drops them whenever the phone process
restarts, which means at every reboot. So the app pairs once with Android's own *Wireless
debugging* and acts as an ADB client on the phone. After a reboot it:

1. Turns wireless debugging on, using the `WRITE_SECURE_SETTINGS` permission it was granted
   during setup.
2. Connects to `127.0.0.1`.
3. Runs its own instrumentation with `am instrument --no-restart`. The instrumentation takes on
   the shell's permission identity, writes both values in one call, checks that they took,
   restarts IMS once and reads the IMS registration state.
4. Turns wireless debugging off again.

[docs/TECHNICAL.md](docs/TECHNICAL.md) has the details, what was investigated along the way,
and the limits Android 17 imposes.

## Setup

You do this once, on the phone. Until it's done, the app shows the steps as a checklist with a
button for each.

<img src="docs/screenshots/setup.png" width="300" alt="The setup checklist: phone access, notifications, Developer options, Wi-Fi, pairing, permissions, apply">

1. Install the APK from the [latest release](https://github.com/suhock/ktvolte/releases/latest)
   and open **KT VoLTE**. Allow phone access and notifications.
2. Turn on Developer options: Settings → About phone → tap *Build number* seven times.
3. On your home Wi-Fi, go to Developer options → **Wireless debugging**, turn it on and tick
   **Always allow on this network**. Do the same on any other Wi-Fi where VoLTE should come back
   without asking you. On a mesh network that is once per access point.
4. In the app, tap **Start pairing**. Developer options opens with Wireless debugging
   highlighted. Open it, tap **Pair device with pairing code** and leave the code on screen.
5. Pull down the notifications, tap **Enter code** on **Pair KT VoLTE** and type the six digits.
   If the app can't find the pairing service, type the port and the code instead, for example
   `37123 482913`.

   <img src="docs/screenshots/pairing-code.png" width="300" alt="Android's Pair with device dialog showing a six-digit Wi-Fi pairing code"> <img src="docs/screenshots/pairing-notification.png" width="300" alt="The Pair KT VoLTE notification with the code typed into it">

6. The app pairs and then, over that ADB connection, gives itself what it needs:
   * `WRITE_SECURE_SETTINGS`, to switch wireless debugging on and off.
   * `READ_PHONE_STATE` and `POST_NOTIFICATIONS`.
   * A battery-optimization exemption (`cmd deviceidle whitelist`). Without it, Android can put
     off the job that runs after a reboot for days.

   Then it applies the settings, and the screen should show *Applied / Applied / Registered*.
7. You can turn Wireless debugging off again. The app switches it on only for the seconds it
   needs.

Leave Developer options on. Turning them off disables ADB altogether.

If you'd rather grant step 6's permission from a PC:
`adb shell pm grant net.suhock.ktvolte android.permission.WRITE_SECURE_SETTINGS`. You still have
to pair.

The app is in English and Korean. It follows the phone's language, or the per-app language
setting.

## The screen

The top line tells you where things stand and what to do about it: *VoLTE ready on KT*,
*Waiting for Wi-Fi*, *Not applied: this Wi-Fi isn't trusted* and so on. Under it is **Apply
now**.

**Details** shows what the top line is based on:

| Field | Meaning |
|---|---|
| KT SIM | Which slot the KT subscription is in, and whether it is a SIM or an eSIM |
| VoLTE setting | The value of `carrier_volte_available_bool` that Android reports: Applied / Not applied |
| KT user agent | The same for `ims.ims_user_agent_string` |
| VoLTE registration | What the IMS stack reported the last time the app ran since the phone started: Registered / Not registered / Unknown. It is not guessed from the VoLTE switch |
| KT's own settings on this phone | What KT's config says without the app's override, read once per boot before the app writes anything: *VoLTE off* or *VoLTE on but without the KT user agent* (you need the app), or *already set* (you don't, and the top line says so). Until the first restart after installing, it reads *Checked at the next restart* |
| Last applied | When both values were last written and verified |
| Automatic restoration | On / Off |

Below that are **Turn on/off automatic restoration**, **Restore defaults** (clears the overrides
on the KT slot and turns automatic restoration off), and **Show** and **Share diagnostic log**.
The shared log includes the app and Android version and the SIM state, but no phone numbers or
IDs.

### Quick Settings tile

<img src="docs/screenshots/tile.png" width="300" alt="The KT VoLTE Quick Settings tile showing Ready">

Add *KT VoLTE* from the Quick Settings editor. It shows *Ready*, *Applied* or *Tap to apply*.
Tapping it applies the settings and opens the app, so that Android's Allow dialog isn't hidden
behind the panel.

### Notifications

There are two channels. *Needs your action* covers setup, pairing and a Wi-Fi that isn't
trusted. *Status* is silent: applied, not registered yet, and a one-time tip to trust a Wi-Fi
you use often. When a restore after a reboot just works, you hear nothing.

## After a reboot

Restoring needs Wi-Fi, because Android won't run wireless debugging without it. With no Wi-Fi
the app waits, and VoLTE stays off until you connect.

On a Wi-Fi where you ticked **Always allow on this network**, it happens on its own. On any
other Wi-Fi, Android asks first:

<img src="docs/screenshots/allow-dialog.png" width="300" alt="Android's dialog: Allow wireless debugging on this network?">

Tap **Allow** within a minute and the settings are applied for that connection. Tick **Always
allow on this network** as well and it won't ask there again. If you miss the dialog, the app
posts a notification: tap **Apply on this Wi-Fi** in it, then Allow. If you ignore that too,
the app tries again as soon as you join another Wi-Fi after leaving this one (this needs mobile
data on), and otherwise checks every 15 minutes.

If Android revokes the pairing, for example through *Revoke USB debugging authorizations*, the
app tells you and you run setup again.

The full list of limitations is in
[docs/TECHNICAL.md](docs/TECHNICAL.md#android-version-specific-limitations).

## Building and testing

* [docs/BUILD.md](docs/BUILD.md) explains the build. In short:
  `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`
* The unit tests in `app/src/test` cover how the configuration is built, KT matching, the
  restore decisions, the status line, retry and backoff, and output parsing.
* [docs/HARDWARE_TEST.md](docs/HARDWARE_TEST.md) is the manual procedure for a real phone: calls
  staying on LTE, reboot, losing Wi-Fi, Restore defaults. On a Pixel 9 Pro with Android 17 (app
  1.0.2), setup, applying, IMS registration and restoring after a reboot have passed. The call,
  Wi-Fi loss and Restore defaults steps haven't been run on it yet.
* All results are in [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md).

## Privacy and security

The app has no analytics, ads or update checks and makes no network requests. Its only socket
goes to `127.0.0.1`. It asks for these permissions:

* `INTERNET`, for that loopback connection.
* `ACCESS_NETWORK_STATE`, so the restore job can wait for Wi-Fi.
* `RECEIVE_BOOT_COMPLETED`.
* `READ_PHONE_STATE`.
* `POST_NOTIFICATIONS`.
* `WRITE_SECURE_SETTINGS`.

The ADB key is encrypted with a key held in Android Keystore and is left out of backups. After
each run, wireless debugging goes back to how it was before, even if the app crashed in the
middle.

## License

Copyright © 2026 Matthew Suhocki. The source is at <https://github.com/suhock/ktvolte>.

GPL-3.0-or-later, which Kadb's SPAKE2 (a GPL-3.0 dependency) requires. The code adapted from
KeepADB stays under the AGPL-3.0. [NOTICE.md](NOTICE.md) lists the credits, the adapted code
and the third-party components.
