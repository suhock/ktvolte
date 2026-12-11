package net.suhock.ktvolte

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.job.JobScheduler
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val prefs by lazy { Restorer.prefs(this) }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::refresh) }
    private val buttons by lazy {
        listOf(R.id.apply, R.id.auto, R.id.restore, R.id.pair).map { findViewById<Button>(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        if (!granted(Manifest.permission.READ_PHONE_STATE)) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE)
        }

        click(R.id.apply) {
            work { Restorer.run(this, true, null)?.let { Restorer.schedule(this, it) } }
        }
        click(R.id.auto) {
            val on = !prefs.getBoolean("auto", true)
            prefs.edit().putBoolean("auto", on).putInt("attempt", 0).apply()
            Restorer.log(this, "automatic restoration ${if (on) "enabled" else "disabled"}")
            if (on) {
                work { Restorer.check(this, "enabled") }
            } else {
                getSystemService(JobScheduler::class.java).cancelAll()
            }
        }
        click(R.id.restore) {
            AlertDialog
                .Builder(this)
                .setTitle("Restore defaults?")
                .setMessage(
                    "Clears the carrier-config overrides on the KT SIM (this removes every runtime override " +
                        "on that SIM slot) and disables automatic restoration.",
                ).setPositiveButton("Restore") { _, _ -> work { Restorer.restoreDefaults(this) } }
                .setNegativeButton("Cancel", null)
                .show()
        }
        click(R.id.pair) {
            if (granted(Manifest.permission.POST_NOTIFICATIONS)) {
                startPairing()
            } else {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            }
        }
        click(R.id.log_toggle) {
            val log = findViewById<View>(R.id.log)
            log.visibility = if (log.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQUEST_NOTIFICATIONS) startPairing() else refresh()
    }

    private fun startPairing() {
        Restorer.askPairingCode(this)
        Restorer.log(this, "setup: waiting for the pairing code in the notification")
        startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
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

        fun state(ok: (Sub) -> Boolean) = when {
            kt.isEmpty() -> "–"
            kt.all(ok) -> "Applied"
            else -> "Missing"
        }

        val bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val imsAt = prefs.getLong("ims_at", 0)
        val ims = prefs.getString("ims", null)?.takeIf { imsAt > bootAt && kt.isNotEmpty() }
        val paired = prefs.getBoolean("paired", false)
        val canToggle = granted("android.permission.WRITE_SECURE_SETTINGS")
        val auto = prefs.getBoolean("auto", true)

        set(
            R.id.carrier,
            when {
                subs == null -> "Unknown (phone permission missing)"
                kt.isEmpty() -> "KT not detected"
                else -> "KT detected: " + kt.joinToString { describe(it) }
            },
        )
        set(R.id.volte, state(Sub::volteOk))
        set(R.id.ua, state(Sub::uaOk))
        set(
            R.id.ims,
            when (ims) {
                null -> "Unknown"
                "registered" -> "Registered (checked ${Restorer.stamp(imsAt)})"
                else -> "Not registered: $ims (checked ${Restorer.stamp(imsAt)})"
            },
        )
        set(R.id.last, prefs.getLong("last_ok", 0).takeIf { it > 0 }?.let(Restorer::stamp) ?: "Never")

        val missingStep =
            when {
                !paired -> " · setup needed: not paired"
                !canToggle -> " · setup needed: WRITE_SECURE_SETTINGS missing"
                else -> ""
            }
        set(R.id.auto_state, (if (auto) "Enabled" else "Disabled") + missingStep)
        findViewById<Button>(R.id.auto).text =
            if (auto) "Disable automatic restoration" else "Enable automatic restoration"
        findViewById<View>(R.id.pair).visibility = if (paired && canToggle) View.GONE else View.VISIBLE

        val logFile = File(filesDir, "log.txt")
        val newestFirst = if (logFile.exists()) logFile.readLines().takeLast(120).reversed() else emptyList()
        set(R.id.log, newestFirst.joinToString("\n"))
    }

    private fun describe(sub: Sub) = "slot ${sub.slot + 1} ${if (sub.embedded) "eSIM" else "SIM"} (sub ${sub.subId})"

    private fun set(id: Int, text: String) {
        findViewById<TextView>(id).text = text
    }

    private companion object {
        const val REQUEST_PHONE = 0
        const val REQUEST_NOTIFICATIONS = 1
    }
}
