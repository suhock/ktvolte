# Test results

## Automated

Command: `./gradlew testDebugUnitTest :spake2:test lintDebug assembleRelease`  
Environment: OpenJDK 21.0.13, Gradle 9.9.4, AGP 9.5.3, and Kotlin 2.4.21. The tests were run together with `spotlessCheck` on 2026-12-12 using app version 1.0.6 (`net.suhock.ktvolte`).

**73 passed, 0 failed.** Lint reported 0 errors and 4 warnings:

* `OldTargetApi`: The app targets SDK 36 intentionally (see TECHNICAL.md).
* `TrustAllX509TrustManager` ×3: These are in the Kadb and BouncyCastle jars, not in the app's code. Kadb only uses TLS to connect to the phone's own adbd on `127.0.0.1`, which authenticates the app by its paired key.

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

This is the test suite included with spake2-java, including the BoringSSL vectors. All tests passed.

## Bugs found on Android and fixed

| # | Found on | Symptom | Cause | Fixed in |
|---|---|---|---|---|
| 1 | Emulator and Pixel | The app crashed when only the 6-digit pairing code was entered, and crashed again when the setup job restarted | `Adb.nsdPort()` shut down its executor in `finally`, but NsdManager still delivers callbacks (`onServiceInfoCallbackUnregistered`) afterwards: `RejectedExecutionException` on `ConnectivityThread`. mDNS discovery itself worked (port found in ~50 ms) | 1.0.1: direct executor, never shut down |
| 2 | Emulator | The app process crashed at the end of a successful broker run. `result=ok` was never reported, and wireless debugging stayed on until the next run | Only one UiAutomation client can be registered. If another one (here: `uiautomator dump`) connects during the ~35 s run, `Instrumentation.finish()` → `UiAutomation.disconnect()` throws `IllegalStateException: UiAutomationService … not registered!` on the instrumentation thread | 1.0.3: `Broker.finishSafely()` drops the stale connection and finishes again; the result carries `warning=UiAutomation taken over…` |
| 3 | Pixel (Android 17) | Pairing succeeded, then "KT VoLTE pairing failed / cannot restore: Developer options are off" although they were on | Android 17 redacts developer state for third-party apps: `development_settings_enabled` and `adb_wifi_enabled` read 0 | 1.0.2: on API 37+ a 0 means "unknown"; wireless debugging is detected by adbd's loopback port (TECHNICAL.md) |

The following bugs were found while reviewing the restoration logic and were fixed in 1.0.4:

| # | Symptom | Cause | Fix |
|---|---|---|---|
| 4 | After booting on an untrusted Wi-Fi network, it could take up to 1 h for restoration to start once the phone was on a trusted network. The app also gave up after about a day | Each retry on the untrusted connection used up an attempt and doubled the delay, and the app did not respond when the network changed | Waiting on an untrusted connection no longer uses up attempts. A job that requires a cellular network schedules restoration again when the phone leaves that Wi-Fi network, and the app also checks every 15 minutes (TECHNICAL.md, "Moving from an untrusted to a trusted Wi-Fi network") |
| 5 | The handset in the launcher icon was too small and appeared in the top-left of the circle | `scaleX`/`scaleY` set on a `<path>`, where Android ignores them | Moved to the `<group>` |

Bugs 1 and 2 also had a side effect. When the process died during the setup job, JobScheduler ran the job again with a pairing code that had already been used. This failed (`ECONNREFUSED`), and the app showed "pairing failed" even though pairing had succeeded. Now that both bugs are fixed, the job no longer dies.

## Emulator (Android 16)

Environment: Android Emulator 37.3.10 on Windows with WHPX acceleration, using the `android-36` `google_apis_playstore` x86_64 image (`user` build `BP22.250325.006`). To simulate a KT SIM, the SIM profile in the AVD's modem simulator was changed to IMSI `450080000000000` with a 2-digit MNC (`EF_AD`), and the network operator list was changed to `45008`. Android identified the SIM as KT, carrier ID 1890. The emulator regenerates these files each time it starts, so they were made read-only after the changes.

These tests used app version 1.0.0 unless stated otherwise:

| Scenario | Result |
|---|---|
| KT detection | Pass: "KT detected: slot 1 SIM (sub 1)" |
| Pairing with the code only | **Fail: bug 1** |
| Pairing with `PORT CODE`, setup grants | Pass: paired; `WRITE_SECURE_SETTINGS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS` granted; deviceidle whitelist added |
| Apply now, wireless debugging off | Pass: wireless debugging on ~33 s, then off; `result=ok verified=true`; both keys in `mOverrideConfigs` |
| Apply now while `uiautomator dump` runs | **Fail on 1.0.0: bug 2** (reproduced on demand). **Pass on 1.0.3**: `result=ok verified=true warning=UiAutomation taken over…`, no app crash, wireless debugging back off |
| Reboot (wireless debugging left on by a crash) | Pass: boot cleanup turned it off; restored ~16 s after boot; turned off again at 48 s; log `BOOT_COMPLETED` → `FIX: override missing` → `broker: … result=ok` |
| Restore defaults | Pass: `cleared=1 verified=true`; UA *Missing*; automatic restoration disabled; no pending job |
| Wi-Fi off across a reboot, then on | Pass: no attempts while offline (job waits on CONNECTIVITY); applied ~11 s after Wi-Fi returned |
| IMS registration | Not testable: the emulator has no active IMS service (`not_registered`) |

The emulator's KT carrier config already includes `carrier_volte_available_bool = true`, so only the user agent changes when the app applies its settings there.

### Booting on an untrusted Wi-Fi network and then moving to a trusted one (app 1.0.4, `dev.ktvolte` build)

To prepare for this test, "Revoke USB debugging authorizations" was used to clear all trusted networks and pairings. The app was then paired with wireless debugging allowed only for that connection, so the emulator's Wi-Fi network was untrusted after the reboot. A KT data APN was also added, because the emulator no longer had mobile data after the SIM change.

| Check | Result |
|---|---|
| Boot on the untrusted Wi-Fi | Pass: app enabled wireless debugging, Android refused and prompted once; log `ADB: UNTRUSTED_WIFI`, then waiting; no attempt used |
| Jobs while on that Wi-Fi | Pass: restoration job at 15 min; left-Wi-Fi job pending, its cellular constraint **unsatisfied while on Wi-Fi** although mobile data was up |
| Wi-Fi off with mobile data | Pass: left-Wi-Fi job ran (`left the untrusted Wi-Fi; waiting for the next Wi-Fi`) |
| Wi-Fi on again (now trusted) | The restoration job ran within seconds of reconnecting. However, an overlapping run that started 8 s before Wi-Fi was turned off had already written the override, so this test did not confirm the final write. The other tests cover writing on a trusted Wi-Fi network |
| Wi-Fi off with no mobile data | Left-Wi-Fi job cannot run (no network); restoration falls back to the 15-minute check |
| First attempt (1.0.4 draft) with a `PendingIntent` network callback | **Fail**: the request was released 5 s after its first delivery (`dumpsys connectivity`: REGISTER → RELEASE), so nothing happened when Wi-Fi reconnected. This was replaced with the jobs described above |

Pairing with only the code and using Apply now after the pairing was revoked (`setup needed: not paired`) were also verified on the emulator with 1.0.4.

The application ID changed from `dev.ktvolte` to `net.suhock.ktvolte` in 1.0.4. Android treats this as a different app, so it is installed alongside the old one and has to be paired and set up separately. The renamed build was tested on the emulator. It started, detected KT, and showed the corrected icon without any crashes.

### Allowing wireless debugging once on an untrusted Wi-Fi network (app 1.0.5)

The preparation was the same as above. After using "Revoke USB debugging authorizations", the app was paired again with wireless debugging allowed only for that connection ("Always allow" was not selected), so the Wi-Fi network was untrusted after every reboot. Revoking authorizations also removes the app's pairing. As expected, on the first boot afterwards, the app reached adbd one second after Allow was tapped but was rejected because it was not paired.

| Check | Result |
|---|---|
| Reboot, tap Allow (not "Always") in Android's boot dialog | Pass: dialog 13 s after boot; Allow 10:38:34; override 10:38:37; wireless debugging off 10:39:11 |
| Reboot, dialog left unanswered | Pass: after 60 s `ADB: UNTRUSTED_WIFI … did not start within 60 s`, no attempt used, notification "KT VoLTE not applied: Wi-Fi not trusted"; Android's dialog still on screen |
| Then Cancel on that dialog, **Apply on this Wi-Fi** in the notification, Allow | Pass: button 10:41:23, new dialog at once, Allow 10:41:25, override 10:41:28, wireless debugging off; the "not trusted" notification replaced |
| Reboot, dialog left unanswered, Allow tapped after the app gave up, then the button | Pass: wireless debugging came on with no run using it; the button run used it **without a second dialog**, override 3 s later, then turned it off |
| Crashes | None in `logcat -b crash` |

One case was not tested: tapping Allow late and then not using the button. The next automatic run or boot should turn wireless debugging off. Until then, it stays on, for as long as it takes for the next 15-minute check to run.

### Screen, tile, notifications and Korean (app 1.0.6)

These tests used the same emulator. The Wi-Fi network was still untrusted because "Always allow" had not been selected.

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
| "Without this app" after a data wipe mid-boot (first draft) | **Fail**: *Not needed any more*, because the app mistook an override written earlier in the same boot for KT's own values. Fixed: the app now records the values only after it receives `BOOT_COMPLETED`, and shows *Not checked since the phone started* until the next boot |
| Share diagnostic log | Pass: share sheet with the header (app and Android version, `450-08`, setup state) and the log |
| Crashes | None |

## Pixel 9 Pro (Android 17)

The tests used a Pixel 9 Pro (`caiman`) with the `user` build `CP4A.261205.008.B2` and the 2026-12-05 security patch. The phone had a KT SIM in slot 1 (sub 5, carrier ID 1890) and a non-KT SIM in slot 2. Before the app was installed, slot 1 had `carrier_volte_available_bool = false` and no runtime overrides. Shizuku and Pixel IMS were not running. The results were observed from a PC over wireless ADB using logcat and `dumpsys`. The phone's UI was not controlled from the PC.

| App | Scenario | Result |
|---|---|---|
| 1.0.0 | Setup, code only | **Fail: bug 1** (crash twice; no override written) |
| 1.0.1 | Setup, code only | Pairing **pass** (mDNS found the port, no crash); grants **fail: bug 3** |
| 1.0.2 | Setup, code only | Pass: paired; `WRITE_SECURE_SETTINGS` granted; deviceidle whitelist added |
| 1.0.2 | Apply | Pass: `overrideConfig: subId=5` with exactly the two values; slot 2 untouched (`mOverrideConfigs: null`) |
| 1.0.2 | IMS registration | Pass: 4 s after the override, Shannon IMS `onRegistered`, `IMS_REGISTRATION_CHANGED_REGISTERED` on WWAN with a KT P-CSCF |
| 1.0.2 | Reboot, wireless debugging left on | Pass: `BOOT_COMPLETED` 19:57:29; Android re-enabled wireless debugging on the trusted Wi-Fi; broker run 19:58:00; override 19:58:01; IMS re-registered 19:58:05; no crash |
| 1.0.2 | Reboot, wireless debugging off | Pass, as reported by the owner from the app screen (no logs captured: the PC's ADB connection drops when wireless debugging is off) |

The following tests from HARDWARE_TEST.md have not been done on the Pixel yet: calls staying on LTE (§3), Wi-Fi loss (§5), the other recovery paths (§6), Restore defaults (§7), and long uptime (§8). The Pixel is running app version 1.0.3 (`dev.ktvolte`). The fix for bug 2 in that version and all of the changes in 1.0.4 have only been tested on the emulator.
