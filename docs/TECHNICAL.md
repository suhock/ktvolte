# Technical notes

## What gets written

For each KT subscription, the app makes one `CarrierConfigManager.overrideConfig(subId, bundle)` call with a `PersistableBundle` that contains these two values:

| Key | Value |
|---|---|
| `carrier_volte_available_bool` | `true` |
| `ims.ims_user_agent_string` | `TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD` |

The app writes `#MODEL#` and `#BUILD#` literally. The IMS stack replaces them with `ro.product.model` and `ro.build.id`, as documented for `CarrierConfigManager.Ims.KEY_IMS_USER_AGENT_STRING`.

The app treats a subscription as KT if its SIM reports MCC `450` and MNC `08` (`SubscriptionInfo.getMccString()/getMncString()`). This works the same way for physical SIMs and eSIMs. The app applies the values to every active KT subscription and does not write anything to other subscriptions.

`overrideConfig` **merges** the new values into the slot's existing runtime overrides, so unrelated carrier settings and overrides from other tools are preserved. **Restore defaults** passes `null`, which is the only way Android provides to remove overrides. This removes **every** runtime override on that slot, including any set by other tools such as Pixel IMS. It does not change the values provided by the carrier.

## How privileges are obtained (no root, no Shizuku)

```
app process ──TLS, 127.0.0.1──► adbd (wireless debugging, paired once)
                                   │ shell: am instrument -w --no-restart … net.suhock.ktvolte/.Broker
                                   ▼
          net.suhock.ktvolte.Broker (Instrumentation, runs inside the app's own process)
              UiAutomation.adoptShellPermissionIdentity(…)  ← public API; shell owns the connection
              CarrierConfigManager.overrideConfig(subId, bundle)
              getConfigForSubId(...)                        ← verify effective values
              TelephonyManager.resetIms(slot)               ← once, only when no call is active
              ImsMmTelManager.getRegistrationState(...)     ← report IMS registration
              dropShellPermissionIdentity()
          results → INSTRUMENTATION_RESULT lines → parsed by the app
```

* **Local ADB client**: The app uses [Kadb](https://github.com/flyfishxu/Kadb) (Apache-2.0), the same library that IMS for Pixel uses, and follows the same approach. You pair it once using Android's "Pair device with pairing code". The ADB RSA key is stored in `noBackupFilesDir` and encrypted with a non-exportable AES-GCM key held in Android Keystore. Backup and device transfer are disabled.
* **Shell permission identity**: The shell starts `am instrument`, so the `UiAutomationConnection` belongs to the shell. While the broker is running, the app uses the public `UiAutomation` adopt/drop API to borrow `MODIFY_PHONE_STATE`, `READ_PRECISE_PHONE_STATE`, and `READ_PRIVILEGED_PHONE_STATE`. It does not borrow any other shell permissions. `ImsMmTelManager.getRegistrationState()` requires the last of the three.
* **Why the app doesn't use `cmd phone cc set-value`**: In Android 17, `CarrierConfigLoader.secureOverrideConfig` rejects calls if the binder uid *is* the shell ("overrideConfig cannot be invoked by shell"). The broker's calls are accepted because they use the app's uid with permissions delegated by the shell. The command would also write the two keys separately, causing two reloads.

### Avoiding the crash after a change

Earlier tools appeared to crash after every change for two separate reasons:

1. If `am instrument` is run **without `--no-restart`**, it force-stops the target package when the instrumentation starts *and again when it finishes* (`ActivityManagerService.startInstrumentation` / `finishInstrumentationLocked`, `forceStopPackageLocked(..., "finished inst")`). If the app is its own instrumentation target, this closes the app. It also cancels the app's alarms and jobs.
2. Android 17 removed the version of `IActivityManager.stopDelegateShellPermissionIdentity()` that takes no arguments. Code that calls it fails with a `NoSuchMethodError` after the change has already been made, so the change works but the app then crashes. Pixel IMS identified this problem and handles it by catching `LinkageError`.

To avoid both problems, this app uses `--no-restart` (`INSTR_FLAG_NO_RESTART`, Android 12+). With this flag, AMS attaches the instrumentation to the process that is already running and never force-stops it. The app also uses only the public `UiAutomation.adopt/dropShellPermissionIdentity()` methods and does its work on the instrumentation thread instead of the main thread. It catches every `Throwable` and returns it as a result value.

Testing on the emulator revealed a third cause. Android allows only **one UiAutomation client at a time**. If another client (`uiautomator`, a testing tool, or another instrumentation) connects while the broker is running, the system unregisters the broker's connection. `Instrumentation.finish()` tries to disconnect that connection first, so it throws `IllegalStateException: UiAutomationService … not registered!` on the instrumentation thread. The work has already been done by then, but the process dies before `am instrument` receives the results. `Broker.finishSafely()` catches the exception, clears the stale `mUiAutomation` field through HiddenApiBypass, and calls finish again. The results are then delivered with `warning=UiAutomation taken over by another client`.

## Why the overrides aren't persistent

Calling `overrideConfig(subId, bundle, persistent = true)` would make the overrides survive a reboot. However, on `user` builds, `CarrierConfigLoader.secureOverrideConfig` throws `SecurityException("overrideConfig with persistent=true only can be invoked by system app")`. This was verified in the Android 16 and Android 17 telephony source code. Pixel IMS also reported it for broker, shell, and root callers on a Pixel running Android 17 (2026-11). Retail Pixels use `user` builds, so the app uses non-persistent overrides and restores them automatically.

## When overrides are lost

Runtime overrides are stored in `CarrierConfigLoader.mOverrideConfigs[phoneId]` in the `com.android.phone` process:

| Event | Is the override kept? | What the app does |
|---|---|---|
| Reboot | **No** (the phone process restarts) | Restores the override after `BOOT_COMPLETED` |
| `com.android.phone` crashes or restarts | **No** | Restores the override after `CARRIER_CONFIG_CHANGED` |
| Airplane mode is turned on or off | Yes (`clearConfigForPhone` does not clear it) | Checks the values after `CARRIER_CONFIG_CHANGED`, but doesn't write anything |
| The SIM is reinitialised or the carrier config is refreshed | Yes | Only checks the values |
| The CarrierSettings package is updated | Yes (the config is reloaded and the overrides are applied on top of it) | Only checks the values |
| The SIM or eSIM profile is changed **in the same slot** | Yes, **and it would apply to the new SIM** because overrides belong to the slot, not the SIM | Detects the override as "stale" and clears it from the non-KT SIM |
| The KT SIM is moved to another slot | The new slot has no override | Restores the override on the new slot |
| The app is updated | Yes | Checks the values after `MY_PACKAGE_REPLACED` |

To check the values, the app calls `getConfigForSubId(subId, keys)`, which requires `READ_PHONE_STATE` but not ADB. It writes only if a value is different. This prevents a loop, because the app's own writes also trigger `CARRIER_CONFIG_CHANGED`.

## Boot-time restoration

1. `BOOT_COMPLETED` or `CARRIER_CONFIG_CHANGED` triggers `Restorer.check()`, which reads the active subscriptions and their effective values. This takes a few binder calls and doesn't use ADB.
2. `Policy.plan()` returns **NONE**, **WAIT**, **FIX**, or **REFRESH**:
   * WAIT means that there are no subscriptions yet, a KT config hasn't loaded yet, or a call is in progress.
   * FIX means that a KT subscription is missing a value, or that a non-KT SIM still has the stale override.
3. The work is done in a `JobScheduler` job with a **Wi-Fi network constraint**, so it doesn't start until the phone is connected to Wi-Fi. Android only enables wireless debugging without asking on networks where the user selected "Always allow". If the Wi-Fi connection is lost during a run, the run fails and the job is rescheduled with the same constraint.
4. The job turns on wireless debugging and connects to it:
   * It first checks whether wireless debugging is already on. This is the case if `adb_wifi_enabled == 1` or, from API 37, if adbd responds on the loopback interface. Android 17 always reports this setting to apps as 0 (see the limitations table), so on that version a 0 means "unknown". If wireless debugging is not on, the job uses `WRITE_SECURE_SETTINGS` to set `adb_wifi_enabled` to 1 and waits for `adbd`.
   * If the user hasn't selected "Always allow" for the Wi-Fi network, Android immediately sets the value back to 0 and shows "Allow wireless debugging on this network?". Tapping **Allow**, even without "Always allow", starts adbd for that connection. For this reason, the job doesn't treat a 0 as a refusal and waits up to 60 s for adbd. If adbd doesn't start, the run fails with an untrusted Wi-Fi error. On API 37+, the message also mentions that Wi-Fi or Developer options may be off, because the app can't tell which one is the cause.
   * To find adbd's random TLS port, the job scans `127.0.0.1:30000–65535` for ports where `bind()` fails, which doesn't generate any traffic. It then checks for the ADB `CNXN → STLS` reply. The scan is adapted from KeepADB's `LoopbackAdbScan` (AGPL-3.0, see NOTICE.md). mDNS is used only to find the pairing port during setup.
   * Finally, it connects over TLS with the paired key and runs the broker.
5. The broker uses the shell identity to check the MCC/MNC again and makes sure that no call is active. It then writes the bundle and polls the effective values for up to 5 s. Next, it restarts IMS once for each slot it wrote to. It never does this during a call, and it doesn't restart the modem. Finally, it polls the IMS registration for up to 30 s.
6. The job sets `adb_wifi_enabled` back to its previous value. If the app is killed during a run, a marker file tells the next run, or the check after the next boot, to turn wireless debugging off. The marker is also kept if the 60 s wait runs out, because Android's dialog stays on the screen. If the user taps Allow later, wireless debugging turns on even though no run is using it. The next automatic run or boot then turns it off. If the user starts a run instead, that run uses the open connection without showing a second dialog, and then turns wireless debugging off.
7. The app records three results separately: whether the override was written, whether it is effective (`verified`), and whether IMS is registered. It never relies on the Android VoLTE switch to determine any of these.

If a run fails, the app tries again after 30 s, 1 min, 2 min, and so on, up to a maximum delay of 1 h. After 30 attempts (about a day), it shows a notification and stops. Time spent waiting for Wi-Fi doesn't count as an attempt.

### Moving from an untrusted to a trusted Wi-Fi network

If Android refuses to enable wireless debugging because the current Wi-Fi network isn't marked "Always allow", the app remembers that connection. This way, Android's "Allow wireless debugging on this network?" prompt appears no more than once per connection. The app then **waits without using up any attempts**:

1. The app schedules a one-time job (`LEFT_WIFI_JOB_ID`) that requires a cellular network. JobScheduler checks network constraints against the app's *default* network, so the job can't run while the phone is on that Wi-Fi network, even if mobile data is available. It runs as soon as the phone leaves the network, and schedules the restoration job again without a delay. Because the restoration job requires Wi-Fi, it runs the next time the phone connects to a Wi-Fi network.
2. The app also checks every 15 minutes. This covers cases where the phone switches directly from one Wi-Fi network to another, or where mobile data is off and the cellular job can't run. While the phone is still on the same untrusted connection, these checks don't use ADB or show a prompt, and they are logged only once.

The app forgets these connections after a reboot because Android reuses the same network handle numbers.

In this situation, the app shows the notification "KT VoLTE not applied: Wi-Fi not trusted" with an **Apply on this Wi-Fi** button. The button starts an expedited job (`APPLY_JOB_ID`) that works like **Apply now** and runs even if the connection was refused before. It turns on wireless debugging, so Android's dialog appears while the user is looking at the phone, and waits up to 60 s for the user to tap Allow. This means that restoring VoLTE after a reboot takes only two taps on any Wi-Fi network. The notification is removed as soon as any run applies the configuration. **Apply now** in the app works the same way.

Using a network callback with a `PendingIntent` (`registerNetworkCallback(request, PendingIntent)`) was also considered, but it can't detect when the phone connects to a new Wi-Fi network. ConnectivityService sends the intent only once. If a matching network is already connected, it sends the intent immediately, and then releases the request about 5 s later (`dumpsys connectivity` shows REGISTER → RELEASE 5 s later). The callback would therefore be triggered by the untrusted Wi-Fi network and then stop working.

### Status display and "not needed" detection

`Status.headline()` determines the status shown at the top of the screen and on the Quick Settings tile. It is a pure function with unit tests. It checks for the following conditions, in this order: the phone permission is missing, there is no KT SIM, KT's own config already has both values, the settings are applied (shown as ready once IMS is registered), the settings are being applied, setup is incomplete, automatic restoration is off, there is no Wi-Fi, or the current Wi-Fi network refused wireless debugging. If none of these apply, it shows that the settings haven't been applied yet. `Status.tone()` determines the colours of the status card's icon and button.

`Restorer.recordNative()` checks once per boot whether the phone has built-in support for KT VoLTE. If it does, the app shows *No longer needed*. The result is also written to the log. The check uses the first KT config loaded after `BOOT_COMPLETED`, before the app makes its first write. Because overrides don't survive a reboot, this config contains KT's own values. The app records them only if it has received `BOOT_COMPLETED` since the phone last started. Otherwise, after an installation, a data wipe, or the move from `dev.ktvolte`, the app could mistake an override written earlier in the same boot for KT's own values. This problem was found on the emulator during development. The result would also be wrong if another tool overrode the KT config after a reboot before this app could read it.

### Keeping the pairing alive

Android removes an ADB key if it hasn't been used to connect within the period set by `adb_allowed_connection_time`, which is 7 days by default. If the phone ran for a week without a reboot, the pairing would expire and you would have to pair the app again after the next boot. To prevent this, the app makes a connection ("REFRESH") after half that period, or about every 3.5 days, if it hasn't connected for another reason. If you turn on "Disable adb authorization timeout" in Developer options, the timeout is 0 and the app doesn't need to refresh the key.

## Android-version-specific limitations

| Limitation | Android versions | Effect or workaround |
|---|---|---|
| Only system apps can make persistent overrides | Android 16 and 17 `user` builds | The app applies the overrides again after each boot, as described above |
| `overrideConfig` rejects calls if the binder uid is the shell | Android 17 | The broker uses the app's uid with shell permissions |
| `stopDelegateShellPermissionIdentity()` was removed | Android 17 | The app doesn't use it |
| `am instrument` force-stops the target unless `--no-restart` is used | All | The app uses `--no-restart` (Android 12+) |
| Wireless debugging requires a Wi-Fi network that the user trusts ("Always allow on this network"), and trust is stored **per BSSID** | Android 11+ | On mesh networks and networks with multiple access points, you need to select "Always allow" once for each access point. The app waits for a trusted network. On other networks, you can tap Allow in Android's dialog, or tap "Apply on this Wi-Fi" in the app's notification and then Allow, to apply the settings for that connection |
| Wireless debugging can't start without Wi-Fi | Android 11–17 | **If Wi-Fi isn't available after a reboot, VoLTE stays off until you connect to a Wi-Fi network** |
| Developer options must stay on | All | Turning Developer options off disables ADB. The app reports this, but on Android 17 it can only say that "wireless debugging did not start" (see the next row) |
| Android hides developer settings from third-party apps, so `development_settings_enabled` and `adb_wifi_enabled` read as 0 | Android 17 QPR1+ (confirmed on Pixel 9 Pro, `CP4A.261205.008.B2`) | From API 37, the app treats a 0 as unknown and checks adbd's loopback TLS port to see if wireless debugging is on. It still relies on a value of 1. Writing `adb_wifi_enabled` with `WRITE_SECURE_SETTINGS` still works |
| Only one UiAutomation client can be connected at a time | All | If another client connected while the broker was running, the app used to crash after writing the values. `Broker.finishSafely()` now recovers from this and still reports the result |
| ADB keys expire after `adb_allowed_connection_time` (7 days) | Android 11+ | The app makes a REFRESH connection about every 3.5 days. You can also disable the timeout |
| "Always allow" is forgotten after a reboot | Android 12/12L only | This doesn't affect Android 16/17 |
| Apps that target SDK 37 are subject to local network protection | Android 17 | The app targets SDK 36. It finds the connection port on the loopback interface without using mDNS. It uses mDNS only for pairing, and you can avoid that by entering "PORT CODE" |
| Some manufacturers' builds don't allow `WRITE_SECURE_SETTINGS` to be granted | Not applicable to Pixels | None |
| Reading the IMS registration requires `READ_PRECISE_PHONE_STATE` | All | The app only knows the status from the last time the broker ran ("checked HH:MM"). Otherwise, it shows "Unknown" |

**Restoring VoLTE manually:** If the app can't restore VoLTE automatically because there is no trusted Wi-Fi network, the key was revoked, or Developer options are off, fix the problem, connect to a trusted Wi-Fi network, and tap **Apply now**. If the app says that it needs to be paired again, tap **Start pairing** and enter the new pairing code. You don't need a PC for any of this.
