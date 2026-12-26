package net.suhock.ktvolte

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import java.io.File

/** The diagnostic log, newest entry first. */
class LogActivity : Activity() {
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::refresh) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_text)
        findViewById<TextView>(R.id.text).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
        }
    }

    override fun onResume() {
        super.onResume()
        Restorer.prefs(this).registerOnSharedPreferenceChangeListener(listener)
        refresh()
    }

    override fun onPause() {
        Restorer.prefs(this).unregisterOnSharedPreferenceChangeListener(listener)
        super.onPause()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.log, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId != R.id.menu_share) return super.onOptionsItemSelected(item)
        DiagnosticLog.share(this)
        return true
    }

    private fun refresh() {
        val lines = DiagnosticLog.read(this).lines().filter { it.isNotEmpty() }
        findViewById<TextView>(R.id.text).text =
            if (lines.isEmpty()) getString(R.string.log_empty) else lines.reversed().joinToString("\n")
    }
}

object DiagnosticLog {
    fun read(ctx: Context): String {
        val file = File(ctx.filesDir, "log.txt")
        return if (file.exists()) file.readText() else ""
    }

    /** Shares the log with a short header: app and Android version, SIM state (no numbers or IDs), setup state. */
    fun share(ctx: Context) {
        val prefs = Restorer.prefs(ctx)
        val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        val sims =
            Restorer.snapshot(ctx)?.joinToString("; ") {
                "slot ${it.slot + 1} ${it.mcc}-${it.mnc}${if (it.embedded) " eSIM" else ""} " +
                    "volte=${it.volte} ua=${if (it.uaOk) "KT" else "other"} loaded=${it.loaded}"
            } ?: "no phone permission"
        val paired = prefs.getBoolean("paired", false)
        val auto = prefs.getBoolean("auto", true)
        val header =
            """
            |KT VoLTE $version (${ctx.packageName})
            |Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), build ${Build.ID}, ${Build.MODEL}
            |SIMs: $sims
            |Setup: paired=$paired grants=${Restorer.grantsDone(ctx)} auto=$auto
            |KT's own config: ${Restorer.native(ctx)}; VoLTE registration: ${Restorer.imsRegistered(ctx)}
            """.trimMargin()
        val send =
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.share_subject))
                .putExtra(Intent.EXTRA_TEXT, "$header\n\n${read(ctx)}")
        ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.share_log)))
    }
}
