package net.suhock.ktvolte

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.job.JobScheduler
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val prefs by lazy { Restorer.prefs(this) }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::refresh) }
    private val buttons by lazy {
        listOf(R.id.apply, R.id.auto, R.id.restore).map { findViewById<Button>(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        if (!granted(Manifest.permission.READ_PHONE_STATE)) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE)
        }

        click(R.id.apply, ::applyNow)
        click(R.id.auto) {
            val on = !prefs.getBoolean("auto", true)
            prefs.edit().putBoolean("auto", on).putInt("attempt", 0).apply()
            Restorer.log(this, "automatic restoration ${if (on) "enabled" else "disabled"}")
            if (on) {
                work { Restorer.check(this, "enabled") }
            } else {
                getSystemService(JobScheduler::class.java).cancelAll()
                refresh()
            }
        }
        click(R.id.restore) {
            AlertDialog
                .Builder(this)
                .setTitle(R.string.restore_title)
                .setMessage(R.string.restore_message)
                .setPositiveButton(R.string.restore_confirm) { _, _ -> work { Restorer.restoreDefaults(this) } }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        click(R.id.log_toggle) {
            val log = findViewById<View>(R.id.log)
            val show = log.visibility != View.VISIBLE
            log.visibility = if (show) View.VISIBLE else View.GONE
            findViewById<Button>(R.id.log_toggle).setText(if (show) R.string.hide_log else R.string.show_log)
        }
        click(R.id.share_log, ::shareLog)
        click(R.id.about) { startActivity(Intent(this, AboutActivity::class.java)) }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQUEST_NOTIFICATIONS_THEN_PAIR && granted(Manifest.permission.POST_NOTIFICATIONS)) {
            startPairing()
        } else {
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        prefs.registerOnSharedPreferenceChangeListener(listener)
        refresh()
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onPause()
    }

    private fun applyNow() = work { Restorer.run(this, true, null)?.let { Restorer.schedule(this, it) } }

    private fun pair() {
        if (granted(Manifest.permission.POST_NOTIFICATIONS)) {
            startPairing()
        } else {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS_THEN_PAIR)
        }
    }

    /** Posts the code-entry notification and opens Developer options with Wireless debugging highlighted. */
    private fun startPairing() {
        Restorer.askPairingCode(this)
        Restorer.log(this, "setup: waiting for the pairing code in the notification")
        val highlight = Bundle().apply { putString(FRAGMENT_ARGS_KEY, WIRELESS_DEBUGGING_KEY) }
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(FRAGMENT_ARGS_KEY, WIRELESS_DEBUGGING_KEY)
                .putExtra(SHOW_FRAGMENT_ARGS, highlight),
        )
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun click(id: Int, action: () -> Unit) = findViewById<View>(id).setOnClickListener { action() }

    /** Runs [block] off the main thread with the buttons disabled, then refreshes the screen. */
    private fun work(block: () -> Unit) {
        buttons.forEach { it.isEnabled = false }
        thread {
            try {
                block()
            } finally {
                runOnUiThread {
                    buttons.forEach { it.isEnabled = true }
                    refresh()
                }
            }
        }
    }

    private fun refresh() {
        val subs = Restorer.snapshot(this)
        val kt = subs.orEmpty().filter { it.isKt }
        val ims = Restorer.imsRegistered(this)
        val native = Restorer.native(this)
        val auto = prefs.getBoolean("auto", true)
        val lastOk = prefs.getLong("last_ok", 0)

        val headline =
            Status.headline(
                subs = subs,
                setupDone = Restorer.setupDone(this),
                auto = auto,
                busy = Restorer.busy,
                onWifi = Restorer.onWifi(this),
                untrustedHere = Restorer.untrustedHere(this),
                imsRegistered = ims,
                native = native,
            )
        showHeadline(headline, ims)

        set(
            R.id.carrier,
            when {
                subs == null -> getString(R.string.value_no_permission)
                kt.isEmpty() -> getString(R.string.value_none)
                else -> kt.joinToString { describe(it) }
            },
        )
        set(R.id.volte, appliedText(kt, Sub::volteOk))
        set(R.id.ua, appliedText(kt, Sub::uaOk))
        val imsAt = prefs.getLong("ims_at", 0)
        set(
            R.id.ims,
            when (ims) {
                null -> getString(R.string.value_unknown)
                true -> getString(R.string.value_registered, time(imsAt))
                false -> getString(R.string.value_not_registered, time(imsAt))
            },
        )
        set(
            R.id.native_config,
            getString(
                when (native) {
                    Native.UNKNOWN -> R.string.native_unknown
                    Native.VOLTE_OFF -> R.string.native_volte_off
                    Native.NEEDS_UA -> R.string.native_needs_ua
                    Native.HAS_ALL -> R.string.native_has_all
                },
            ),
        )
        set(R.id.last, if (lastOk > 0) time(lastOk) else getString(R.string.value_never))
        set(R.id.auto_state, getString(if (auto) R.string.value_on else R.string.value_off))
        findViewById<Button>(R.id.auto).setText(if (auto) R.string.auto_disable else R.string.auto_enable)

        showSetup(Restorer.setupDone(this) && lastOk > 0)

        val logFile = File(filesDir, "log.txt")
        val newestFirst = if (logFile.exists()) logFile.readLines().takeLast(120).reversed() else emptyList()
        set(R.id.log, newestFirst.joinToString("\n"))
    }

    private fun showHeadline(headline: Headline, ims: Boolean?) {
        val (title, detail) =
            when (headline) {
                Headline.NO_PERMISSION -> R.string.head_no_permission to getString(R.string.detail_no_permission)

                Headline.NO_KT -> R.string.head_no_kt to getString(R.string.detail_no_kt)

                Headline.NOT_NEEDED -> R.string.head_not_needed to getString(R.string.detail_not_needed)

                Headline.READY -> R.string.head_ready to getString(R.string.detail_ready)

                Headline.APPLIED ->
                    R.string.head_applied to
                        if (ims == null) {
                            getString(R.string.detail_applied_ims_unknown)
                        } else {
                            getString(R.string.detail_applied_ims_not)
                        }

                Headline.APPLYING -> R.string.head_applying to getString(R.string.detail_applying)

                Headline.SETUP_NEEDED -> R.string.head_setup_needed to getString(R.string.detail_setup_needed)

                Headline.AUTO_OFF -> R.string.head_auto_off to getString(R.string.detail_auto_off)

                Headline.NO_WIFI -> R.string.head_no_wifi to getString(R.string.detail_no_wifi)

                Headline.UNTRUSTED_WIFI -> R.string.head_untrusted to getString(R.string.detail_untrusted)

                Headline.NOT_APPLIED -> R.string.head_not_applied to getString(R.string.detail_not_applied)
            }
        findViewById<TextView>(R.id.headline).setText(title)
        set(R.id.detail, detail)
        val canApply = headline !in setOf(Headline.NO_PERMISSION, Headline.NO_KT, Headline.SETUP_NEEDED)
        findViewById<View>(R.id.apply).visibility = if (canApply) View.VISIBLE else View.GONE
    }

    private class Step(val done: Boolean?, val title: Int, val detail: String, val action: Int?, val run: () -> Unit)

    /** The one-time setup as a checklist; hidden once setup is complete and the settings were applied once. */
    private fun showSetup(complete: Boolean) {
        findViewById<View>(R.id.setup).visibility = if (complete) View.GONE else View.VISIBLE
        if (complete) return
        val paired = prefs.getBoolean("paired", false)
        val redacted = Build.VERSION.SDK_INT >= 37 // Android 17 hides Developer options state from apps
        val devOptions =
            when {
                paired -> true
                redacted -> null
                else -> Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
            }
        val steps =
            listOf(
                Step(
                    granted(Manifest.permission.READ_PHONE_STATE),
                    R.string.step_phone,
                    getString(R.string.step_phone_detail),
                    R.string.action_allow,
                ) { requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE) },
                Step(
                    granted(Manifest.permission.POST_NOTIFICATIONS),
                    R.string.step_notifications,
                    getString(R.string.step_notifications_detail),
                    R.string.action_allow,
                ) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS) },
                Step(
                    devOptions,
                    R.string.step_devopts,
                    getString(
                        if (devOptions ==
                            null
                        ) {
                            R.string.step_devopts_detail_unknown
                        } else {
                            R.string.step_devopts_detail
                        },
                    ),
                    R.string.action_open_about,
                ) { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) },
                Step(
                    paired || Restorer.onWifi(this),
                    R.string.step_wifi,
                    getString(R.string.step_wifi_detail),
                    R.string.action_wifi,
                ) { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                Step(paired, R.string.step_pair, getString(R.string.step_pair_detail), R.string.action_pair, ::pair),
                Step(
                    Restorer.grantsDone(this),
                    R.string.step_grants,
                    getString(R.string.step_grants_detail),
                    if (paired) R.string.action_retry else null,
                ) { retryGrants() },
                Step(
                    prefs.getLong("last_ok", 0) > 0,
                    R.string.step_apply,
                    getString(R.string.step_apply_detail),
                    if (Restorer.setupDone(this)) R.string.apply_now else null,
                    ::applyNow,
                ),
            )
        val container = findViewById<LinearLayout>(R.id.setup_steps)
        container.removeAllViews()
        for (step in steps) {
            val mark =
                when (step.done) {
                    true -> R.string.done_mark
                    false -> R.string.todo_mark
                    null -> R.string.unknown_mark
                }
            container.addView(
                TextView(this, null, 0, R.style.StepTitle).apply {
                    text = getString(R.string.step_line, getString(mark), getString(step.title))
                },
            )
            if (step.done == true) continue
            container.addView(TextView(this, null, 0, R.style.Label).apply { text = step.detail })
            if (step.action != null) {
                container.addView(
                    Button(this).apply {
                        setText(step.action)
                        setOnClickListener { step.run() }
                    },
                )
            }
        }
    }

    private fun retryGrants() = work {
        val error = Restorer.grant(this)
        if (error != null) runOnUiThread { Toast.makeText(this, error, Toast.LENGTH_LONG).show() }
    }

    /** Shares the log with a short header: app and Android version, SIM state (no numbers or IDs), setup state. */
    private fun shareLog() {
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        val sims =
            Restorer.snapshot(this)?.joinToString("; ") {
                "slot ${it.slot + 1} ${it.mcc}-${it.mnc}${if (it.embedded) " eSIM" else ""} " +
                    "volte=${it.volte} ua=${if (it.uaOk) "KT" else "other"} loaded=${it.loaded}"
            } ?: "no phone permission"
        val header =
            """
            |KT VoLTE $version ($packageName)
            |Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), build ${Build.ID}, ${Build.MODEL}
            |SIMs: $sims
            |Setup: paired=${prefs.getBoolean(
                "paired",
                false,
            )} grants=${Restorer.grantsDone(this)} auto=${prefs.getBoolean("auto", true)}
            |KT's own config: ${Restorer.native(this)}; VoLTE registration: ${Restorer.imsRegistered(this)}
            """.trimMargin()
        val logFile = File(filesDir, "log.txt")
        val log = if (logFile.exists()) logFile.readText() else ""
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_subject))
                .putExtra(Intent.EXTRA_TEXT, "$header\n\n$log")
        startActivity(Intent.createChooser(send, getString(R.string.share_log)))
    }

    private fun appliedText(kt: List<Sub>, ok: (Sub) -> Boolean) = getString(
        when {
            kt.isEmpty() -> R.string.value_none
            kt.all(ok) -> R.string.value_applied
            else -> R.string.value_missing
        },
    )

    /** A time in the phone's own format and language: "11:45 AM" today, "Dec 12, 11:45 AM" otherwise. */
    private fun time(ms: Long): String {
        val today = DateUtils.isToday(ms)
        val flags =
            DateUtils.FORMAT_SHOW_TIME or
                if (today) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        return DateUtils.formatDateTime(this, ms, flags)
    }

    private fun describe(sub: Sub) =
        getString(if (sub.embedded) R.string.value_slot_esim else R.string.value_slot_sim, sub.slot + 1)

    private fun set(id: Int, text: String) {
        findViewById<TextView>(id).text = text
    }

    private companion object {
        const val REQUEST_PHONE = 0
        const val REQUEST_NOTIFICATIONS = 1
        const val REQUEST_NOTIFICATIONS_THEN_PAIR = 2

        // AOSP Settings' extras (SettingsActivity) for scrolling to and highlighting a preference; toggle_adb_wireless
        // is the Wireless debugging row in development_settings.xml. Verified on the Android 16 emulator.
        const val FRAGMENT_ARGS_KEY = ":settings:fragment_args_key"
        const val SHOW_FRAGMENT_ARGS = ":settings:show_fragment_args"
        const val WIRELESS_DEBUGGING_KEY = "toggle_adb_wireless"
    }
}
