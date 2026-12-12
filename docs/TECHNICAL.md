# Technical notes

## What gets written

One `PersistableBundle` and one `CarrierConfigManager.overrideConfig(subId, bundle)` call per KT
subscription:

| Key | Value |
|---|---|
| `carrier_volte_available_bool` | `true` |
| `ims.ims_user_agent_string` | `TTA-VoLTE/3.0 #MODEL#/#BUILD# Device-Type/Android_Phone OMD` |

`#MODEL#` and `#BUILD#` are written literally; the IMS stack expands them (`ro.product.model`,
`ro.build.id`), as documented on `CarrierConfigManager.Ims.KEY_IMS_USER_AGENT_STRING`.

A subscription is KT when its SIM reports MCC `450` and MNC `08`
(`SubscriptionInfo.getMccString()/getMncString()`), physical SIM or eSIM alike. Every active KT
subscription gets the bundle; nothing is written to any other subscription.

`overrideConfig` **merges** into the slot's existing runtime overrides, so unrelated carrier
settings, and overrides from other tools, are preserved. Clearing (Restore Defaults) passes
`null`, the only removal Android offers: it removes **every** runtime override on that slot,
including any left by other tools such as Pixel IMS. Carrier-provided values are never touched.

## How privileges are obtained (no root, no Shizuku)

```
app process ──TLS, 127.0.0.1──► adbd (wireless debugging, paired once)
                                   │ shell: am instrument -w --no-restart … net.suhock.ktvolte/.Broker
                                   ▼
          net.suhock.ktvolte.Broker (Instrumentation, runs inside the app's own process)
              UiAutomation.adoptShellPermissionIdentity()   ← public API; shell owns the connection
              CarrierConfigManager.overrideConfig(subId, bundle)
              getConfigForSubId(...)                        ← verify effective values
              TelephonyManager.resetIms(slot)               ← once, only when no call is active
              ImsMmTelManager.getRegistrationState(...)     ← report IMS registration
              dropShellPermissionIdentity()
          results → INSTRUMENTATION_RESULT lines → parsed by the app
```

* **Local ADB client**: [Kadb](https://github.com/flyfishxu/Kadb) (Apache-2.0), the library IMS for
  Pixel embeds, following its approach. It is paired once with Android's "Pair device with pairing code". The ADB RSA
  key is encrypted at rest with an AES-GCM key held in Android Keystore (non-exportable), lives
  in `noBackupFilesDir`, and backup/device transfer are disabled.
* **Shell permission identity**: `am instrument` is started by the shell, so the
  `UiAutomationConnection` belongs to the shell. The public `UiAutomation` adopt/drop API lends
  the app `MODIFY_PHONE_STATE` and `READ_PRECISE_PHONE_STATE` for the duration of the broker run.
* **Why not `cmd phone cc set-value`**: Android 17's `CarrierConfigLoader.secureOverrideConfig`
  rejects calls whose binder uid *is* the shell ("overrideConfig cannot be invoked by shell").
  The broker calls with the app's uid and the shell's delegated permissions, which is accepted.
  It would also write the two keys as two separate reloads.

### Avoiding the crash after a change

Two separate mechanisms made earlier tools "crash" after every change:

1. `am instrument` **without `--no-restart`** force-stops the target package when the
   instrumentation starts *and again when it finishes*
   (`ActivityManagerService.startInstrumentation` / `finishInstrumentationLocked`,
   `forceStopPackageLocked(..., "finished inst")`). If the instrumentation targets the app
   itself, the app disappears. This also cancels the app's alarms and jobs.
2. Android 17 removed the no-argument `IActivityManager.stopDelegateShellPermissionIdentity()`.
   Code that calls it gets a `NoSuchMethodError` after the change already succeeded, which is
   exactly "the change worked, then the app crashed". (Pixel IMS identified this and handles
   it with a `LinkageError` catch.)

This app uses `--no-restart` (`INSTR_FLAG_NO_RESTART`, Android 12+; AMS then attaches the
instrumentation to the already-running process and never force-stops it), uses only the public
`UiAutomation.adopt/dropShellPermissionIdentity()`, does the work on the instrumentation thread
(not the main thread), and catches every `Throwable`, returning it as a result value.

A third crash path was found on the emulator: Android registers **one UiAutomation client at a
time**. If another client (`uiautomator`, test tooling, another instrumentation) connects while
the broker runs, the system unregisters the broker's connection, and `Instrumentation.finish()`,
which disconnects it first, throws `IllegalStateException: UiAutomationService … not registered!`
on the instrumentation thread. The work is already done, but the process dies before
`am instrument` receives the results. `Broker.finishSafely()` catches this, clears the stale
`mUiAutomation` field (through HiddenApiBypass) and finishes again, so the results arrive with
`warning=UiAutomation taken over by another client`.

## Persistence: investigated, not available

`overrideConfig(subId, bundle, persistent = true)` would survive reboots, but
`CarrierConfigLoader.secureOverrideConfig` throws
`SecurityException("overrideConfig with persistent=true only can be invoked by system app")` on
`user` builds (verified in the Android 16 and Android 17 telephony sources, and reported by Pixel
IMS on an Android 17 / 2026-11 Pixel for broker, shell and root callers). Retail Pixels are
`user` builds, so the app uses the non-persistent override and restores it automatically.

## When overrides are lost

Runtime overrides live in `CarrierConfigLoader.mOverrideConfigs[phoneId]` inside
`com.android.phone`:

| Event | Override kept? | What the app does |
|---|---|---|
| Reboot | **Lost** (phone process restarts) | `BOOT_COMPLETED` → restore |
| `com.android.phone` crash/restart | **Lost** | `CARRIER_CONFIG_CHANGED` fires → restore |
| Airplane mode on/off | Kept (not cleared by `clearConfigForPhone`) | `CARRIER_CONFIG_CHANGED` → check only, no write |
| SIM re-initialisation / carrier config refresh | Kept | check only |
| CarrierSettings package update | Kept (config reloads, overrides re-applied on top) | check only |
| SIM swap / eSIM profile switch **in the same slot** | Kept, **and would apply to the new SIM** (overrides are per slot, not per SIM) | detected as "stale"; the override is cleared from the non-KT SIM |
| KT SIM moves to another slot | New slot has no override | restore on the new slot |
| App update | Kept | `MY_PACKAGE_REPLACED` → check |

"Check only" reads the effective values with `getConfigForSubId(subId, keys)`
(`READ_PHONE_STATE`, no ADB). A write happens only when a value differs, so the app's own
write, which itself triggers `CARRIER_CONFIG_CHANGED`, causes no loop.

## Boot-time restoration

1. `BOOT_COMPLETED` (or `CARRIER_CONFIG_CHANGED`) → `Restorer.check()`: reads active
   subscriptions and effective values (a few binder calls, no ADB).
2. `Policy.plan()` decides **NONE / WAIT / FIX / REFRESH**:
   * WAIT: no subscriptions yet, a KT config not loaded yet, or a call in progress.
   * FIX: a KT subscription lacks a value, or a non-KT SIM carries the stale override.
3. Work is a `JobScheduler` job with a **Wi-Fi network constraint**. Android itself only enables
   wireless debugging on Wi-Fi the user marked "Always allow", so the job simply waits for Wi-Fi.
   If Wi-Fi is lost mid-run, the run fails and the job is rescheduled under the same constraint.
4. The job: notes whether wireless debugging is already on, sets `adb_wifi_enabled` to 1
   (`WRITE_SECURE_SETTINGS`) if not, waits for `adbd`, and finds its random TLS port by scanning
   `127.0.0.1:30000–65535` with a failing `bind()` (no traffic) and confirming the ADB
   `CNXN → STLS` reply. The scan is adapted from KeepADB's `LoopbackAdbScan` (AGPL-3.0, see
   NOTICE.md); mDNS is used only for the pairing port during setup. It then connects over TLS with the paired key and runs the broker.
   "Already on" is `adb_wifi_enabled == 1`, or, from API 37, adbd answering on loopback: Android
   17 redacts that setting to 0 for apps (see the limitations table), so a 0 there is "unknown".
   On a Wi-Fi not marked "Always allow", Android sets the value straight back to 0 and shows
   "Allow wireless debugging on this network?"; **Allow** (even without "Always allow") starts
   adbd for that connection. So a 0 read back is not treated as a refusal: the run waits up to
   60 s for adbd. If none appears, it fails as untrusted Wi-Fi (on API 37+ the message also
   names Wi-Fi or Developer options being off, because the app cannot read which).
5. The broker re-checks MCC/MNC under the shell identity, checks that no call is active, writes
   the bundle, polls the effective values (up to 5 s), restarts IMS once for each written slot
   (never during a call; the modem is not cycled), then polls IMS registration (up to 30 s).
6. `adb_wifi_enabled` is restored to its previous value. A marker file survives a crash, so the
   next run or the next boot turns wireless debugging back off if the app was killed mid-run.
   The marker is also kept after a 60 s wait ran out, because Android's dialog stays on screen:
   if Allow is tapped later, wireless debugging comes on with no run using it. The next
   automatic run or boot turns it off; a user-requested run uses it instead (no second dialog)
   and turns it off afterwards.
7. Results are recorded separately: "override written", "effective" (`verified`), and
   "IMS registered". The Android VoLTE toggle is never used as evidence.

Retries use bounded exponential backoff: 30 s, 1 min, 2 min, … capped at 1 h, at most 30
attempts (about a day). After that the app posts a notification and stops. Waiting for Wi-Fi
costs no attempts.

### Untrusted Wi-Fi first, trusted Wi-Fi later

If wireless debugging is refused on the current Wi-Fi (not marked "Always allow"), that
connection is remembered, so the system's "Allow wireless debugging on this network?" prompt
appears at most once per connection, and the app **waits without using up attempts**:

1. A one-off job (`LEFT_WIFI_JOB_ID`) requiring a cellular network is scheduled. JobScheduler
   matches network constraints against the app's *default* network, so it stays unsatisfied
   while the phone is on that Wi-Fi (even with mobile data up) and runs as soon as the phone has
   left it. It re-arms the restoration job with no delay; that job's Wi-Fi constraint then makes
   it run on the next Wi-Fi connection.
2. A fallback check every 15 minutes covers moving straight from one Wi-Fi to another, and phones
   with mobile data off (where the cellular job cannot run). On the same untrusted connection a
   check costs nothing: no ADB, no prompt, logged once.

Connection marks are reset at boot, because network handles restart from the same numbers.

The notification for this case ("KT VoLTE not applied: Wi-Fi not trusted") has an **Apply on
this Wi-Fi** button. It starts an expedited job (`APPLY_JOB_ID`) that runs like Apply Now,
ignoring the connection mark: it turns wireless debugging on, so Android's dialog appears while
the user is looking, and waits up to 60 s for Allow. This makes a reboot on any Wi-Fi cost two
taps. The notification is removed once the configuration is applied by any run. Apply Now in
the app behaves the same way.

Rejected design: a `PendingIntent` network callback (`registerNetworkCallback(request,
PendingIntent)`) cannot detect "a new Wi-Fi arrived". ConnectivityService sends it once, at once
for an already connected matching network, and releases the request about 5 s after the send
(observed in `dumpsys connectivity`: REGISTER → RELEASE 5 s later), so it would fire for the
untrusted Wi-Fi itself and then be gone.

### Screen, tile and "not needed" detection

The screen's top line and the Quick Settings tile come from `Status.headline()` (pure, unit
tested), in this order: no phone permission, no KT SIM, KT's own config already has both values,
applied (ready once IMS is registered), applying, setup incomplete, automatic restoration off,
no Wi-Fi, current Wi-Fi refused wireless debugging, otherwise not applied yet.

"KT's own settings on this phone" is read once per boot by `Restorer.recordNative()`, from the first loaded
KT config after `BOOT_COMPLETED` and before the app's first write that boot (the override does
not survive a reboot, so that is KT's own value). It is recorded only after the app has seen
this boot's `BOOT_COMPLETED`: after an install, a data wipe or the move from `dev.ktvolte` in the
middle of a boot, an override written earlier in that boot is still in place and would be
mistaken for KT's own values (found on the emulator during development). Another tool that
overrides the KT config at boot before this app reads it would have the same effect.

### Keeping the pairing alive

Android forgets an ADB key that has not connected for `adb_allowed_connection_time` (default
7 days). If the phone runs a week without a reboot, the pairing would expire and the next boot
would need re-pairing. The app therefore schedules one connection ("REFRESH") at half the
timeout (about every 3.5 days), only when it has not connected in that time. If you turn on
Developer options → "Disable adb authorization timeout", the timeout is 0 and no refresh
happens.

## Android-version-specific limitations

| Limitation | Where | Effect / fallback |
|---|---|---|
| Persistent overrides need a system app | Android 16, 17 user builds | Boot-time reapplication (above) |
| `overrideConfig` rejected when the binder uid is the shell | Android 17 | Broker uses the app uid with shell permissions |
| `stopDelegateShellPermissionIdentity()` removed | Android 17 | Not used |
| `am instrument` force-stops the target without `--no-restart` | All | `--no-restart` (Android 12+) |
| Wireless debugging needs Wi-Fi the user trusted ("Always allow on this network"), **per BSSID** | Android 11+ | Mesh / multi-AP networks need "Always allow" once per access point. The app waits for trusted Wi-Fi. On other Wi-Fi, tapping Allow once in Android's dialog (or the app's "Apply on this Wi-Fi" button, then Allow) applies it for that connection; **with no Wi-Fi at all after a reboot, VoLTE stays off until you reach Wi-Fi** |
| Wireless debugging cannot start without Wi-Fi at all | Android 11–17 | Same as above |
| Developer options must stay enabled | All | Turning Developer options off disables ADB; the app reports it (on Android 17 only as "wireless debugging did not start", see below) |
| Developer state redacted for third-party apps: `development_settings_enabled` and `adb_wifi_enabled` read 0 | Android 17 QPR1+ (confirmed on Pixel 9 Pro, `CP4A.261205.008.B2`) | From API 37 a 0 is treated as unknown; whether wireless debugging is on is decided by adbd's loopback TLS port. A 1 is still trusted. Writing `adb_wifi_enabled` with `WRITE_SECURE_SETTINGS` still works |
| One UiAutomation client at a time | All | Another client during a broker run used to crash the app after the write; `Broker.finishSafely()` recovers and still reports the result |
| ADB key expires after `adb_allowed_connection_time` (7 days) | Android 11+ | REFRESH connection every ~3.5 days, or disable the timeout |
| Android 12/12L forget "Always allow" on reboot | 12/12L only | Not relevant to Android 16/17 |
| Local network protection for apps targeting SDK 37 | Android 17 | App targets SDK 36. The connect port is found on loopback without mDNS; only pairing uses mDNS, and typing "PORT CODE" bypasses it |
| `WRITE_SECURE_SETTINGS` grant blocked by some OEM builds | Not Pixel | n/a |
| IMS registration needs `READ_PRECISE_PHONE_STATE` | All | Only known from the last broker run ("checked HH:MM"); otherwise "Unknown" |

**Smallest manual fallback** if unattended restoration is impossible (no trusted Wi-Fi, key
revoked, Developer options off): connect to trusted Wi-Fi and tap **Apply Now**. If the app says
it needs re-pairing, tap the setup button and enter a new pairing code. No PC is needed in either
case.
