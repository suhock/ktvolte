package net.suhock.ktvolte

import android.app.LocaleManager
import android.app.UiModeManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.view.Menu
import android.view.MenuItem

/**
 * The main screen with made-up states, so that each can be checked without a KT SIM. "Next" steps through them.
 * From adb: `am start -n net.suhock.ktvolte/.PreviewActivity --es state READY`
 */
class PreviewActivity : MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        pick(intent)
        super.onCreate(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pick(intent)
    }

    private fun pick(intent: Intent) {
        intent.getStringExtra("state")?.let { show(it) }
        intent.removeExtra("state")
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, NEXT, 0, "Next").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        val states = menu.addSubMenu("Choose state")
        STATES.keys.forEachIndexed { i, name -> states.add(0, FIRST + i, i, name) }
        menu.add(0, DARK, 0, "Light / dark")
        menu.add(0, LANGUAGE, 0, "English / Korean")
        return super.onCreateOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val names = STATES.keys.toList()
        when (item.itemId) {
            NEXT -> show(names[(names.indexOf(name) + 1) % names.size])

            DARK -> {
                val mask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                val dark = mask == Configuration.UI_MODE_NIGHT_YES
                getSystemService(UiModeManager::class.java)
                    .setApplicationNightMode(if (dark) UiModeManager.MODE_NIGHT_NO else UiModeManager.MODE_NIGHT_YES)
            }

            LANGUAGE -> {
                val korean = resources.configuration.locales[0].language == "ko"
                getSystemService(LocaleManager::class.java).applicationLocales =
                    LocaleList.forLanguageTags(if (korean) "en" else "ko")
            }

            in FIRST until FIRST + names.size -> show(names[item.itemId - FIRST])

            else -> return super.onOptionsItemSelected(item)
        }
        refresh()
        return true
    }

    override fun readState(): ScreenState = state

    override fun setAuto(on: Boolean) {
        state = state.copy(auto = on)
        refresh()
    }

    /** Pretends to apply the settings. */
    override fun applyNow() {
        show("APPLYING")
        refresh()
        Handler(Looper.getMainLooper()).postDelayed({
            if (name == "APPLYING") show("READY")
            refresh()
        }, 3000)
    }

    private companion object {
        const val NEXT = 1
        const val DARK = 2
        const val LANGUAGE = 3
        const val FIRST = 100

        val NOW = System.currentTimeMillis()
        val KT_ON = Sub(5, 0, Kt.MCC, Kt.MNC, volte = true, ua = Kt.UA)
        val KT_OFF = Sub(5, 0, Kt.MCC, Kt.MNC, volte = false)

        val READY =
            ScreenState(
                headline = Headline.READY,
                subs = listOf(KT_ON),
                ims = true,
                imsAt = NOW - 120_000,
                lastOk = NOW - 150_000,
                auto = true,
                busy = false,
                setup = null,
            )
        val OFF = READY.copy(subs = listOf(KT_OFF), ims = null, lastOk = NOW - 86_400_000)

        fun setup(done: Int, devOptions: Boolean? = done > 2) = OFF.copy(
            headline = if (done == 0) Headline.NO_PERMISSION else Headline.SETUP_NEEDED,
            subs = if (done == 0) null else OFF.subs,
            lastOk = 0,
            setup = SetupState(done > 0, done > 1, devOptions, done > 3, done > 4, done > 5, false),
        )

        val STATES =
            linkedMapOf(
                "SETUP_1" to setup(0),
                "SETUP_2" to setup(1),
                "SETUP_3" to setup(2),
                "SETUP_4" to setup(3),
                "SETUP_5" to setup(4),
                "SETUP_5_ANDROID_17" to setup(4, devOptions = null),
                "SETUP_6" to setup(5),
                "APPLYING" to OFF.copy(headline = Headline.APPLYING, busy = true),
                "APPLIED" to READY.copy(headline = Headline.APPLIED, ims = false),
                "READY" to READY,
                "NOT_APPLIED" to OFF.copy(headline = Headline.NOT_APPLIED),
                "NO_WIFI" to OFF.copy(headline = Headline.NO_WIFI),
                "UNTRUSTED_WIFI" to OFF.copy(headline = Headline.UNTRUSTED_WIFI),
                "AUTO_OFF" to OFF.copy(headline = Headline.AUTO_OFF, auto = false),
                "NO_KT" to OFF.copy(headline = Headline.NO_KT, subs = emptyList()),
                "NOT_NEEDED" to READY.copy(headline = Headline.NOT_NEEDED),
            )

        // Kept across the restarts that a theme or language change causes.
        var name = "READY"
        var state = READY

        fun show(next: String) {
            name = next
            state = STATES.getValue(next)
        }
    }
}
