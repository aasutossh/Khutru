package app.khutru

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.khutru.ui.Routes
import app.khutru.ui.i18n.Lang
import app.khutru.ui.i18n.t
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A tile in the phone's pull-down panel: one tap opens a new entry, from any app. */
class QuickAddTile : TileService() {
    private val scope = MainScope()

    override fun onStartListening() {
        super.onStartListening()
        // The label follows the app's language; the settings are read off the main thread.
        scope.launch {
            val nepali = runCatching { (application as KhutruApp).container.settings.display.first().nepaliLanguage }.getOrDefault(false)
            Lang.nepali = nepali
            val tile = qsTile ?: return@launch
            tile.label = t("Add entry")
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = AppShortcuts.openIntent(this, Routes.editTxn())
        // Unlocks first when the phone is locked; the entry opens after.
        val open = {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 1003, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION") startActivityAndCollapse(intent)
            }
        }
        if (isLocked) unlockAndRun(open) else open()
    }
}
