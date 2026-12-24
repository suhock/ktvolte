package net.suhock.ktvolte

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.quicksettings.TileService
import android.telephony.CarrierConfigManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** The restoration state machine: read state -> Policy.plan -> (wireless ADB -> Broker) -> verify -> record. */
object Restorer {
    private const val JOB_ID = 1
    const val SETUP_JOB_ID = 2

    /** One-off job that runs when the phone has left a Wi-Fi where wireless debugging was refused. */
    const val LEFT_WIFI_JOB_ID = 3

    /** Expedited job behind the "Apply on this Wi-Fi" notification button. */
    const val APPLY_JOB_ID = 4

    /** Notification about Wi-Fi that refused wireless debugging; removed once the config is applied. */
    const val UNTRUSTED_NOTIFICATION_ID = 3

    private const val CHANNEL_ACTION = "action"
    private const val CHANNEL_INFO = "info"

    /**
     * Fallback for moving straight from one Wi-Fi to another (no mobile-data gap).
     * Cheap: on the same untrusted connection a check uses no ADB.
     */
    private const val UNTRUSTED_WAIT_MS = 15 * 60_000L

    private const val DEFAULT_ADB_TIMEOUT_MS = 604_800_000L // 7 days, Android's default

    private val lock = Any()

    @Volatile
    var busy = false
        private set

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("state", Context.MODE_PRIVATE)

    fun log(ctx: Context, msg: String) = synchronized(this) {
        val file = File(ctx.filesDir, "log.txt")
        val old = if (file.exists()) file.readLines() else emptyList()
        val lines = old + "${stamp(System.currentTimeMillis())}  $msg"
        file.writeText(lines.takeLast(300).joinToString("\n", postfix = "\n"))
        prefs(ctx).edit().putLong("log_rev", System.nanoTime()).apply() // lets the UI refresh
    }

    fun stamp(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))

    /** Active subscriptions with their effective config, or null without READ_PHONE_STATE. */
    fun snapshot(ctx: Context): List<Sub>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val ccm = ctx.getSystemService(CarrierConfigManager::class.java)
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val infos = ctx.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty()
        return infos.map { info ->
            val id = info.subscriptionId
            val config = runCatching { ccm.getConfigForSubId(id, Kt.KEY_VOLTE, Kt.KEY_UA) }.getOrNull()
            val inCall =
                runCatching {
                    tm.createForSubscriptionId(id).callStateForSubscription != TelephonyManager.CALL_STATE_IDLE
                }.getOrDefault(false)
            Sub(
                subId = id,
                slot = info.simSlotIndex,
                mcc = info.mccString,
                mnc = info.mncString,
                embedded = info.isEmbedded,
                loaded = config != null && CarrierConfigManager.isConfigForIdentifiedCarrier(config),
                volte = config?.takeIf { it.containsKey(Kt.KEY_VOLTE) }?.getBoolean(Kt.KEY_VOLTE),
                ua = config?.getString(Kt.KEY_UA),
                inCall = inCall,
            )
        }
    }

    private fun adbTimeout(ctx: Context) =
        Settings.Global.getLong(ctx.contentResolver, "adb_allowed_connection_time", DEFAULT_ADB_TIMEOUT_MS)

    private fun plan(ctx: Context, subs: List<Sub>, force: Boolean): Plan {
        val p = prefs(ctx)
        // Some carriers never report an identified config; after a few tries proceed with what is loaded.
        val effective = if (p.getInt("attempt", 0) >= 3) subs.map { it.copy(loaded = true) } else subs
        return Policy.plan(
            subs = effective,
            auto = p.getBoolean("auto", true),
            force = force,
            paired = p.getBoolean("paired", false),
            now = System.currentTimeMillis(),
            lastAdbMs = p.getLong("last_adb", 0),
            keyTimeoutMs = adbTimeout(ctx),
        )
    }

    /** Cheap check from broadcasts: schedules the job only when work is needed. */
    fun check(ctx: Context, reason: String) {
        if (busy) return
        val subs = snapshot(ctx) ?: return
        recordNative(ctx, subs)
        refreshTile(ctx)
        val plan = plan(ctx, subs, false)
        when (plan.action) {
            Action.FIX, Action.REFRESH -> {
                log(ctx, "$reason: ${plan.why}")
                schedule(ctx, 0)
            }

            Action.WAIT -> {
                if (ctx.getSystemService(JobScheduler::class.java).getPendingJob(JOB_ID) == null) {
                    schedule(ctx, Retry.BASE_MS)
                }
            }

            Action.NONE -> {}
        }
    }

    fun schedule(ctx: Context, delayMs: Long) {
        val wifi = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val job =
            JobInfo
                .Builder(JOB_ID, ComponentName(ctx, RestoreJob::class.java))
                .setRequiredNetwork(wifi)
                .setMinimumLatency(delayMs)
                .build()
        ctx.getSystemService(JobScheduler::class.java).schedule(job)
    }

    private fun retry(ctx: Context, why: String): Long? {
        val p = prefs(ctx)
        val attempt = p.getInt("attempt", 0)
        val delay = Retry.delayMs(attempt)
        p.edit().putInt("attempt", attempt + 1).apply()
        if (delay == null) {
            notify(ctx, ctx.getString(R.string.n_gave_up_title), ctx.getString(R.string.n_gave_up_text, why))
            log(ctx, "giving up after $attempt attempts: $why")
        } else {
            log(ctx, "retry #${attempt + 1} in ${delay / 1000} s: $why")
        }
        return delay
    }

    /**
     * On a Wi-Fi connection where wireless debugging was refused: wait without using up retry attempts.
     * A job that needs mobile data runs as soon as the phone leaves this Wi-Fi: JobScheduler matches the network
     * constraint against the app's default network, which is cellular only once Wi-Fi is gone. That job re-arms the
     * restoration job, which then runs on the next Wi-Fi connection. (A PendingIntent network callback cannot do
     * this: it fires once, immediately for an already connected Wi-Fi, and Android releases it ~5 s later.)
     */
    private fun waitForTrustedWifi(ctx: Context, handle: Long): Long {
        val p = prefs(ctx)
        if (p.getLong("waiting_net", -1) != handle) {
            p.edit().putLong("waiting_net", handle).apply()
            log(ctx, "waiting for a trusted Wi-Fi network (no attempt used)")
        }
        val job =
            JobInfo
                .Builder(LEFT_WIFI_JOB_ID, ComponentName(ctx, RestoreJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_CELLULAR)
                .build()
        ctx.getSystemService(JobScheduler::class.java).schedule(job)
        return UNTRUSTED_WAIT_MS
    }

    /**
     * Runs one restoration pass. Returns the delay until the next try, or null when done.
     * [force] is a user request (Apply now, setup, the notification button); [fromNotification] reports the outcome
     * in a notification, since the user is not looking at the app.
     */
    fun run(ctx: Context, force: Boolean, network: Network?, fromNotification: Boolean = false): Long? =
        synchronized(lock) {
            runLocked(ctx, force, network, fromNotification)
        }

    private fun runLocked(ctx: Context, force: Boolean, network: Network?, fromNotification: Boolean): Long? {
        busy = true
        refreshTile(ctx)
        // Turns off wireless debugging left on by a crash or by an Allow tapped after a run stopped waiting.
        // A user request keeps it instead: withAdb uses it and turns it off afterwards.
        if (!force) Adb.cleanup(ctx)
        return try {
            pass(ctx, force, network, fromNotification)
        } catch (t: Throwable) {
            log(ctx, "unexpected: $t")
            retry(ctx, t.toString())
        } finally {
            busy = false
            refreshTile(ctx)
        }
    }

    private fun pass(ctx: Context, force: Boolean, network: Network?, fromNotification: Boolean): Long? {
        val p = prefs(ctx)
        val subs = snapshot(ctx)
        if (subs == null) {
            log(ctx, "READ_PHONE_STATE missing: run setup")
            return null
        }
        recordNative(ctx, subs)
        val plan = plan(ctx, subs, force)
        if (force) {
            val described =
                subs.joinToString {
                    "sub ${it.subId} slot ${it.slot} ${it.mcc}-${it.mnc}${if (it.embedded) " eSIM" else ""}"
                }
            log(ctx, "Apply now: $described")
        }
        when (plan.action) {
            Action.NONE -> {
                Adb.cleanup(ctx) // no ADB in this pass
                p.edit().putInt("attempt", 0).apply()
                log(ctx, "nothing to do: ${plan.why}")
                return keepAlive(ctx)
            }

            Action.WAIT -> {
                Adb.cleanup(ctx) // no ADB in this pass
                return retry(ctx, plan.why)
            }

            Action.FIX, Action.REFRESH -> {}
        }
        if (!p.getBoolean("paired", false)) {
            notify(ctx, ctx.getString(R.string.n_setup_title), ctx.getString(R.string.n_setup_text))
            return null
        }
        val handle = (network ?: currentWifi(ctx))?.networkHandle ?: 0L
        if (handle == 0L) {
            // Only a user request gets here (automatic runs need Wi-Fi): wireless debugging needs Wi-Fi.
            log(ctx, "no Wi-Fi: applied on the next trusted Wi-Fi")
            if (fromNotification) {
                notify(ctx, ctx.getString(R.string.n_no_wifi_title), ctx.getString(R.string.n_no_wifi_text))
            }
            return 0L
        }
        if (!force && handle != 0L && handle == p.getLong("untrusted_net", -1)) return waitForTrustedWifi(ctx, handle)

        log(ctx, "${plan.action}: ${plan.why} apply=${plan.apply} clear=${plan.clear}")
        try {
            val command =
                "am instrument -w --no-restart -e apply '${plan.apply.joinToString(",")}' " +
                    "-e clear '${plan.clear.joinToString(",")}' ${ctx.packageName}/.Broker"
            val res =
                Adb.withAdb(ctx) { port ->
                    p.edit().putLong("last_adb", System.currentTimeMillis()).apply()
                    if (plan.apply.isNotEmpty()) p.edit().putLong("last_write", System.currentTimeMillis()).apply()
                    if (plan.action == Action.REFRESH) emptyMap() else Parse.instrumentResults(Adb.shell(port, command))
                }
            if (plan.action == Action.REFRESH) {
                log(ctx, "ADB pairing refreshed")
                return keepAlive(ctx)
            }
            return record(ctx, plan, res, fromNotification)
        } catch (e: AdbFailure) {
            log(ctx, "ADB: ${e.kind}: ${e.message}")
            return when (e.kind) {
                AdbFailure.Kind.UNTRUSTED_WIFI -> {
                    p.edit().putLong("untrusted_net", handle).apply()
                    notifyUntrusted(ctx)
                    waitForTrustedWifi(ctx, handle)
                }

                AdbFailure.Kind.NOT_PAIRED -> {
                    p.edit().putBoolean("paired", false).apply()
                    notify(
                        ctx,
                        ctx.getString(R.string.n_repair_title),
                        ctx.getString(R.string.n_repair_text),
                    )
                    null
                }

                AdbFailure.Kind.NO_PERMISSION, AdbFailure.Kind.DEV_OPTIONS_OFF -> {
                    notify(ctx, ctx.getString(R.string.n_cannot_title), e.message ?: "")
                    null
                }

                else -> retry(ctx, e.message ?: e.kind.name)
            }
        }
    }

    private fun record(ctx: Context, plan: Plan, res: Map<String, String>, fromNotification: Boolean): Long? {
        val p = prefs(ctx)
        log(ctx, "broker: " + res.entries.joinToString { "${it.key}=${it.value}" }.ifEmpty { "no result" })
        when (res["result"]) {
            "busy" -> return retry(ctx, "call in progress")
            "ok" -> {}
            else -> return retry(ctx, res["error"] ?: "override not effective")
        }
        val ims = plan.apply.map { res["ims.$it"] ?: "unknown" }
        p
            .edit()
            .putInt("attempt", 0)
            .putString("ims", ims.distinct().joinToString("/").ifEmpty { "unknown" })
            .putLong("ims_at", System.currentTimeMillis())
            .apply()
        if (plan.apply.isNotEmpty()) {
            p.edit().putLong("last_ok", System.currentTimeMillis()).apply()
            log(ctx, "overrides written and effective; IMS ${ims.joinToString()}")
            ctx.getSystemService(NotificationManager::class.java).cancel(UNTRUSTED_NOTIFICATION_ID)
            if (fromNotification && ims.all { it == "registered" }) {
                notify(
                    ctx,
                    ctx.getString(R.string.n_applied_title),
                    ctx.getString(R.string.n_applied_text),
                    info = true,
                )
            }
            if (ims.any { it != "registered" }) {
                notify(
                    ctx,
                    ctx.getString(R.string.n_ims_title),
                    ctx.getString(R.string.n_ims_text),
                    info = true,
                )
            }
            suggestAlwaysAllow(ctx)
        }
        return keepAlive(ctx)
    }

    /**
     * Wireless debugging was not allowed on this Wi-Fi. The button repeats the attempt while the user is looking,
     * so Android's Allow dialog is answered in time.
     */
    private fun notifyUntrusted(ctx: Context) {
        val apply =
            PendingIntent.getBroadcast(
                ctx,
                2,
                Intent(ctx, ApplyReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val action = Notification.Action.Builder(null, ctx.getString(R.string.n_untrusted_action), apply).build()
        notify(
            ctx,
            ctx.getString(R.string.n_untrusted_title),
            ctx.getString(R.string.n_untrusted_text),
            id = UNTRUSTED_NOTIFICATION_ID,
        ) {
            it.addAction(action)
        }
    }

    /** Starts the user-requested attempt from the notification button; it outlives a receiver's time budget. */
    fun scheduleApply(ctx: Context) {
        val job =
            JobInfo
                .Builder(APPLY_JOB_ID, ComponentName(ctx, RestoreJob::class.java))
                .setExpedited(true)
                .build()
        ctx.getSystemService(JobScheduler::class.java).schedule(job)
    }

    /** Next visit before Android's ADB authorization timeout would forget the pairing. */
    private fun keepAlive(ctx: Context): Long? {
        val timeout = adbTimeout(ctx)
        return if (prefs(ctx).getBoolean("paired", false) && timeout > 0) timeout / 2 + 60_000 else null
    }

    private fun currentWifi(ctx: Context): Network? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val network = cm.activeNetwork ?: return null
        val onWifi = cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        return if (onWifi) network else null
    }

    /** One-time setup after pairing: self-grant what later boots need. True when paired. */
    fun setup(ctx: Context, port: Int?, code: String): Boolean = synchronized(lock) {
        try {
            log(ctx, "pairing…")
            Adb.pair(ctx, port, code)
            prefs(ctx).edit().putBoolean("paired", true).putInt("attempt", 0).putLong("untrusted_net", -1).apply()
            grantLocked(ctx)
            notify(
                ctx,
                ctx.getString(R.string.n_paired_title),
                ctx.getString(R.string.n_paired_text),
                id = 1,
                info = true,
            )
            true
        } catch (t: Throwable) {
            log(ctx, "setup failed: $t")
            notify(ctx, ctx.getString(R.string.n_pair_failed_title), t.message ?: t.toString(), id = 1)
            false
        }
    }

    /** Setup's last step on its own, for the checklist's Retry. Returns the error, or null when done. */
    fun grant(ctx: Context): String? = synchronized(lock) {
        try {
            grantLocked(ctx)
            null
        } catch (t: Throwable) {
            log(ctx, "grants failed: $t")
            t.message ?: t.toString()
        }
    }

    private fun grantLocked(ctx: Context) {
        val pkg = ctx.packageName
        val grants =
            listOf("WRITE_SECURE_SETTINGS", "READ_PHONE_STATE", "POST_NOTIFICATIONS")
                .joinToString("; ") { "pm grant $pkg android.permission.$it" }
        val out =
            Adb.withAdb(ctx) { adbPort ->
                prefs(ctx).edit().putLong("last_adb", System.currentTimeMillis()).apply()
                Adb.shell(adbPort, "$grants; cmd deviceidle whitelist +$pkg")
            }
        log(ctx, "paired; grants: ${out.trim().ifEmpty { "ok" }}")
    }

    /** Setup is complete when paired and the self-granted permission and battery exemption are in place. */
    fun setupDone(ctx: Context) = prefs(ctx).getBoolean("paired", false) && grantsDone(ctx)

    fun grantsDone(ctx: Context) =
        ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED &&
            ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    /**
     * Records KT's own values once per boot, before this app writes anything (its override does not survive a
     * reboot). Used to tell the user when the app is not needed. Only after this boot's BOOT_COMPLETED was seen:
     * an app installed, updated from another package or cleared mid-boot would otherwise take an override still
     * in place from earlier in the boot for KT's own values.
     */
    private fun recordNative(ctx: Context, subs: List<Sub>) {
        val p = prefs(ctx)
        val bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (p.getLong("boot_seen_at", 0) <= bootAt) return
        if (p.getLong("native_at", 0) > bootAt) return
        if (maxOf(p.getLong("last_write", 0), p.getLong("last_ok", 0)) > bootAt) return
        val kt = subs.filter { it.isKt && it.loaded }
        if (kt.isEmpty()) return
        val native = Status.native(kt)
        p.edit().putLong("native_at", System.currentTimeMillis()).putString("native", native.name).apply()
        log(ctx, "KT's own config: $native")
    }

    /** KT's own values as recorded this boot, or UNKNOWN. */
    fun native(ctx: Context): Native {
        val p = prefs(ctx)
        val bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (p.getLong("boot_seen_at", 0) <= bootAt || p.getLong("native_at", 0) <= bootAt) return Native.UNKNOWN
        return runCatching { Native.valueOf(p.getString("native", null).orEmpty()) }.getOrDefault(Native.UNKNOWN)
    }

    /** VoLTE (IMS) registration from the last run this boot: null when not checked since the phone started. */
    fun imsRegistered(ctx: Context): Boolean? {
        val p = prefs(ctx)
        val bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        if (p.getLong("ims_at", 0) <= bootAt) return null
        return p.getString("ims", null) == "registered"
    }

    /** Once ever: after Android had to ask for this Wi-Fi, suggest "Always allow" for networks used often. */
    private fun suggestAlwaysAllow(ctx: Context) {
        val p = prefs(ctx)
        if (!Adb.lastNeededAllow || p.getBoolean("tip_always_allow", false)) return
        p.edit().putBoolean("tip_always_allow", true).apply()
        notify(ctx, ctx.getString(R.string.n_tip_title), ctx.getString(R.string.n_tip_text), id = 4, info = true)
    }

    /** True on Wi-Fi; wireless debugging cannot run without it. */
    fun onWifi(ctx: Context) = currentWifi(ctx) != null

    /** True when the current Wi-Fi refused wireless debugging during this connection. */
    fun untrustedHere(ctx: Context): Boolean {
        val handle = currentWifi(ctx)?.networkHandle ?: return false
        return handle == prefs(ctx).getLong("untrusted_net", -1)
    }

    /** Asks Android to refresh the Quick Settings tile, if the user added it. */
    fun refreshTile(ctx: Context) {
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ApplyTile::class.java)) }
    }

    /** Pairing outlives a broadcast receiver's time budget, so it runs as an expedited job. */
    fun scheduleSetup(ctx: Context, port: Int?, code: String) {
        val extras =
            PersistableBundle().apply {
                putInt("port", port ?: 0)
                putString("code", code)
            }
        val job =
            JobInfo
                .Builder(SETUP_JOB_ID, ComponentName(ctx, RestoreJob::class.java))
                .setExpedited(true)
                .setExtras(extras)
                .build()
        ctx.getSystemService(JobScheduler::class.java).schedule(job)
    }

    /** Removes the overrides from every KT slot (and stale slots) and turns automatic restoration off. */
    fun restoreDefaults(ctx: Context): Unit = synchronized(lock) {
        prefs(ctx).edit().putBoolean("auto", false).apply()
        ctx.getSystemService(JobScheduler::class.java).run {
            cancel(JOB_ID)
            cancel(LEFT_WIFI_JOB_ID)
        }
        val ids = snapshot(ctx).orEmpty().filter { it.isKt || it.uaOk }.map { it.subId }
        log(ctx, "Restore defaults: automatic restoration disabled; clearing subs $ids")
        if (ids.isEmpty()) return
        try {
            val command = "am instrument -w --no-restart -e clear '${ids.joinToString(",")}' ${ctx.packageName}/.Broker"
            val res = Adb.withAdb(ctx) { Parse.instrumentResults(Adb.shell(it, command)) }
            log(ctx, "broker: " + res.entries.joinToString { "${it.key}=${it.value}" })
        } catch (e: AdbFailure) {
            log(ctx, "Restore defaults failed: ${e.kind}: ${e.message}")
        } finally {
            refreshTile(ctx)
        }
    }

    /**
     * Posts a notification. [info] ones (outcomes the user may want to see) go to a quiet channel;
     * the rest need the user to do something.
     */
    fun notify(
        ctx: Context,
        title: String,
        text: String,
        id: Int = 2,
        info: Boolean = false,
        extra: (Notification.Builder) -> Unit = {},
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("status") // single channel of 1.0.0–1.0.5
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ACTION,
                ctx.getString(R.string.channel_action),
                NotificationManager.IMPORTANCE_DEFAULT,
            ),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_INFO, ctx.getString(R.string.channel_info), NotificationManager.IMPORTANCE_LOW),
        )
        val open =
            PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification =
            Notification
                .Builder(ctx, if (info) CHANNEL_INFO else CHANNEL_ACTION)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .also(extra)
                .build()
        nm.notify(id, notification)
    }

    /** Notification with an inline reply field, so the pairing dialog in Settings stays open. */
    fun askPairingCode(ctx: Context) {
        val input = RemoteInput.Builder("code").setLabel(ctx.getString(R.string.n_pair_hint)).build()
        val reply =
            PendingIntent.getBroadcast(
                ctx,
                1,
                Intent(ctx, PairReceiver::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val action =
            Notification.Action
                .Builder(null, ctx.getString(R.string.n_pair_action), reply)
                .addRemoteInput(input)
                .build()
        notify(
            ctx,
            ctx.getString(R.string.n_pair_title),
            ctx.getString(R.string.n_pair_text),
            id = 1,
        ) {
            it.setAutoCancel(false).addAction(action)
        }
    }
}

class RestoreJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (params.jobId == Restorer.LEFT_WIFI_JOB_ID) {
            // Left the Wi-Fi that refused wireless debugging: run as soon as the next Wi-Fi connects.
            Restorer.log(this, "left the untrusted Wi-Fi; waiting for the next Wi-Fi")
            Restorer.schedule(this, 0)
            return false
        }
        thread {
            val setup = params.jobId == Restorer.SETUP_JOB_ID
            val fromNotification = params.jobId == Restorer.APPLY_JOB_ID
            val paired =
                !setup ||
                    Restorer.setup(
                        this,
                        params.extras.getInt("port").takeIf { it > 0 },
                        params.extras.getString("code").orEmpty(),
                    )
            val next =
                if (paired) Restorer.run(this, setup || fromNotification, params.network, fromNotification) else null
            jobFinished(params, false)
            next?.let { Restorer.schedule(this, it) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false // the pass ends on its own; failures reschedule
}

class Receiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        thread {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
                            Restorer.prefs(ctx).edit().putLong("boot_seen_at", System.currentTimeMillis()).apply()
                        }
                        // Network handles restart from the same numbers after a reboot: forget per-connection marks.
                        Restorer
                            .prefs(ctx)
                            .edit()
                            .putInt("attempt", 0)
                            .putLong("untrusted_net", -1)
                            .putLong("waiting_net", -1)
                            .apply()
                        Restorer.log(ctx, "${intent.action?.substringAfterLast('.')}")
                        if (!Restorer.busy) Adb.cleanup(ctx)
                        Restorer.check(ctx, "boot")
                    }

                    CarrierConfigManager.ACTION_CARRIER_CONFIG_CHANGED -> Restorer.check(ctx, "carrier config changed")
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Not exported: reached only through the pairing notification's explicit PendingIntent. */
class PairReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val text =
            RemoteInput
                .getResultsFromIntent(intent)
                ?.getCharSequence("code")
                ?.toString()
                .orEmpty()
        val parsed = Parse.pairingInput(text)
        if (parsed == null) {
            Restorer.notify(
                ctx,
                ctx.getString(R.string.n_pair_bad_title),
                ctx.getString(R.string.n_pair_bad_text),
                id = 1,
            )
        } else {
            Restorer.notify(
                ctx,
                ctx.getString(R.string.n_pairing_title),
                ctx.getString(R.string.n_pairing_text),
                id = 1,
                info = true,
            )
            Restorer.scheduleSetup(ctx, parsed.first, parsed.second)
        }
    }
}

/** Not exported: reached only through the "Apply on this Wi-Fi" notification's explicit PendingIntent. */
class ApplyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        ctx.getSystemService(NotificationManager::class.java).cancel(Restorer.UNTRUSTED_NOTIFICATION_ID)
        Restorer.log(ctx, "Apply on this Wi-Fi: requested from the notification")
        Restorer.scheduleApply(ctx)
    }
}
