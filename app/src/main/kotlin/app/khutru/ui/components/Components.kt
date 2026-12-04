package app.khutru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.khutru.core.money.Currency
import app.khutru.data.db.TxnType

/** Round tinted badge holding an icon, used for categories and accounts. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f)) }
}

/** Amount with sign and colour for the transaction type. */
@Composable
fun AmountText(
    minor: Long,
    type: TxnType,
    currency: Currency? = null,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    perspectiveAccountIsDestination: Boolean = false,
) {
    val d = LocalDisplay.current
    val (sign, color) = when (type) {
        TxnType.INCOME -> "+" to MoneyColors.income()
        TxnType.EXPENSE -> "−" to MoneyColors.expense()
        TxnType.TRANSFER -> (if (perspectiveAccountIsDestination) "+" else "") to MoneyColors.transfer()
        TxnType.ADJUSTMENT -> (if (minor >= 0) "+" else "−") to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val abs = if (minor < 0) -minor else minor
    Text(sign + d.money(abs, currency ?: d.home), style = style, color = color, fontWeight = FontWeight.SemiBold)
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        action?.invoke()
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String? = null, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconBadge(icon, MaterialTheme.colorScheme.primary, size = 64.dp)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

fun colorOf(argb: Int?, fallback: Color): Color = argb?.let { Color(it) } ?: fallback
