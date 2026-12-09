package app.khutru

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.khutru.capture.CaptureNotifier
import app.khutru.settings.Feature
import app.khutru.ui.Routes
import app.khutru.ui.i18n.t
import kotlinx.coroutines.flow.first

/**
 * Long-press the app icon: add an expense, income or transfer, or scan a receipt, without going through Home.
 * Dynamic shortcuts (not a static XML list) so the labels follow the app's language.
 */
object AppShortcuts {
    private data class Item(val id: String, val label: String, val icon: Int, val route: String)

    /** Publishes the shortcuts in the current language. Call after [app.khutru.ui.i18n.Lang] is set. */
    suspend fun publish(context: Context) {
        val c = (context.applicationContext as KhutruApp).container
        val receipts = c.settings.features.first()[Feature.RECEIPTS]
        val items = listOfNotNull(
            Item("add_expense", t("Add expense"), R.drawable.ic_shortcut_expense, Routes.ADD_EXPENSE),
            Item("add_income", t("Add income"), R.drawable.ic_shortcut_income, Routes.ADD_INCOME),
            Item("add_transfer", t("Transfer"), R.drawable.ic_shortcut_transfer, Routes.ADD_TRANSFER),
            if (receipts) Item("scan_receipt", t("Scan receipt"), R.drawable.ic_shortcut_scan, Routes.SCAN_RECEIPT) else null,
        )
        val max = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtLeast(1)
        val list = items.take(max).mapIndexed { rank, it ->
            ShortcutInfoCompat.Builder(context, it.id)
                .setShortLabel(it.label)
                .setIcon(IconCompat.createWithResource(context, it.icon))
                .setIntent(openIntent(context, it.route))
                .setRank(rank)
                .build()
        }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, list) }
    }

    /** Opens [route] in the app, on top of whatever was open (Back returns there). */
    fun openIntent(context: Context, route: String): Intent =
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(CaptureNotifier.EXTRA_OPEN, route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
