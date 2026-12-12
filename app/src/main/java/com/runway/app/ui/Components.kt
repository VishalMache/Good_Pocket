package com.runway.app.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.OutlinedButton
import java.time.ZoneId
import java.time.Instant
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.getValue
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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

val categoryNames = listOf("Food", "Travel", "Shopping", "Bills", "Study", "Health", "Fun", "Other")

@Composable
fun categoryIcon(name: String?): ImageVector? = when (name) {
    "Food" -> Ic.Restaurant
    "Travel" -> Ic.DirectionsBus
    "Shopping" -> Ic.ShoppingBag
    "Bills" -> Ic.Receipt
    "Study" -> Ic.School
    "Health" -> Ic.MedicalServices
    "Fun" -> Ic.SportsEsports
    "Other" -> Ic.MoreHoriz
    else -> null
}

/** One thing on its own surface. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Column(
        modifier.fillMaxWidth()
            .appear()
            .pressScale(press)
            .group()
            .then(if (onClick != null) Modifier.clickable(press, LocalIndication.current, onClick = onClick) else Modifier)
            .padding(14.dp),
        content = content,
    )
}

/** A prompt asking the user to do one thing: tinted, with a line down its side. */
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
    val press = remember { MutableInteractionSource() }
    // The warning stripe breathes, so a prompt is noticed without shouting.
    val breathe by rememberInfiniteTransition(label = "nudge")
        .animateFloat(1f, 0.35f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "stripe")
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .appear()
            .pressScale(press)
            .group(MaterialTheme.colorScheme.tertiaryContainer)
            .clickable(press, LocalIndication.current, onClick = onClick),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().graphicsLayer { alpha = breathe }.background(pocket.warning))
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Muted(body)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(
                    action,
                    Modifier.clickable(onClick = onClick).padding(vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (dismiss != null) Text(
                    dismiss,
                    Modifier.clickable(onClick = onDismiss).padding(vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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

/** A row that leads somewhere else. */
@Composable
fun MenuRow(icon: ImageVector, title: String, subtitle: String? = null, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().pressScale(press).clickable(press, LocalIndication.current, onClick = onClick)
            .heightIn(min = 60.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) Muted(subtitle)
        }
        Icon(Ic.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    val press = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (selected) pocket.selected else MaterialTheme.colorScheme.surfaceContainerLow, label = "chip")
    Box(
        Modifier.padding(vertical = 4.dp)
            .pressScale(press)
            .clip(shape)
            .background(fill)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .selectable(selected, press, LocalIndication.current, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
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
    val press = remember { MutableInteractionSource() }
    Button(
        onClick,
        modifier.fillMaxWidth().pressScale(press).height(52.dp),
        interactionSource = press,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(containerColor = pocket.brand, contentColor = pocket.onBrand),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** The outlined button for anything that is not the main action. */
@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick,
        modifier.fillMaxWidth().pressScale(press).height(44.dp),
        interactionSource = press,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
            Box(Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 8.dp)) {
                if (onBack != null) {
                    ToolButton(Ic.ArrowBack, "Back", Modifier.align(Alignment.CenterStart), onBack)
                }
                Text(
                    title,
                    Modifier.align(Alignment.Center).padding(horizontal = 56.dp),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.align(Alignment.CenterEnd)) { actions() }
            }
        },
    ) { padding -> content(Modifier.padding(padding).consumeWindowInsets(padding)) }
}

/** Each category has its own colour, the same everywhere it appears. */
@Composable
fun categoryColor(name: String?): Color {
    val dark = pocket.dark
    return when (name) {
        "Food" -> if (dark) Color(0xFFF2A267) else Color(0xFFB4560F)
        "Travel" -> if (dark) Color(0xFF7FB4F0) else Color(0xFF1F62AD)
        "Shopping" -> if (dark) Color(0xFFEE8FC0) else Color(0xFFA83272)
        "Bills" -> if (dark) Color(0xFFB4A0F2) else Color(0xFF5B43B0)
        "Study" -> if (dark) Color(0xFF6CCFC9) else Color(0xFF0E7470)
        "Health" -> if (dark) Color(0xFFF08C7E) else Color(0xFFB3382C)
        "Fun" -> if (dark) Color(0xFFE0BC52) else Color(0xFF8A6A00)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
private fun txnColor(txn: Txn): Color = when {
    txn.needsReview -> pocket.warning
    txn.type == TxnType.EXPENSE -> categoryColor(txn.category)
    txn.type == TxnType.INCOME || txn.type == TxnType.REPAYMENT -> pocket.positive
    txn.type == TxnType.LEND || txn.type == TxnType.BORROW || txn.type == TxnType.PAYBACK -> pocket.warning
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun txnIcon(txn: Txn): ImageVector = when (txn.type) {
    TxnType.EXPENSE -> categoryIcon(txn.category) ?: Ic.AccountBalanceWallet
    TxnType.INCOME -> Ic.SouthWest
    TxnType.LEND -> Ic.VolunteerActivism
    TxnType.REPAYMENT -> Ic.Undo
    TxnType.BORROW, TxnType.PAYBACK -> Ic.Handshake
    TxnType.TRANSFER -> Ic.SwapHoriz
    TxnType.OPENING, TxnType.ADJUSTMENT -> Ic.Tune
}

private val clock = DateTimeFormatter.ofPattern("h:mm a")

fun timeLabel(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(clock)

fun txnTitle(txn: Txn, state: AppState): String {
    val person = if (txn.personId != null) state.personName(txn.personId) else null
    return when (txn.type) {
        TxnType.OPENING -> "Starting ${walletName(txn.wallet).lowercase()} balance"
        TxnType.EXPENSE -> txn.merchantName ?: txn.note.ifBlank { txn.category ?: "Spent" }
        TxnType.INCOME -> txn.merchantName ?: txn.note.ifBlank { "Money received" }
        TxnType.TRANSFER -> if (txn.wallet == Wallet.BANK) "Bank to cash" else "Cash to bank"
        TxnType.LEND -> "Lent to $person"
        TxnType.REPAYMENT -> "$person paid back"
        TxnType.BORROW -> "Borrowed from $person"
        TxnType.PAYBACK -> "Paid back $person"
        TxnType.ADJUSTMENT -> txn.category ?: "Balance correction"
    }
}

/** Money in is positive, money out negative, and moves between wallets are neither. */
fun signedAmount(txn: Txn): Long = when (txn.type) {
    TxnType.EXPENSE, TxnType.LEND, TxnType.PAYBACK -> -txn.amount
    TxnType.INCOME, TxnType.REPAYMENT, TxnType.BORROW -> txn.amount
    else -> 0
}

@Composable
fun TxnRow(txn: Txn, state: AppState, modifier: Modifier = Modifier, showDay: Boolean = true, onClick: () -> Unit) {
    val title = txnTitle(txn, state)
    val detail = listOfNotNull(
        "To confirm".takeIf { txn.needsReview },
        txn.category.takeIf { txn.type == TxnType.EXPENSE && it != title },
        walletName(txn.wallet).takeIf { txn.type != TxnType.TRANSFER },
        dayLabel(txn.date, state.today).takeIf { showDay },
        timeLabel(txn.at),
    ).joinToString(" · ")
    val signed = signedAmount(txn)
    val press = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().pressScale(press).clickable(press, LocalIndication.current, onClick = onClick)
            .heightIn(min = 60.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(txnIcon(txn), txnColor(txn))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(detail)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            when {
                signed > 0 -> "+" + Money.format(signed)
                signed < 0 -> "−" + Money.format(-signed)
                else -> Money.format(txn.amount)
            },
            style = MaterialTheme.typography.titleMedium,
            color = if (signed > 0) pocket.positive else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val bob by rememberInfiniteTransition(label = "empty")
            .animateFloat(0f, -8f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "bob")
        Icon(icon, null, Modifier.size(28.dp).graphicsLayer { translationY = bob.dp.toPx() }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
