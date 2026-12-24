package net.suhock.ktvolte

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.os.Bundle
import android.os.PersistableBundle
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.telephony.ims.ImsManager
import android.telephony.ims.RegistrationManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Started by the app through its own local ADB shell:
 * `am instrument -w --no-restart -e apply 3 -e clear 4 net.suhock.ktvolte/.Broker`.
 *
 * Because `am` (uid shell) starts it, the UiAutomation connection belongs to the shell and the
 * public UiAutomation.adoptShellPermissionIdentity() lends this app the shell's MODIFY_PHONE_STATE
 * and READ_PRECISE_PHONE_STATE. Telephony still sees this app's uid, which Android 17 requires
 * (it rejects overrideConfig from the shell uid itself).
 *
 * The onCreate()/start() structure and connectUiAutomation() are adapted from Pixel IMS's BrokerInstrumentation.kt
 * by kyujin-cho (GPL-3.0, https://github.com/kyujin-cho/pixel-volte-patch). The approach itself comes from IMS for
 * Pixel by svenuks (https://github.com/svenuks/ImsForPixel).
 *
 * Crash avoidance (the app must survive the change it makes): `--no-restart` stops AMS from
 * force-stopping the app at start and at finish, no hidden IActivityManager delegate API is used
 * (Android 17 removed stopDelegateShellPermissionIdentity()), and every Throwable is reported
 * through the result bundle instead of escaping the instrumentation thread.
 */
class Broker : Instrumentation() {
    private var args = Bundle()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        args = arguments ?: Bundle()
        start() // onStart() runs on a separate instrumentation thread, off the app's main thread
    }

    override fun onStart() {
        val out = Bundle()
        val code = try {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/telephony/")
            val ui = connectUiAutomation()
            // Only the permissions the work needs, not everything the shell holds.
            ui.adoptShellPermissionIdentity(MODIFY_PHONE_STATE, READ_PRECISE_PHONE_STATE, READ_PRIVILEGED_PHONE_STATE)
            try {
                work(out)
            } finally {
                runCatching { ui.dropShellPermissionIdentity() }
            }
            Activity.RESULT_OK
        } catch (t: Throwable) {
            out.putString("error", t.toString().take(400))
            Activity.RESULT_CANCELED
        }
        finishSafely(code, out)
    }

    /**
     * Instrumentation.finish() first disconnects our UiAutomation connection. Only one UiAutomation client can be
     * registered at a time: if another one (uiautomator, another instrumentation) connected during the run, the
     * system has already unregistered ours, disconnect() throws IllegalStateException ("UiAutomationService ... not
     * registered!") on this thread, and the app process dies before `am instrument` gets the results, although the
     * work is done. Then forget the stale connection and finish again, so the results are still reported.
     */
    private fun finishSafely(code: Int, out: Bundle) {
        try {
            finish(code, out)
        } catch (e: RuntimeException) {
            out.putString("warning", "UiAutomation taken over by another client: ${e.message.orEmpty().take(120)}")
            // Private framework field; HiddenApiBypass reads it without the non-SDK interface checks.
            HiddenApiBypass.getInstanceFields(Instrumentation::class.java).first { it.name == "mUiAutomation" }
                .apply { isAccessible = true }.set(this, null)
            finish(code, out)
        }
    }

    private fun connectUiAutomation(): UiAutomation {
        // Only the permission identity is needed: never connect to (or disturb) accessibility services.
        repeat(5) {
            runCatching { getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY) }.getOrNull()?.let { return it }
            Thread.sleep(500)
        }
        error("UiAutomation unavailable (instrumentation must be started by the shell)")
    }

    @SuppressLint("MissingPermission") // runs with the adopted shell permission identity
    private fun work(out: Bundle) {
        val ctx = context
        val ccm = ctx.getSystemService(CarrierConfigManager::class.java)
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val sm = ctx.getSystemService(SubscriptionManager::class.java)
        val apply = Parse.ids(args.getString("apply"))
        val clear = Parse.ids(args.getString("clear"))
        // Re-check inside the privileged context: KT values only ever go to a KT subscription.
        for (id in apply) {
            val info = sm.getActiveSubscriptionInfo(id) ?: error("subscription $id is not active")
            check(Kt.isKt(info.mccString, info.mncString)) { "subscription $id is not KT" }
        }
        val touched = clear + apply
        fun idle() = touched.all {
            tm.createForSubscriptionId(it).callStateForSubscription ==
                TelephonyManager.CALL_STATE_IDLE
        }
        if (!idle()) return out.putString("result", "busy")

        val override = CarrierConfigManager::class.java.getMethod(
            "overrideConfig",
            Int::class.javaPrimitiveType,
            PersistableBundle::class.java,
        )
        val bundle = PersistableBundle().apply {
            Kt.OVERRIDES.forEach { (k, v) -> if (v is Boolean) putBoolean(k, v) else putString(k, v as String) }
        }
        // null clears every runtime override of that slot; non-null merges into existing overrides.
        clear.forEach { override.invoke(ccm, it, null) }
        apply.forEach { override.invoke(ccm, it, bundle) }

        // Effective values, as any app reads them (the loader applies overrides on its handler thread).
        fun ours(id: Int) = ccm.getConfigForSubId(id, Kt.KEY_VOLTE, Kt.KEY_UA).let {
            it.getBoolean(Kt.KEY_VOLTE) &&
                it.getString(Kt.KEY_UA) == Kt.UA
        }
        var verified = false
        for (i in 0 until 20) {
            if (apply.all(::ours) && clear.none(::ours)) {
                verified = true
                break
            }
            Thread.sleep(250)
        }
        out.putString("applied", apply.joinToString(","))
        out.putString("cleared", clear.joinToString(","))
        out.putString("verified", verified.toString())

        // One IMS restart per write so the IMS stack re-registers with the new user agent.
        // Never during a call; the modem itself is not touched.
        val resetIms = TelephonyManager::class.java.getMethod("resetIms", Int::class.javaPrimitiveType)
        if (idle()) {
            touched.forEach { id ->
                SubscriptionManager.getSlotIndex(id).takeIf { it >= 0 }?.let { resetIms.invoke(tm, it) }
            }
            Thread.sleep(3000) // let the old registration drop before polling, so it is not reported
        } else {
            out.putString("ims_reset", "skipped: call in progress")
        }

        val ims = ctx.getSystemService(ImsManager::class.java)
        for (id in apply) {
            var state = "unknown"
            for (i in 0 until 30) {
                state = registration(ims, id)
                if (state == "registered") break
                Thread.sleep(1000)
            }
            out.putString("ims.$id", state)
        }
        out.putString("result", if (verified) "ok" else "unverified")
    }

    @SuppressLint("MissingPermission")
    private fun registration(ims: ImsManager, subId: Int): String {
        val q = LinkedBlockingQueue<Int>()
        runCatching { ims.getImsMmTelManager(subId).getRegistrationState({ it.run() }) { q.offer(it) } }
        return when (q.poll(3, TimeUnit.SECONDS)) {
            RegistrationManager.REGISTRATION_STATE_REGISTERED -> "registered"
            RegistrationManager.REGISTRATION_STATE_REGISTERING -> "registering"
            RegistrationManager.REGISTRATION_STATE_NOT_REGISTERED -> "not_registered"
            else -> "unknown"
        }
    }

    private companion object {
        const val MODIFY_PHONE_STATE = "android.permission.MODIFY_PHONE_STATE"
        const val READ_PRECISE_PHONE_STATE = "android.permission.READ_PRECISE_PHONE_STATE"

        /** ImsMmTelManager.getRegistrationState() is refused without it (Android 16). */
        const val READ_PRIVILEGED_PHONE_STATE = "android.permission.READ_PRIVILEGED_PHONE_STATE"
    }
}
