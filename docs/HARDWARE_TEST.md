# Manual hardware test procedure (Pixel 9 Pro, KT)

Steps 1, 2 and 4 have been performed on a Pixel 9 Pro (Android 17); steps 3 and 5–8 have not.
Record the results (date, build `ro.build.id`, security patch, app version) in the table at the
end. Details of each run are in [TEST_RESULTS.md](TEST_RESULTS.md).

Prerequisites: KT SIM or eSIM active; home Wi-Fi with "Always allow" for wireless debugging;
Pixel IMS and Shizuku not running (uninstall them, or at least don't open them).
Optional PC with `adb` for the log commands. Every check can also be done in the app's
diagnostic log.

## 0. Baseline (before installing)

1. Reboot. In the dialer, enter `*#*#4636#*#*` → Phone information → note "Voice network type".
2. Place a call to a landline/another phone. Expected without the override: the data network
   drops to 3G/2G during the call (or the call fails); note what happens.

## 1. One-time setup

1. Install the latest `dist/KtVolte-<version>.apk`; open it. Allow the phone permission and notifications.
2. Settings → About phone → tap Build number 7× (if Developer options are not enabled yet).
3. Developer options → Wireless debugging → **on** → tick "Always allow on this network".
4. In the app tap **One-time setup**. Developer options open. Wireless debugging →
   **Pair device with pairing code**. Keep that dialog open.
5. Pull down the notification "Pair KT VoLTE" → **Enter code** → type the 6 digits → send.
   If it says the pairing service was not found, type `PORT CODE` (port from "IP address & Port").
6. Expected within ~1 min: notification "KT VoLTE paired". The app shows
   *Carrier: KT detected*, *VoLTE configuration: Applied*, *SIP user agent: Applied*,
   *IMS registration: Registered (checked …)*, *Automatic restoration: Enabled*, and the log has
   `broker: … result=ok … verified=true`.
7. **Crash check**: the app must stay open and responsive throughout. With a PC:
   `adb logcat -b crash -d` must show nothing for `net.suhock.ktvolte`.
8. You may now turn Wireless debugging off. The app turns it on and off by itself.

## 2. Effective configuration (PC, optional)

```sh
adb shell dumpsys carrier_config | grep -E "carrier_volte_available_bool|ims_user_agent_string"
adb shell dumpsys telephony.registry | grep -i -E "mImsRegistration|VoiceRegState"
```

Expected: `carrier_volte_available_bool = true` and the exact UA string with literal
`#MODEL#`/`#BUILD#`.

## 3. Calls stay on LTE

1. `*#*#4636#*#*` → Phone information: "Voice network type" = **LTE** (not UMTS/GSM).
2. Status bar: Settings → Network & internet → SIMs → KT → "VoLTE"/"4G calling" switch is on.
   (That only shows the switch exists; IMS registration is the real check, step 1.6.)
3. Place an outgoing call of ≥ 30 s. During the call, Phone information must still show
   **LTE** for both voice and data. Mobile data must keep working during the call (open a web
   page on cellular with Wi-Fi off). Over 3G/2G fallback, data would drop to 3G/stall.
4. Receive an incoming call; same checks.
5. Optional, PC: `adb logcat -b radio -d | grep -i -E "ims|sip|TTA-VoLTE"` shows the IMS
   REGISTER; the expanded user agent must read `TTA-VoLTE/3.0 Pixel 9 Pro/<build id> …`.

## 4. Reboot restoration (the main acceptance test)

1. Make sure you are on the trusted Wi-Fi and Wireless debugging is **off**.
2. Reboot. Unlock. Don't open the app.
3. Wait 2–3 minutes. Then open the app (opening it does not trigger anything by itself).
   Expected: *Applied / Applied / Registered*, a new "Last successful application" time, and in
   the log, in order: `BOOT_COMPLETED`, `FIX: override missing`, `broker: … result=ok`.
4. Developer options → Wireless debugging must be **off** again.
5. Repeat step 3 (calls on LTE).

## 5. Wi-Fi loss and return

1. Turn Wi-Fi off. Reboot. Unlock and wait 3 minutes. Expected: VoLTE *Missing*; the log shows
   the job waiting (no attempts, no notification spam).
2. Turn Wi-Fi on (trusted network). Expected within ~1 minute: *Applied*.
3. Optional: on an untrusted Wi-Fi, after a reboot, Android shows "Allow wireless debugging on
   this network?" once. Cancel it. The app must not show it again on the same connection, and
   after about a minute it notifies "KT VoLTE not applied: Wi-Fi not trusted". The log shows
   `waiting for a trusted Wi-Fi network (no attempt used)` once.
4. Continue from 3: leave that Wi-Fi (mobile data on), then join the trusted Wi-Fi. Expected:
   log `left the untrusted Wi-Fi; waiting for the next Wi-Fi`, then *Applied* within about a
   minute of joining. With mobile data off: *Applied* within 15 minutes of joining.
5. On an untrusted Wi-Fi (not "Always allow"), reboot. When Android's dialog appears, tap
   **Allow** without ticking "Always allow". Expected: *Applied* within seconds; wireless
   debugging off again afterwards.
6. Reboot on the same Wi-Fi and leave the dialog. After about a minute the app's notification
   appears. Tap **Apply on this Wi-Fi**, then Allow. Expected: *Applied*, the notification gone.

## 6. Other recovery paths

| Action | Expected |
|---|---|
| Airplane mode on, 10 s, off | Values stay *Applied*; log shows no new write |
| Pull and reinsert the physical KT SIM (or disable/enable the KT eSIM) | Values *Applied*, at most one write |
| Switch the eSIM slot to a non-KT profile | Log: `stale override on non-KT SIM` → cleared; the KT values are not on the other carrier |
| Force-stop `com.android.phone` (PC: `adb shell am crash com.android.phone`, if allowed) | Overrides lost → restored within ~1 min |
| During an active call, trigger Apply Now | Log: `call in progress`; nothing written; retried after the call |

## 7. Restore Defaults

1. Tap **Restore Defaults** → confirm. Expected: *Missing / Missing*, automatic restoration
   *Disabled*, log `broker: … cleared=<subId> … result=ok`.
2. Reboot. Expected: nothing is applied (log: `automatic restoration disabled`).
3. Tap **Enable automatic restoration** → it is applied again (on trusted Wi-Fi).

## 8. Long uptime (pairing expiry)

Leave the phone running ≥ 8 days without a reboot (or set Developer options → "Disable adb
authorization timeout" and skip this). Then reboot. Expected: automatic restoration still works
without re-pairing (the app refreshes its ADB key about every 3.5 days).

## Results

| Date | Build / patch | App | Step | Result | Notes |
|---|---|---|---|---|---|
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.0 | 1. One-time setup | Fail | Code only: app crashed in the mDNS lookup (bug 1 in TEST_RESULTS.md); nothing written |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.1 | 1. One-time setup | Fail | Paired, then "Developer options are off": Android 17 redacts developer settings for apps (bug 3) |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 1. One-time setup | Pass | Code only; grants done; *Applied*; IMS registered on KT (P-CSCF from KT); no crash in `logcat -b crash` |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 2. Effective configuration | Pass | Both values in `mOverrideConfigs` for phone 0 (KT, sub 5); phone 1 (non-KT SIM) `null` |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 4. Reboot, wireless debugging left on | Pass | Override ~1 min after boot (19:58:01), IMS re-registered 19:58:05; wireless debugging correctly left on |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 4. Reboot, wireless debugging off | Pass | Reported by the owner from the app screen; no logs captured |
| | | | 3, 5, 6, 7, 8 | Not run | |
