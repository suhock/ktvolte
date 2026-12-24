# KT VoLTE for Pixel

**English** | [한국어](README.ko.md)

A standalone Android app that gets VoLTE working on a Google Pixel with a KT SIM (MCC 450 / MNC 08), and brings it back after every reboot. It does not require root, Shizuku, or a PC.

<img src="docs/screenshots/status.png" width="300" alt="The app's main screen: VoLTE ready on KT, settings applied and registered"> <img src="docs/screenshots/sim-settings.png" width="300" alt="Android's SIM settings for KT with the VoLTE switch turned on">

* **Automatic restore after a reboot.** When the phone connects to a Wi-Fi network you have trusted, the app turns VoLTE back on without any action from you.
* **No computer needed for setup.** You pair the app with Android's wireless debugging once, and it grants itself the permissions it needs.
* **Wireless debugging is not left on.** The app turns it on only when needed and then restores its previous state. The app makes no network requests.
* **Checks whether you still need it.** After each reboot, the app checks whether KT's default settings on your phone already support VoLTE, and lets you know if they do.

The app changes only two carrier config values for the KT SIM:

```
carrier_volte_available_bool = true
ims.ims_user_agent_string    = TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD
```

There is nothing to configure. The values are defined in `app/src/main/java/net/suhock/ktvolte/Policy.kt`.

## Built on the work of others

This app would not exist without three open-source projects:

* **[IMS for Pixel](https://github.com/svenuks/ImsForPixel)** by svenuks. This app uses the same approach: an ADB client running on the phone connects through wireless debugging and starts an instrumentation, which uses the shell's permissions to override the carrier config. The ideas of resetting IMS for each SIM slot, guarding `Instrumentation.finish()`, and providing a Quick Settings tile also came from this project.
* **[Pixel IMS](https://github.com/kyujin-cho/pixel-volte-patch)** by kyujin-cho (GPL-3.0). This was the reference for carrier config overrides, the broker instrumentation, and the changes in Android 17.
* **[KeepADB](https://github.com/m00sfett/KeepADB)** by m00sfett (AGPL-3.0). This was the reference for turning wireless debugging on and off, finding its port on the loopback interface, and handling ADB key expiration and trusted Wi-Fi networks.

The app also includes code adapted from two of these projects:

* `findAdbPort()` and `speaksAdbTls()` in `Adb.kt` are adapted from KeepADB's `LoopbackAdbScan.java`. This code is still licensed under the AGPL-3.0.
* The `onCreate()`/`start()` structure and `connectUiAutomation()` in `Broker.kt` are adapted from Pixel IMS's `BrokerInstrumentation.kt` (GPL-3.0).

[NOTICE.md](NOTICE.md) lists the libraries used, the sources for the Android 17 research, and the licence details. You can also find the credits and the full licence texts in the app under **About & licences**.

## How it works

Android only allows the shell to make these overrides, and it discards them whenever the phone process restarts, including after every reboot. To get around this, you pair the app with Android's *Wireless debugging* once, and the app then acts as an ADB client on the phone. After a reboot, the app:

1. Turns on wireless debugging, using the `WRITE_SECURE_SETTINGS` permission it received during setup.
2. Connects to `127.0.0.1`.
3. Runs its own instrumentation with `am instrument --no-restart`. The instrumentation adopts the shell's permissions, writes both values in one call, verifies that they were applied, restarts IMS once, and reads the IMS registration state.
4. Turns wireless debugging back off.

See [docs/TECHNICAL.md](docs/TECHNICAL.md) for implementation details, findings from development, and the limitations imposed by Android 17.

## Setup

The app requires Android 15 or later and has been tested on a Pixel 9 Pro. You only need to set it up once, and you can do everything on the phone. The app shows a checklist with a button for each step until setup is complete.

<img src="docs/screenshots/setup.png" width="300" alt="The setup checklist: phone access, notifications, Developer options, Wi-Fi, pairing, permissions, apply">

1. Install the APK from the [latest release](https://github.com/suhock/ktvolte/releases/latest) and open **KT VoLTE**. Allow the phone and notification permissions.
2. Turn on Developer options by going to Settings → About phone and tapping *Build number* seven times.
3. While connected to your home Wi-Fi, go to Developer options → **Wireless debugging**, turn it on, and select **Always allow on this network**. Repeat this on any other Wi-Fi network where you want VoLTE to be restored automatically. On a mesh network, you need to do this once for each access point.
4. In the app, tap **Start pairing**. This opens Developer options with Wireless debugging highlighted. Open it, tap **Pair device with pairing code**, and leave the code on the screen.
5. Pull down the notification shade, tap **Enter code** on the **Pair KT VoLTE** notification, and enter the six-digit code. If the app can't find the pairing service, enter both the port and the code, for example `37123 482913`.

   <img src="docs/screenshots/pairing-code.png" width="300" alt="Android's Pair with device dialog showing a six-digit Wi-Fi pairing code"> <img src="docs/screenshots/pairing-notification.png" width="300" alt="The Pair KT VoLTE notification with the code typed into it">

6. Once paired, the app uses the ADB connection to grant itself the following:
   * `WRITE_SECURE_SETTINGS`, which lets it turn wireless debugging on and off.
   * `READ_PHONE_STATE` and `POST_NOTIFICATIONS`.
   * An exemption from battery optimization (`cmd deviceidle whitelist`). Without this, Android can delay the job that runs after a reboot for days.

   It then applies the settings. When it finishes, the screen should show *Applied / Applied / Registered*.
7. You can now turn Wireless debugging off. The app will turn it on briefly whenever it needs it.

Leave Developer options turned on. Turning them off disables ADB completely.

If you prefer, you can grant the `WRITE_SECURE_SETTINGS` permission from a PC by running `adb shell pm grant net.suhock.ktvolte android.permission.WRITE_SECURE_SETTINGS`. You still need to pair the app.

The app is available in English and Korean. It uses the phone's language unless you choose a different one in Android's per-app language settings.

## The app screen

The line at the top shows the current status and anything you need to do, such as *VoLTE ready on KT*, *Waiting for Wi-Fi*, or *Not applied: this Wi-Fi isn't trusted*. The **Apply now** button is below it.

The **Details** section shows the information behind that status:

| Field | Meaning |
|---|---|
| KT SIM | The slot that contains the KT subscription, and whether it is a physical SIM or an eSIM |
| VoLTE setting | Whether Android reports the app's value for `carrier_volte_available_bool`: Applied / Not applied |
| KT user agent | Whether Android reports the app's value for `ims.ims_user_agent_string`: Applied / Not applied |
| VoLTE registration | The status reported by the IMS stack the last time the app ran since the phone started: Registered / Not registered / Unknown. This is the actual registration status, not the position of the VoLTE switch |
| KT's own settings on this phone | KT's settings without the app's overrides, checked once after each reboot before the app makes any changes. If this says *VoLTE is off* or *VoLTE is on but the KT user agent is missing*, you need the app. If it says they are *already set*, you don't, and the status at the top will say so too. Until you restart the phone for the first time after installing the app, it says *Will be checked after the next restart* |
| Last applied | The last time both values were written and verified |
| Automatic restoration | Whether automatic restoration is turned on: On / Off |

Below the details are buttons to **turn automatic restoration on or off**, **restore defaults**, and **show** or **share the diagnostic log**. Restoring defaults removes the overrides from the KT SIM slot and turns off automatic restoration. The shared log includes the app version, Android version, and SIM state, but does not include phone numbers or IDs.

### Quick Settings tile

<img src="docs/screenshots/tile.png" width="300" alt="The KT VoLTE Quick Settings tile showing Ready">

You can add the *KT VoLTE* tile from the Quick Settings editor. It shows *Ready*, *Applied*, or *Tap to apply*. Tapping the tile opens the app. If the tile says *Tap to apply*, tapping it also applies the settings. If the phone is locked, you will need to unlock it first.

### Notifications

The app has two notification channels. *Needs your action* is for setup, pairing, and Wi-Fi networks that aren't trusted. *Status* is silent and tells you when the settings have been applied or when VoLTE hasn't registered yet. It also shows a one-time tip suggesting that you trust a Wi-Fi network you use often. You won't hear anything if VoLTE is restored successfully after a reboot.

## After a reboot

The app needs a Wi-Fi connection to restore VoLTE because Android doesn't allow wireless debugging without one. If Wi-Fi isn't available, VoLTE stays off until you connect.

If you selected **Always allow on this network** for the Wi-Fi network you're using, VoLTE is restored automatically. On any other network, Android asks for permission first:

<img src="docs/screenshots/allow-dialog.png" width="300" alt="Android's dialog: Allow wireless debugging on this network?">

Tap **Allow** within one minute to apply the settings for the current connection. If you also select **Always allow on this network**, Android won't ask again on that network. If you miss the dialog, the app shows a notification. Tap **Apply on this Wi-Fi** in the notification, and then tap **Allow**. If you don't respond to the notification either, the app tries again when you leave the current network and join another one, as long as mobile data is on. Otherwise, it checks every 15 minutes.

If Android revokes the pairing, for example because you used *Revoke USB debugging authorizations*, the app will notify you and you will need to go through setup again.

See [docs/TECHNICAL.md](docs/TECHNICAL.md#android-version-specific-limitations) for a full list of limitations.

## Building and testing

* See [docs/BUILD.md](docs/BUILD.md) for build instructions. The basic command is `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`.
* The unit tests in `app/src/test` cover configuration, KT SIM detection, restore decisions, status messages, retries and backoff, and output parsing.
* [docs/HARDWARE_TEST.md](docs/HARDWARE_TEST.md) describes how to test the app manually on a phone, including whether calls stay on LTE, rebooting, losing Wi-Fi, and restoring defaults. Setup, applying the settings, IMS registration, and restoring after a reboot have been tested successfully on a Pixel 9 Pro running Android 17 (app version 1.0.2). Calls, Wi-Fi loss, and restoring defaults haven't been tested on that phone yet.
* See [docs/TEST_RESULTS.md](docs/TEST_RESULTS.md) for all test results.

## Privacy and security

The app does not include analytics or ads, does not check for updates, and does not make any network requests. It only connects to `127.0.0.1`. It uses the following permissions:

* `INTERNET`, to connect to `127.0.0.1`.
* `ACCESS_NETWORK_STATE`, to wait for Wi-Fi before restoring the settings.
* `RECEIVE_BOOT_COMPLETED`, to start after a reboot.
* `READ_PHONE_STATE`, to find the KT SIM.
* `POST_NOTIFICATIONS`, to show notifications.
* `WRITE_SECURE_SETTINGS`, to turn wireless debugging on and off.

The ADB key is encrypted with a key stored in Android Keystore and is excluded from backups. Each time the app finishes, it returns wireless debugging to its previous state. If the app crashes before it can do that, it does so the next time it runs.

## License

Copyright © 2026 Matthew Suhocki. The source code is available at <https://github.com/suhock/ktvolte>.

This app is licensed under GPL-3.0-or-later, as required by its GPL-3.0 dependency, Kadb's SPAKE2 library. The code adapted from KeepADB is still licensed under the AGPL-3.0. See [NOTICE.md](NOTICE.md) for credits, adapted code, and third-party components.
