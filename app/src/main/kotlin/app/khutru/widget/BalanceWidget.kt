package app.khutru.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import app.khutru.KhutruApp
import app.khutru.R
import app.khutru.capture.CaptureNotifier
import app.khutru.data.db.AccountKind
import app.khutru.ui.Routes
import app.khutru.ui.components.Display
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Home-screen widget: money available to spend (unlocked everyday accounts in the home currency, as on Home) and an
 * Add button. The amount is hidden while privacy mode or the app lock is on, since anyone can see the home screen.
 */
class BalanceWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext as KhutruApp
        app.container.appScope.launch {
            try { render(context, manager, ids) } finally { pending.finish() }
        }
    }

    companion object {
        /** Redraws every placed widget; cheap no-op when none are placed. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BalanceWidget::class.java))
            if (ids.isEmpty()) return
            (context.applicationContext as KhutruApp).container.appScope.launch { render(context, manager, ids) }
        }

        private suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = (context.applicationContext as KhutruApp).container
            val display = c.settings.display.first()
            val security = c.settings.security.first()
            val d = Display(display)
            val text = if (display.privacyMode || security.appLock) "Open to see" else {
                val balances = c.accounts.balances.first().associate { it.accountId to it.balance }
                val available = c.accounts.accounts.first()
                    .filter { !it.archived && !it.locked && it.kind == AccountKind.NORMAL && it.currency == display.homeCurrency }
                    .sumOf { balances[it.id] ?: it.openingBalance }
                d.money(available, d.home)
            }
            val views = RemoteViews(context.packageName, R.layout.widget_balance).apply {
                setTextViewText(R.id.widget_amount, text)
                setOnClickPendingIntent(R.id.widget_balance, CaptureNotifier.openIntent(context, Routes.HOME, 71))
                setOnClickPendingIntent(R.id.widget_add, CaptureNotifier.openIntent(context, Routes.editTxn(), 72))
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
