package net.suhock.ktvolte

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings tile: shows whether the KT settings are applied. A tap opens the app and, unless the settings
 * are already applied, runs the same expedited job as the notification's "Apply on this Wi-Fi" button.
 */
class ApplyTile : TileService() {
    override fun onStartListening() = update()

    /** Applying turns wireless debugging on, so a tap on the lock screen asks for the unlock first. */
    override fun onClick() {
        when {
            ktSubs().let { it.isNotEmpty() && it.all { s -> s.applied } } -> open()
            isLocked -> unlockAndRun(::apply)
            else -> apply()
        }
    }

    private fun ktSubs() = Restorer.snapshot(this).orEmpty().filter { it.isKt }

    private fun apply() {
        if (Restorer.setupDone(this)) {
            Restorer.log(this, "Quick Settings tile: apply requested")
            Restorer.scheduleApply(this)
            show(Tile.STATE_UNAVAILABLE, R.string.tile_applying)
        }
        open()
    }

    /**
     * Closes the panel and shows the app: on an untrusted Wi-Fi, Android's Allow dialog would otherwise open
     * behind Quick Settings, and the app shows progress or the setup steps.
     */
    private fun open() {
        val open =
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startActivityAndCollapse(open)
    }

    private fun update() {
        val kt = ktSubs()
        when {
            Restorer.busy -> show(Tile.STATE_UNAVAILABLE, R.string.tile_applying)

            kt.isEmpty() -> show(Tile.STATE_UNAVAILABLE, R.string.tile_no_kt)

            Restorer.native(this) == Native.HAS_ALL -> show(Tile.STATE_INACTIVE, R.string.tile_not_needed)

            kt.all { it.applied } -> {
                val registered = Restorer.imsRegistered(this) == true
                show(Tile.STATE_ACTIVE, if (registered) R.string.tile_ready else R.string.tile_applied)
            }

            !Restorer.setupDone(this) -> show(Tile.STATE_INACTIVE, R.string.tile_setup)

            else -> show(Tile.STATE_INACTIVE, R.string.tile_not_applied)
        }
    }

    private fun show(state: Int, subtitle: Int) {
        val tile = qsTile ?: return
        tile.state = state
        tile.label = getString(R.string.tile_label)
        tile.subtitle = getString(subtitle)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat)
        tile.updateTile()
    }
}
