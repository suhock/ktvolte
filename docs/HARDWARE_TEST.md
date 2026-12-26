# Manual hardware test procedure (Pixel 9 Pro, KT)

Steps 1, 2, and 4 have been completed on a Pixel 9 Pro running Android 17. Steps 3 and 5–8 have not been done yet. Record your results in the table at the end, including the date, build (`ro.build.id`), security patch, and app version. See [TEST_RESULTS.md](TEST_RESULTS.md) for details of each run.

Before you start, make sure that the KT SIM or eSIM is active and that you have selected "Always allow" for wireless debugging on your home Wi-Fi. Pixel IMS and Shizuku must not be running, so uninstall them or at least don't open them. A PC with `adb` is optional and is only needed for the log commands. You can also check everything in the app's diagnostic log.

## 0. Baseline (before installing)

1. Reboot the phone. In the dialer, enter `*#*#4636#*#*`, open Phone information, and write down the "Voice network type".
2. Call a landline or another phone and write down what happens. Without the override, the data network should drop to 3G/2G during the call, or the call should fail.

## 1. One-time setup

1. Install the latest `dist/KtVolte-<version>.apk` and open it. Allow the phone and notification permissions.
2. If Developer options are not enabled yet, go to Settings → About phone and tap Build number seven times.
3. Go to Developer options → Wireless debugging, turn it **on**, and select "Always allow on this network".
4. In the app, tap **Start pairing**. This opens Developer options with Wireless debugging highlighted. Open it, tap **Pair device with pairing code**, and leave that dialog open.
5. Pull down the notification shade, tap **Enter code** on the "Pair KT VoLTE" notification, enter the six-digit code, and send it. If the app says it couldn't find the pairing service, enter `PORT CODE` instead, using the port shown under "IP address & Port".
6. Within about a minute, you should see the notification "KT VoLTE paired". The top of the app screen should then show *VoLTE ready on KT*. Under **Details**, *KT SIM* should show the correct slot, *VoLTE setting* and *KT user agent* should both be *Applied*, and *VoLTE registration* should be *Registered*. The **Automatic restoration** switch should be on. The log should contain `broker: … result=ok … verified=true`.
7. **Check for crashes.** The app must stay open and responsive the whole time. If you have a PC connected, `adb logcat -b crash -d` must not show anything for `net.suhock.ktvolte`.
8. You can now turn Wireless debugging off. The app will turn it on and off as needed.

## 2. Effective configuration (PC, optional)

```sh
adb shell dumpsys carrier_config | grep -E "carrier_volte_available_bool|ims_user_agent_string"
adb shell dumpsys telephony.registry | grep -i -E "mImsRegistration|VoiceRegState"
```

The output should show `carrier_volte_available_bool = true` and the exact user agent string, with `#MODEL#` and `#BUILD#` still in their literal form.

## 3. Calls stay on LTE

1. Enter `*#*#4636#*#*` and open Phone information. "Voice network type" should be **LTE**, not UMTS or GSM.
2. Go to Settings → Network & internet → SIMs → KT and check that the "VoLTE"/"4G calling" switch is on. This only shows that the switch is available. To confirm that VoLTE is working, check *VoLTE registration* in the app as described in step 1.6.
3. Make a call that lasts at least 30 seconds. During the call, Phone information must still show **LTE** for both voice and data. Mobile data must also keep working, which you can check by turning Wi-Fi off and opening a web page. If the call had fallen back to 3G/2G, data would slow down to 3G or stop working.
4. Receive a call and check the same things.
5. Optionally, run `adb logcat -b radio -d | grep -i -E "ims|sip|TTA-VoLTE"` on a PC to see the IMS REGISTER request. The expanded user agent must be `TTA-VoLTE/3.0 Pixel 9 Pro/<build id> …`.

## 4. Reboot restoration (the main acceptance test)

1. Make sure that the phone is connected to the trusted Wi-Fi and that Wireless debugging is **off**.
2. Reboot the phone and unlock it, but don't open the app.
3. Wait 2–3 minutes, and then open the app. Opening the app does not start a restore by itself. The top of the screen should show *VoLTE ready on KT*. Under **Details**, you should see *Applied / Applied / Registered* and a new *Last applied* time. The log should contain the following entries, in this order: `BOOT_COMPLETED`, `FIX: override missing`, `broker: … result=ok`.
4. Check that Wireless debugging is **off** again in Developer options.
5. Repeat section 3 to check that calls stay on LTE.

## 5. Wi-Fi loss and return

1. Turn Wi-Fi off and reboot the phone. Unlock it and wait 3 minutes. The top of the app screen should show *Waiting for Wi-Fi*, and *VoLTE setting* should be *Not applied*. The log should show that the job is waiting and has not made any attempts, and the app should not keep sending notifications.
2. Turn Wi-Fi on and connect to a trusted network. The status should change to *Applied* within about a minute.
3. Optionally, reboot the phone while using an untrusted Wi-Fi network. Android should show "Allow wireless debugging on this network?" once. Cancel it. The app must not cause it to appear again during the same connection. After about a minute, you should see the notification "KT VoLTE not applied: Wi-Fi not trusted". The log should show `waiting for a trusted Wi-Fi network (no attempt used)` once.
4. Continuing from step 3, turn mobile data on, leave that Wi-Fi network, and then connect to the trusted one. The log should show `left the untrusted Wi-Fi; waiting for the next Wi-Fi`, and the status should change to *Applied* within about a minute of connecting. If mobile data is off, this should happen within 15 minutes of connecting.
5. Reboot the phone while using an untrusted Wi-Fi network (one where you haven't selected "Always allow"). When Android's dialog appears, tap **Allow** without selecting "Always allow". The status should change to *Applied* within seconds, and wireless debugging should be turned off again afterwards.
6. Reboot the phone on the same Wi-Fi network, but don't respond to the dialog. The app's notification should appear after about a minute. Tap **Apply on this Wi-Fi**, and then tap Allow. The status should change to *Applied*, and the notification should disappear.

## 6. Other recovery paths

| Action | Expected result |
|---|---|
| Turn airplane mode on for 10 seconds, and then turn it off | The values stay *Applied*, and the log doesn't show a new write |
| Remove and reinsert the physical KT SIM, or disable and re-enable the KT eSIM | The values are *Applied*, with no more than one write |
| Switch the eSIM slot to a non-KT profile | The log shows `stale override on non-KT SIM`, and then that it was cleared. The KT values are not applied to the other carrier |
| Force-stop `com.android.phone` (from a PC, use `adb shell am crash com.android.phone` if the phone allows it) | The overrides are lost and then restored within about a minute |
| Tap **Apply now** during a call | The log shows `call in progress`. Nothing is written until the app tries again after the call |

## 7. Restore defaults

1. Tap **Restore defaults**, and then tap **Restore** to confirm. The top of the screen should show *Not applied: automatic restoration is off*. Under **Details**, *VoLTE setting* and *KT user agent* should both be *Not applied*. The **Automatic restoration** switch should be off, and the log should contain `broker: … cleared=<subId> … result=ok`.
2. Reboot the phone. The app should not apply anything, and the log should show `automatic restoration disabled`.
3. Turn on **Automatic restoration**. The settings should be applied again if you are on a trusted Wi-Fi network.

## 8. Long uptime (pairing expiry)

Leave the phone running for at least 8 days without rebooting, and then reboot it. Automatic restoration should still work without pairing again, because the app refreshes its ADB key about every 3.5 days. You can skip this test if you have turned on "Disable adb authorization timeout" in Developer options.

## Results

| Date | Build / patch | App | Step | Result | Notes |
|---|---|---|---|---|---|
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.0 | 1. One-time setup | Fail | Entered only the code. The app crashed during the mDNS lookup (bug 1 in TEST_RESULTS.md) and nothing was written |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.1 | 1. One-time setup | Fail | Pairing worked, but the app then reported "Developer options are off" because Android 17 hides developer settings from apps (bug 3) |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 1. One-time setup | Pass | Entered only the code. The permissions were granted, the status was *Applied*, and IMS registered with KT (P-CSCF from KT). There were no crashes in `logcat -b crash` |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 2. Effective configuration | Pass | Both values were in `mOverrideConfigs` for phone 0 (KT, sub 5). Phone 1 (non-KT SIM) was `null` |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 4. Reboot, wireless debugging left on | Pass | The override was applied about a minute after boot (19:58:01), and IMS registered again at 19:58:05. Wireless debugging was correctly left on |
| 2026-12-11 | CP4A.261205.008.B2 / 2026-12-05 | 1.0.2 | 4. Reboot, wireless debugging off | Pass | Reported by the owner based on the app screen. No logs were captured |
| | | | 3, 5, 6, 7, 8 | Not run | |
