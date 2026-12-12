# Test results

## Automated

Command: `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`  
Environment: OpenJDK 21.0.13, Gradle 9.9.4, AGP 9.5.3, Kotlin 2.4.21, run 2026-12-12 on app 1.0.6
(`net.suhock.ktvolte`), with `spotlessCheck`.

**73 passed, 0 failed.** Lint: 0 errors, 4 warnings:

* `OldTargetApi`: intentional, targetSdk 36 (see TECHNICAL.md).
* `TrustAllX509TrustManager` ×3: inside the Kadb and BouncyCastle jars, not app code. Kadb's
  TLS goes only to the device's own adbd on `127.0.0.1`, which authenticates the app by its
  paired key.

### ConfigTest (3)

- pass: `keysMatchFrameworkNames`
- pass: `overridesAreExactlyTheTwoConfirmedValues`
- pass: `userAgentKeepsTokensLiteral`

### KtMatchTest (4)

- pass: `picksOnlyKtSubscriptionsIncludingEsim`
- pass: `rejectsOtherKoreanCarriers`
- pass: `dualKtAppliesToBoth`
- pass: `matchesKt`

### ParseTest (7)

- pass: `instrumentFailureHasNoResult`
- pass: `instrumentResults`
- pass: `pairingCodeOnly`
- pass: `pairingHostPortAndCode`
- pass: `ids`
- pass: `pairingPortAndCode`
- pass: `pairingRejectsGarbage`

### RestorationDecisionTest (15)

- pass: `noWriteWhenAlreadyApplied`
- pass: `nothingWhenApplied`
- pass: `waitUntilKtConfigLoaded`
- pass: `fixWhenUaMissing`
- pass: `applyNowOverridesDisabledAuto`
- pass: `waitWithoutSubscriptions`
- pass: `noKtNothingToDo`
- pass: `staleOverrideOnSwappedSimIsCleared`
- pass: `unloadedForeignSimDoesNotBlock`
- pass: `applyNowRewritesEvenIfPresent`
- pass: `callOnOtherSimAlsoWaits`
- pass: `fixWhenVolteMissing`
- pass: `disabledAutoDoesNothing`
- pass: `refreshKeyBeforeAdbAuthorizationExpires`
- pass: `neverInterruptsCall`

### RetryTest (5)

- pass: `exponential`
- pass: `capped`
- pass: `bounded`
- pass: `noOverflow`
- pass: `totalWaitAboutADay`

### StatusTest (7)

- pass: `noPermission`
- pass: `noKt`
- pass: `readyOnlyWhenImsRegistered`
- pass: `nativeConfigMakesAppUnneeded`
- pass: `appliedWinsOverMissingSetup`
- pass: `reasonsInOrder`
- pass: `nativeClassification`

### Spake25519Test (32)

Vendored spake2-java's own suite, BoringSSL vectors included: all pass

## Bugs found on Android and fixed

| # | Found on | Symptom | Cause | Fixed in |
|---|---|---|---|---|
| 1 | Emulator and Pixel | Entering only the 6-digit pairing code crashed the app; the restarted setup job crashed again | `Adb.nsdPort()` shut down its executor in `finally`, but NsdManager still delivers callbacks (`onServiceInfoCallbackUnregistered`) afterwards: `RejectedExecutionException` on `ConnectivityThread`. mDNS discovery itself worked (port found in ~50 ms) | 1.0.1: direct executor, never shut down |
| 2 | Emulator | App process crashed at the end of a broker run that had succeeded; no `result=ok`, wireless debugging left on until the next run | Only one UiAutomation client can be registered. If another one (here: `uiautomator dump`) connects during the ~35 s run, `Instrumentation.finish()` → `UiAutomation.disconnect()` throws `IllegalStateException: UiAutomationService … not registered!` on the instrumentation thread | 1.0.3: `Broker.finishSafely()` drops the stale connection and finishes again; the result carries `warning=UiAutomation taken over…` |
| 3 | Pixel (Android 17) | Pairing succeeded, then "KT VoLTE pairing failed / cannot restore: Developer options are off" although they were on | Android 17 redacts developer state for third-party apps: `development_settings_enabled` and `adb_wifi_enabled` read 0 | 1.0.2: on API 37+ a 0 means "unknown"; wireless debugging is detected by adbd's loopback port (TECHNICAL.md) |

Found while reviewing the restoration logic and fixed in 1.0.4:

| # | Symptom | Cause | Fix |
|---|---|---|---|
| 4 | After a boot on an untrusted Wi-Fi, restoration could start up to 1 h after reaching a trusted Wi-Fi, and gave up after about a day | Each retry on the untrusted connection used an attempt and doubled the delay; nothing reacted to the network change | Waiting on an untrusted connection uses no attempts; a cellular-constrained job re-arms restoration when the phone leaves that Wi-Fi; 15-minute fallback (TECHNICAL.md, "Untrusted Wi-Fi first") |
| 5 | Launcher icon: small handset in the top-left of the circle | `scaleX`/`scaleY` set on a `<path>`, where Android ignores them | Moved to the `<group>` |

A side effect of bugs 1 and 2: when the process died during the setup job, JobScheduler re-ran
the job with the already-used pairing code, which failed (`ECONNREFUSED`) and posted "pairing
failed" although pairing had succeeded. With both bugs fixed, the job no longer dies.

## Emulator (Android 16)

Environment: Android Emulator 37.3.10 on Windows with WHPX acceleration; image `android-36`
`google_apis_playstore` x86_64, `user` build `BP22.250325.006`. The AVD's modem-simulator SIM
profile was changed to IMSI `450080000000000` with a 2-digit MNC (`EF_AD`), and the network
operator list to `45008`. Android identified the SIM as KT, carrier ID 1890. The emulator
regenerates these files on every launch, so they were made read-only after patching.

App 1.0.0, unless stated otherwise:

| Scenario | Result |
|---|---|
| KT detection | Pass: "KT detected: slot 1 SIM (sub 1)" |
| Pairing with the code only | **Fail: bug 1** |
| Pairing with `PORT CODE`, setup grants | Pass: paired; `WRITE_SECURE_SETTINGS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS` granted; deviceidle whitelist added |
| Apply Now, wireless debugging off | Pass: wireless debugging on ~33 s, then off; `result=ok verified=true`; both keys in `mOverrideConfigs` |
| Apply Now while `uiautomator dump` runs | **Fail on 1.0.0: bug 2** (reproduced on demand). **Pass on 1.0.3**: `result=ok verified=true warning=UiAutomation taken over…`, no app crash, wireless debugging back off |
| Reboot (wireless debugging left on by a crash) | Pass: boot cleanup turned it off; restored ~16 s after boot; turned off again at 48 s; log `BOOT_COMPLETED` → `FIX: override missing` → `broker: … result=ok` |
| Restore Defaults | Pass: `cleared=1 verified=true`; UA *Missing*; automatic restoration disabled; no pending job |
| Wi-Fi off across a reboot, then on | Pass: no attempts while offline (job waits on CONNECTIVITY); applied ~11 s after Wi-Fi returned |
| IMS registration | Not testable: the emulator has no active IMS service (`not_registered`) |

The emulator's KT carrier config already has `carrier_volte_available_bool = true`, so only the
user agent shows a before/after difference there.

### Untrusted Wi-Fi at boot, trusted Wi-Fi later (app 1.0.4, `dev.ktvolte` build)

Setup: "Revoke USB debugging authorizations" (clears trusted networks and pairings), then the
app was paired with wireless debugging allowed for that connection only, so the emulator's
Wi-Fi was untrusted after the reboot. A KT data APN was added so the emulator has mobile data
(it had none after the SIM change).

| Check | Result |
|---|---|
| Boot on the untrusted Wi-Fi | Pass: app enabled wireless debugging, Android refused and prompted once; log `ADB: UNTRUSTED_WIFI`, then waiting; no attempt used |
| Jobs while on that Wi-Fi | Pass: restoration job at 15 min; left-Wi-Fi job pending, its cellular constraint **unsatisfied while on Wi-Fi** although mobile data was up |
| Wi-Fi off with mobile data | Pass: left-Wi-Fi job ran (`left the untrusted Wi-Fi; waiting for the next Wi-Fi`) |
| Wi-Fi on again (now trusted) | Restoration job ran within seconds of the reconnect. Here it found the override already in place, written by an overlapping run started 8 s before Wi-Fi was turned off, so this run did not itself show the final write; writing on a trusted Wi-Fi is covered by the other tests |
| Wi-Fi off with no mobile data | Left-Wi-Fi job cannot run (no network); restoration falls back to the 15-minute check |
| First attempt (1.0.4 draft) with a `PendingIntent` network callback | **Fail**: the request was released 5 s after its first delivery (`dumpsys connectivity`: REGISTER → RELEASE), so reconnecting Wi-Fi woke nothing. Replaced by the job design above |

Also verified on the emulator with 1.0.4: pairing with the code only, and Apply Now after the
pairing was revoked (`setup needed: not paired`).

Package rename: from 1.0.4 the application ID is `net.suhock.ktvolte` (was `dev.ktvolte`).
Android treats it as a different app, so it installs next to the old one and needs its own
pairing and setup. The renamed build was checked on the emulator: launch, KT detection, the
fixed icon, no crashes.

### Allow once on an untrusted Wi-Fi (app 1.0.5)

Setup as above: after "Revoke USB debugging authorizations" the app was re-paired with wireless
debugging allowed for that connection only ("Always allow" not ticked), so every reboot started
on an untrusted Wi-Fi. The revoke also removes the app's pairing: the first boot after it
reached adbd one second after Allow and was then rejected as not paired, as expected.

| Check | Result |
|---|---|
| Reboot, tap Allow (not "Always") in Android's boot dialog | Pass: dialog 13 s after boot; Allow 10:38:34; override 10:38:37; wireless debugging off 10:39:11 |
| Reboot, dialog left unanswered | Pass: after 60 s `ADB: UNTRUSTED_WIFI … did not start within 60 s`, no attempt used, notification "KT VoLTE not applied: Wi-Fi not trusted"; Android's dialog still on screen |
| Then Cancel on that dialog, **Apply on this Wi-Fi** in the notification, Allow | Pass: button 10:41:23, new dialog at once, Allow 10:41:25, override 10:41:28, wireless debugging off; the "not trusted" notification replaced |
| Reboot, dialog left unanswered, Allow tapped after the app gave up, then the button | Pass: wireless debugging came on with no run using it; the button run used it **without a second dialog**, override 3 s later, then turned it off |
| Crashes | None in `logcat -b crash` |

Not tested: an Allow tapped late and never followed by the button (the next automatic run or
boot should turn wireless debugging off; until then it stays on, up to the 15-minute check).

### Screen, tile, notifications and Korean (app 1.0.6)

Same emulator; Wi-Fi still untrusted (Allow without "Always allow").

| Check | Result |
|---|---|
| Top line with values applied, IMS not registered (emulator) | Pass: *KT settings applied*, with the not-registered explanation; raw IMS codes only in the log |
| Quick Settings tile | Pass: added with `cmd statusbar add-tile`; shows *Applied*; tap → panel closes, app opens, Android's dialog on top; Allow → applied 34 s later |
| First draft of the tile tap (panel left open) | **Fail**: Android's dialog opened behind Quick Settings and the run timed out after 60 s. Fixed: the tap also opens the app |
| Notification channels | Pass: *applied, not registered yet* on the silent `info` channel; "not trusted" notification removed once applied; the old `status` channel deleted |
| "Trust this Wi-Fi" tip | Pass: posted once, after an apply that needed Android's Allow |
| Korean (`cmd locale set-app-locales … ko-KR`) | Pass: screen and tile subtitle in Korean |
| Setup checklist after clearing the app's data | Pass: phone access and notification steps with Allow buttons; Developer options, Wi-Fi and permissions ticked; **Start pairing** opened Developer options scrolled to Wireless debugging, highlighted; after pairing with the code the checklist disappeared and the values were applied |
| "Without this app" after a reboot | Pass: *VoLTE on, but without the KT user agent* (the emulator's KT config has VoLTE on) |
| "Without this app" after a data wipe mid-boot (first draft) | **Fail**: *Not needed any more*, because the override from earlier in the boot was taken for KT's own values. Fixed: recorded only after this boot's `BOOT_COMPLETED`; now *Not checked since the phone started* until the next boot |
| Share diagnostic log | Pass: share sheet with the header (app and Android version, `450-08`, setup state) and the log |
| Crashes | None |

## Pixel 9 Pro (Android 17)

Device: Pixel 9 Pro (`caiman`), build `CP4A.261205.008.B2`, security patch 2026-12-05, `user`
build. Dual SIM: KT in slot 1 (sub 5, carrier ID 1890) and a non-KT SIM in slot 2. Before
installation, slot 1 had `carrier_volte_available_bool = false` and no runtime overrides.
Shizuku and Pixel IMS not running.
Observed over wireless ADB from a PC (logcat, `dumpsys`), not by driving the phone's UI.

| App | Scenario | Result |
|---|---|---|
| 1.0.0 | Setup, code only | **Fail: bug 1** (crash twice; no override written) |
| 1.0.1 | Setup, code only | Pairing **pass** (mDNS found the port, no crash); grants **fail: bug 3** |
| 1.0.2 | Setup, code only | Pass: paired; `WRITE_SECURE_SETTINGS` granted; deviceidle whitelist added |
| 1.0.2 | Apply | Pass: `overrideConfig: subId=5` with exactly the two values; slot 2 untouched (`mOverrideConfigs: null`) |
| 1.0.2 | IMS registration | Pass: 4 s after the override, Shannon IMS `onRegistered`, `IMS_REGISTRATION_CHANGED_REGISTERED` on WWAN with a KT P-CSCF |
| 1.0.2 | Reboot, wireless debugging left on | Pass: `BOOT_COMPLETED` 19:57:29; Android re-enabled wireless debugging on the trusted Wi-Fi; broker run 19:58:00; override 19:58:01; IMS re-registered 19:58:05; no crash |
| 1.0.2 | Reboot, wireless debugging off | Pass, as reported by the owner from the app screen (no logs captured: the PC's ADB connection drops when wireless debugging is off) |

Not yet performed on the Pixel (see HARDWARE_TEST.md): calls staying on LTE (§3), Wi-Fi loss
(§5), the recovery paths (§6), Restore Defaults (§7), long uptime (§8). The Pixel runs app
1.0.3 (`dev.ktvolte`); its bug 2 fix and everything in 1.0.4 have been tested on the emulator only.
