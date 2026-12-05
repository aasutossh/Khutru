package app.khutru.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import app.khutru.KhutruApp
import app.khutru.R
import app.khutru.capture.CaptureNotifier
import app.khutru.ui.Routes
import app.khutru.ui.components.Display
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Home-screen widget: what was spent this month (home currency, as on Home) and an Add button. The amount is hidden while privacy mode or the app lock is on, since anyone can see the home screen.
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
            app.khutru.ui.i18n.Lang.nepali = display.nepaliLanguage
            val text = if (display.privacyMode || security.appLock) app.khutru.ui.i18n.t("Open to see") else {
                // Spent this month (BS or AD month, as the app is set), like the card on Home.
                val zone = java.time.ZoneId.systemDefault()
                val today = java.time.LocalDate.now(zone)
                val first = if (display.calendar == app.khutru.core.calendar.CalendarMode.BS)
                    app.khutru.core.calendar.BsDate.fromLocalDate(today).firstDayOfMonth().toLocalDate() else today.withDayOfMonth(1)
                val spent = c.db.txns().observeSpendByPerson(first.atStartOfDay(zone).toInstant().toEpochMilli(),
                    today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, display.homeCurrency).first().sumOf { it.amount }
                d.money((spent + 50) / 100 * 100, d.home)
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
