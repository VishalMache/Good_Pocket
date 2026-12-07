package com.runway.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.MedicalServices
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Money
import com.runway.core.TxnType
import com.runway.core.Wallet
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val shortDate = DateTimeFormatter.ofPattern("d MMM")

fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    today.plusDays(1) -> "Tomorrow"
    else -> date.format(shortDate)
}

/** For use inside a sentence: "due today", but month names keep their capital. */
fun dayInSentence(date: LocalDate, today: LocalDate): String =
    dayLabel(date, today).let { if (it.first().isDigit()) it else it.lowercase() }

fun walletName(wallet: Wallet) = if (wallet == Wallet.BANK) "Bank" else "Cash"

val categories: List<Pair<String, ImageVector>> = listOf(
    "Food" to Icons.Rounded.Restaurant,
    "Travel" to Icons.Rounded.DirectionsBus,
    "Shopping" to Icons.Rounded.ShoppingBag,
    "Bills" to Icons.Rounded.Receipt,
    "Study" to Icons.Rounded.School,
    "Health" to Icons.Rounded.MedicalServices,
    "Fun" to Icons.Rounded.SportsEsports,
    "Other" to Icons.Rounded.MoreHoriz,
)

private fun categoryIcon(name: String?) = categories.firstOrNull { it.first == name }?.second

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        val clickable = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
        Column(clickable.fillMaxWidth().padding(padding), content = content)
    }
}

/** A prompt asking the user to do one thing. */
@Composable
fun Nudge(
    title: String,
    body: String,
    action: String,
    modifier: Modifier = Modifier,
    dismiss: String? = null,
    onDismiss: () -> Unit = {},
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.clickable(onClick = onClick).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.align(Alignment.End)) {
                if (dismiss != null) TextButton(onDismiss) { Text(dismiss) }
                TextButton(onClick) { Text(action, style = MaterialTheme.typography.titleSmall) }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Line(label: String, value: String, strong: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge
        Text(label, Modifier.weight(1f), style = style)
        Text(value, style = style)
    }
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.secondaryContainer, size: Int = 42) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size((size / 2).dp))
    }
}

/** A row that leads somewhere else. */
@Composable
fun MenuRow(icon: ImageVector, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, size = 36)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Muted(subtitle)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
fun AmountField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { typed -> if (typed.length <= 12 && typed.all { it.isDigit() || it == '.' }) onChange(typed) },
        label = { Text(label) },
        prefix = { Text("₹ ") },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun NameField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= 60) onChange(it) },
        label = { Text(label) },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.fillMaxWidth().height(54.dp), enabled = enabled, shape = MaterialTheme.shapes.medium) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** A full screen with a title and a back arrow. */
@Composable
fun SubScreen(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                actions = { actions() },
            )
        },
    ) { padding -> content(Modifier.padding(padding).consumeWindowInsets(padding)) }
}

private fun txnIcon(txn: Txn): ImageVector = when (txn.type) {
    TxnType.EXPENSE -> categoryIcon(txn.category) ?: Icons.Rounded.AccountBalanceWallet
    TxnType.INCOME -> Icons.Rounded.SouthWest
    TxnType.LEND, TxnType.REPAYMENT, TxnType.BORROW, TxnType.PAYBACK -> Icons.Rounded.Handshake
    TxnType.TRANSFER -> Icons.Rounded.SwapHoriz
    TxnType.OPENING, TxnType.ADJUSTMENT -> Icons.Rounded.Tune
}

fun txnTitle(txn: Txn, state: AppState): String {
    val person = if (txn.personId != null) state.personName(txn.personId) else null
    return when (txn.type) {
        TxnType.OPENING -> "Starting ${walletName(txn.wallet).lowercase()} balance"
        TxnType.EXPENSE -> txn.merchantName ?: txn.note.ifBlank { txn.category ?: "Spent" }
        TxnType.INCOME -> txn.merchantName ?: "Money received"
        TxnType.TRANSFER -> if (txn.wallet == Wallet.BANK) "Bank to cash" else "Cash to bank"
        TxnType.LEND -> "Lent to $person"
        TxnType.REPAYMENT -> "$person paid back"
        TxnType.BORROW -> "Borrowed from $person"
        TxnType.PAYBACK -> "Paid back $person"
        TxnType.ADJUSTMENT -> txn.category ?: "Balance correction"
    }
}

@Composable
fun TxnRow(txn: Txn, state: AppState, modifier: Modifier = Modifier, showDay: Boolean = true, onClick: () -> Unit) {
    val title = txnTitle(txn, state)
    val detail = listOfNotNull(
        "Tap to confirm".takeIf { txn.needsReview },
        txn.category.takeIf { txn.type == TxnType.EXPENSE && it != title },
        walletName(txn.wallet).takeIf { txn.type != TxnType.TRANSFER },
        dayLabel(txn.date, state.today).takeIf { showDay },
    ).joinToString(" · ")
    val signed = when (txn.type) {
        TxnType.EXPENSE, TxnType.LEND, TxnType.PAYBACK -> "−" + Money.format(txn.amount)
        TxnType.INCOME, TxnType.REPAYMENT, TxnType.BORROW -> "+" + Money.format(txn.amount)
        else -> Money.format(txn.amount)
    }
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(
            txnIcon(txn),
            if (txn.needsReview) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(detail)
        }
        Spacer(Modifier.width(8.dp))
        val incoming = txn.type == TxnType.INCOME || txn.type == TxnType.REPAYMENT || txn.type == TxnType.BORROW
        Text(
            signed,
            style = MaterialTheme.typography.titleMedium,
            color = if (incoming) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconBadge(icon, size = 64)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Muted(body)
    }
}
