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
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** Everything the screen shows, read in one go. The screen is only redrawn when this changes. */
internal data class ScreenState(
    val headline: Headline,
    /** Null without the phone permission. */
    val subs: List<Sub>?,
    /** Null when not checked since the phone started. */
    val ims: Boolean?,
    val imsAt: Long,
    val lastOk: Long,
    val auto: Boolean,
    val busy: Boolean,
    /** Null once setup is complete, or when the phone does not need the app. */
    val setup: SetupState?,
)

internal data class SetupState(
    val phone: Boolean,
    val notifications: Boolean,
    /** Null when Android does not let the app check. */
    val devOptions: Boolean?,
    val wifi: Boolean,
    val paired: Boolean,
    val grants: Boolean,
    val applied: Boolean,
)

open class MainActivity : Activity() {
    private val prefs by lazy { Restorer.prefs(this) }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread(::refresh) }
    private val handler = Handler(Looper.getMainLooper())
    private val poll = Runnable { refresh() }
    private var working = false
    private var shown: ScreenState? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        if (!granted(Manifest.permission.READ_PHONE_STATE)) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE)
        }

        findViewById<Switch>(R.id.auto).apply {
            isSaveEnabled = false // the switch follows the stored setting
            text = autoLabel()
            setOnCheckedChangeListener { _, on -> if (on != shown?.auto) setAuto(on) }
        }
        findViewById<View>(R.id.apply).setOnClickListener { applyNow() }
        findViewById<View>(R.id.restore).setOnClickListener {
            AlertDialog
                .Builder(this)
                .setTitle(R.string.restore_title)
                .setMessage(R.string.restore_message)
                .setPositiveButton(R.string.restore_confirm) { _, _ -> work { Restorer.restoreDefaults(this) } }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_log -> startActivity(Intent(this, LogActivity::class.java))
            R.id.menu_share -> DiagnosticLog.share(this)
            R.id.menu_about -> startActivity(Intent(this, AboutActivity::class.java))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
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
        shown = null // times are shown relative to today, so draw again
        refresh()
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        handler.removeCallbacks(poll)
        super.onPause()
    }

    internal open fun applyNow() = work { Restorer.run(this, true, null)?.let { Restorer.schedule(this, it) } }

    internal open fun setAuto(on: Boolean) {
        prefs.edit().putBoolean("auto", on).putInt("attempt", 0).apply()
        Restorer.log(this, "automatic restoration ${if (on) "enabled" else "disabled"}")
        if (on) {
            work { Restorer.check(this, "enabled") }
        } else {
            getSystemService(JobScheduler::class.java).cancelAll()
            refresh()
        }
    }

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

    /** Runs [block] off the main thread with the controls disabled, then refreshes the screen. */
    private fun work(block: () -> Unit) {
        working = true
        refresh()
        thread {
            try {
                block()
            } finally {
                runOnUiThread {
                    working = false
                    refresh()
                }
            }
        }
    }

    internal open fun readState(): ScreenState {
        val subs = Restorer.snapshot(this)
        val ims = Restorer.imsRegistered(this)
        val auto = prefs.getBoolean("auto", true)
        val lastOk = prefs.getLong("last_ok", 0)
        val setupDone = Restorer.setupDone(this)
        val busy = Restorer.busy
        val headline =
            Status.headline(
                subs = subs,
                setupDone = setupDone,
                auto = auto,
                busy = busy,
                onWifi = Restorer.onWifi(this),
                untrustedHere = Restorer.untrustedHere(this),
                imsRegistered = ims,
                native = Restorer.native(this),
            )
        val hideSetup = (setupDone && lastOk > 0) || headline == Headline.NOT_NEEDED
        return ScreenState(
            headline = headline,
            subs = subs,
            ims = ims,
            imsAt = prefs.getLong("ims_at", 0),
            lastOk = lastOk,
            auto = auto,
            busy = busy,
            setup = if (hideSetup) null else readSetup(lastOk > 0),
        )
    }

    private fun readSetup(applied: Boolean): SetupState {
        val paired = prefs.getBoolean("paired", false)
        val redacted = Build.VERSION.SDK_INT >= 37 // Android 17 hides Developer options state from apps
        return SetupState(
            phone = granted(Manifest.permission.READ_PHONE_STATE),
            notifications = granted(Manifest.permission.POST_NOTIFICATIONS),
            devOptions =
            when {
                paired -> true

                redacted -> null

                else -> Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) ==
                    1
            },
            wifi = paired || Restorer.onWifi(this),
            paired = paired,
            grants = Restorer.grantsDone(this),
            applied = applied,
        )
    }

    internal fun refresh() {
        val state = readState().let { if (working) it.copy(busy = true) else it }
        val before = shown
        if (state != before) {
            shown = state
            if (before != null) {
                TransitionManager.beginDelayedTransition(
                    findViewById(R.id.content),
                    AutoTransition().setOrdering(TransitionSet.ORDERING_TOGETHER).setDuration(FADE_MS),
                )
            }
            showStatus(state)
            showSetup(state)
            showDetails(state)
            findViewById<Switch>(R.id.auto).apply {
                isChecked = state.auto
                isEnabled = !state.busy
            }
            findViewById<View>(R.id.restore).isEnabled = !state.busy
        }
        // A run in the background does not announce its end.
        handler.removeCallbacks(poll)
        if (state.busy) handler.postDelayed(poll, POLL_MS)
    }

    /** As in Android's Settings banner: the card stays plain, and the badge and the button carry the colour. */
    private class Palette(
        val badge: Int,
        val onBadge: Int,
        val button: Int,
        val onButton: Int,
        val outline: Int,
        val onOutline: Int,
    )

    private fun palette(tone: Tone) = when (tone) {
        Tone.GOOD -> level(R.color.good, R.color.on_good)
        Tone.ATTENTION -> level(R.color.attention, R.color.on_attention)
        Tone.NOTICE -> normal(R.color.notice, R.color.on_notice)
        Tone.NEUTRAL -> normal(R.color.text, R.color.on_text)
    }

    private fun level(color: Int, onColor: Int) = Palette(color, onColor, color, onColor, color, R.color.text)

    private fun normal(badge: Int, onBadge: Int) =
        Palette(badge, onBadge, R.color.accent, R.color.on_accent, R.color.outline, R.color.accent)

    private fun showStatus(state: ScreenState) {
        val headline = state.headline
        val palette = palette(Status.tone(headline))
        val (title, detail) = headlineText(headline, state.ims)

        findViewById<View>(R.id.status_badge).backgroundTintList = getColorStateList(palette.badge)
        findViewById<ImageView>(R.id.status_icon).apply {
            setImageResource(icon(headline))
            imageTintList = getColorStateList(palette.onBadge)
            visibility = visible(!state.busy)
        }
        findViewById<ProgressBar>(R.id.status_progress).apply {
            indeterminateTintList = getColorStateList(palette.onBadge)
            visibility = visible(state.busy)
        }
        findViewById<TextView>(R.id.headline).apply {
            // Setting the same text again would make a screen reader repeat it.
            if (text.toString() != getString(title)) setText(title)
        }
        findViewById<TextView>(R.id.detail).setText(detail)
        findViewById<Button>(R.id.apply).apply {
            visibility = visible(Status.canApply(headline))
            setText(if (Status.alreadyApplied(headline)) R.string.apply_again else R.string.apply_now)
            if (Status.applyIsNext(headline)) {
                fill(palette.button, palette.onButton)
            } else {
                outline(palette.outline, palette.onOutline)
            }
            enable(!state.busy)
        }
    }

    private fun icon(headline: Headline) = when (headline) {
        Headline.READY, Headline.APPLIED -> R.drawable.ic_check
        Headline.NOT_NEEDED -> R.drawable.ic_built_in
        Headline.NO_PERMISSION, Headline.UNTRUSTED_WIFI -> R.drawable.ic_attention
        Headline.NO_KT -> R.drawable.ic_sim
        Headline.APPLYING, Headline.NOT_APPLIED -> R.drawable.ic_clock
        Headline.SETUP_NEEDED -> R.drawable.ic_setup
        Headline.AUTO_OFF -> R.drawable.ic_pause
        Headline.NO_WIFI -> R.drawable.ic_wifi
    }

    private fun headlineText(headline: Headline, ims: Boolean?): Pair<Int, Int> = when (headline) {
        Headline.NO_PERMISSION -> R.string.head_no_permission to R.string.detail_no_permission

        Headline.NO_KT -> R.string.head_no_kt to R.string.detail_no_kt

        Headline.NOT_NEEDED -> R.string.head_not_needed to R.string.detail_not_needed

        Headline.READY -> R.string.head_ready to R.string.detail_ready

        Headline.APPLIED ->
            R.string.head_applied to
                if (ims == null) R.string.detail_applied_ims_unknown else R.string.detail_applied_ims_not

        Headline.APPLYING -> R.string.head_applying to R.string.detail_applying

        Headline.SETUP_NEEDED -> R.string.head_setup_needed to R.string.detail_setup_needed

        Headline.AUTO_OFF -> R.string.head_auto_off to R.string.detail_auto_off

        Headline.NO_WIFI -> R.string.head_no_wifi to R.string.detail_no_wifi

        Headline.UNTRUSTED_WIFI -> R.string.head_untrusted to R.string.detail_untrusted

        Headline.NOT_APPLIED -> R.string.head_not_applied to R.string.detail_not_applied
    }

    /** [detail] goes under the title, [value] beside it. [ok] adds a check mark or a warning. */
    private class Row(val title: Int, val value: String? = null, val detail: String? = null, val ok: Boolean? = null)

    private fun showDetails(state: ScreenState) {
        val kt = state.subs.orEmpty().filter { it.isKt }
        val rows =
            listOf(
                Row(
                    R.string.label_sim,
                    when {
                        state.subs == null -> getString(R.string.value_no_permission)
                        kt.isEmpty() -> getString(R.string.value_none)
                        else -> kt.joinToString { describe(it) }
                    },
                ),
                Row(R.string.label_volte, appliedText(kt, Sub::volteOk), ok = allOrNull(kt, Sub::volteOk)),
                Row(R.string.label_ua, appliedText(kt, Sub::uaOk), ok = allOrNull(kt, Sub::uaOk)),
                Row(
                    R.string.label_ims,
                    getString(
                        when (state.ims) {
                            null -> R.string.value_unknown
                            true -> R.string.value_registered
                            false -> R.string.value_not_registered
                        },
                    ),
                    detail = if (state.ims == null) null else getString(R.string.checked_at, time(state.imsAt)),
                    ok = state.ims,
                ),
                Row(
                    R.string.label_last,
                    if (state.lastOk > 0) time(state.lastOk) else getString(R.string.value_never),
                ),
            )
        val container = findViewById<ViewGroup>(R.id.details)
        rows.forEachIndexed { i, row ->
            val view = rowAt(container, i, R.layout.row_detail)
            view.findViewById<TextView>(R.id.row_title).setText(row.title)
            view.findViewById<TextView>(R.id.row_detail).showText(row.detail)
            view.findViewById<TextView>(R.id.row_value).showText(row.value)
            view.findViewById<ImageView>(R.id.row_icon).apply {
                visibility = visible(row.ok != null)
                setImageResource(if (row.ok == true) R.drawable.level_good else R.drawable.level_attention)
            }
        }
    }

    private class Step(val done: Boolean?, val title: Int, val detail: Int, val action: Int?, val run: () -> Unit)

    /**
     * The one-time setup as numbered steps; hidden once setup is complete and the settings were applied once,
     * or when the phone does not need the app.
     * Only the current step is open, along with any before it that the app cannot check.
     */
    private fun showSetup(state: ScreenState) {
        val setup = state.setup
        findViewById<View>(R.id.setup).visibility = visible(setup != null)
        if (setup == null) return
        val steps = steps(setup)
        val done = steps.count { it.done == true }
        val current = steps.indexOfFirst { it.done == false }
        findViewById<TextView>(R.id.setup_count).text = getString(R.string.setup_count, done, steps.size)
        findViewById<ProgressBar>(R.id.setup_progress).apply {
            max = steps.size * PROGRESS_SCALE
            setProgress(done * PROGRESS_SCALE, true)
        }
        val container = findViewById<ViewGroup>(R.id.setup_steps)
        steps.forEachIndexed { i, step ->
            val view = rowAt(container, i, R.layout.row_step)
            val open = i == current || (step.done == null && i < current)
            view.findViewById<TextView>(R.id.step_marker).apply {
                text = if (step.done == true) "" else getString(R.string.step_number, i + 1)
                contentDescription = if (step.done == true) getString(R.string.step_done) else null
                setBackgroundResource(
                    when {
                        step.done == true -> R.drawable.marker_done
                        i == current -> R.drawable.bg_circle
                        else -> R.drawable.bg_circle_outline
                    },
                )
                setTextColor(getColor(if (i == current) R.color.on_accent else R.color.text_secondary))
            }
            view.findViewById<TextView>(R.id.step_title).apply {
                setText(step.title)
                setTextColor(getColor(if (open) R.color.text else R.color.text_secondary))
            }
            view.findViewById<TextView>(R.id.step_detail).showText(if (open) getString(step.detail) else null)
            view.findViewById<Button>(R.id.step_action).apply {
                visibility = visible(open && step.action != null)
                if (step.action != null) setText(step.action)
                if (i == current) {
                    fill(R.color.accent, R.color.on_accent)
                } else {
                    outline(R.color.outline, R.color.accent)
                }
                setOnClickListener { step.run() }
                enable(!state.busy)
            }
        }
    }

    private fun steps(setup: SetupState) = listOf(
        Step(setup.phone, R.string.step_phone, R.string.step_phone_detail, R.string.action_allow) {
            requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE)
        },
        Step(
            setup.notifications,
            R.string.step_notifications,
            R.string.step_notifications_detail,
            R.string.action_allow,
        ) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS) },
        Step(
            setup.devOptions,
            R.string.step_devopts,
            if (setup.devOptions == null) R.string.step_devopts_detail_unknown else R.string.step_devopts_detail,
            R.string.action_open_about,
        ) { startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) },
        Step(setup.wifi, R.string.step_wifi, R.string.step_wifi_detail, R.string.action_wifi) {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        },
        Step(setup.paired, R.string.step_pair, R.string.step_pair_detail, R.string.action_pair, ::pair),
        Step(
            setup.grants,
            R.string.step_grants,
            R.string.step_grants_detail,
            if (setup.paired) R.string.action_retry else null,
            ::retryGrants,
        ),
        Step(
            setup.applied,
            R.string.step_apply,
            R.string.step_apply_detail,
            if (setup.paired && setup.grants) R.string.apply_now else null,
            ::applyNow,
        ),
    )

    private fun retryGrants() = work {
        val error = Restorer.grant(this)
        if (error != null) runOnUiThread { Toast.makeText(this, error, Toast.LENGTH_LONG).show() }
    }

    /** The switch's title with a smaller summary under it, so the whole row is one control. */
    private fun autoLabel() = SpannableStringBuilder(getString(R.string.label_auto)).apply {
        append("\n")
        val start = length
        append(getString(R.string.auto_summary))
        setSpan(AbsoluteSizeSpan(resources.getDimensionPixelSize(R.dimen.summary)), start, length, SPAN)
        setSpan(ForegroundColorSpan(getColor(R.color.text_secondary)), start, length, SPAN)
    }

    private fun rowAt(container: ViewGroup, index: Int, layout: Int): View = container.getChildAt(index)
        ?: layoutInflater.inflate(layout, container, false).also { container.addView(it) }

    private fun TextView.showText(value: String?) {
        text = value
        visibility = visible(value != null)
    }

    private fun Button.fill(color: Int, textColor: Int) = paint(R.drawable.bg_pill, color, textColor)

    private fun Button.outline(color: Int, textColor: Int) = paint(R.drawable.bg_pill_outline, color, textColor)

    private fun Button.paint(shape: Int, color: Int, textColor: Int) {
        setBackgroundResource(shape)
        backgroundTintList = getColorStateList(color)
        setTextColor(getColor(textColor))
    }

    private fun Button.enable(on: Boolean) {
        isEnabled = on
        alpha = if (on) 1f else DISABLED_ALPHA
    }

    private fun visible(on: Boolean) = if (on) View.VISIBLE else View.GONE

    private fun allOrNull(kt: List<Sub>, ok: (Sub) -> Boolean) = if (kt.isEmpty()) null else kt.all(ok)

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

    private companion object {
        const val FADE_MS = 250L
        const val POLL_MS = 1000L
        const val PROGRESS_SCALE = 100
        const val DISABLED_ALPHA = 0.4f
        const val SPAN = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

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
