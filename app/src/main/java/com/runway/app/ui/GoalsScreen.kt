package com.runway.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Essential
import com.runway.app.data.Wish
import com.runway.core.Frequency
import com.runway.core.FundStatus
import com.runway.core.Money
import com.runway.core.Wishlist
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val fullDate = DateTimeFormatter.ofPattern("d MMM yyyy")
private const val DAY_MILLIS = 86_400_000L
private const val HOUR_MILLIS = 3_600_000L

/** Money set aside for later, and things the user has agreed to wait for. */
@Composable
fun GoalsScreen(
    state: AppState,
    go: (String) -> Unit,
    onSaveFund: (Essential) -> Unit,
    onDeleteFund: (Essential) -> Unit,
    onAddWish: (String, Long) -> Unit,
    onDeleteWish: (Wish) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<Essential?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var closing by remember { mutableStateOf<Essential?>(null) }
    var wishing by rememberSaveable { mutableStateOf(false) }
    val snapshot = state.snapshot
    val now = remember(state.wishes, state.today) { System.currentTimeMillis() }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Margin, end = Margin, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") {
            TabHeader("Goals", "Save for later, think before buying") {
                ToolButton(Ic.Settings, "Settings") { go("settings") }
            }
        }
        item(key = "total") {
            Headline {
                Eyebrow("Set aside for later")
                Text(
                    Money.format(animatedAmount(snapshot?.fundsReserved ?: 0)),
                    style = MaterialTheme.typography.displayLarge,
                )
                Text(
                    if (state.funds.isEmpty()) "Plant a fund and watch it grow."
                    else "Across ${state.funds.size} ${if (state.funds.size == 1) "fund" else "funds"}. Kept out of your daily number.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "funds-title") { SectionTitle("Sinking funds") }
        if (state.funds.isEmpty()) item(key = "funds-empty") {
            Panel {
                Text("Save a little each day for something big: a trip home, exam fees, a yearly recharge.")
                Muted("Tuckday keeps it out of your daily number, so the day it's due the money is already there.", Modifier.padding(top = 4.dp))
            }
        }
        items(state.funds, key = { "fund-${it.id}" }) { fund ->
            val status = snapshot?.funds?.firstOrNull { it.id == fund.id }
            if (status != null) FundCard(
                fund, status, state.today,
                onSpend = { go("add?type=EXPENSE&essentialId=${fund.id}") },
                onEdit = { editing = fund },
                onClose = { closing = fund },
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "funds-add") {
            SoftButton("+ Add a fund") { creating = true }
        }

        item(key = "wish-title") { SectionTitle("Wishlist", Modifier.padding(top = 12.dp)) }
        if (state.wishes.isEmpty()) item(key = "wish-empty") {
            Panel {
                Text("Want something? Add it here and wait 48 hours before you decide.")
                Muted("Most wants fade. The ones that don't are worth buying.", Modifier.padding(top = 4.dp))
            }
        }
        items(state.wishes, key = { "wish-${it.id}" }) { wish ->
            WishCard(
                wish, state.dayWorth, now,
                onBuy = { go("add?type=EXPENSE&wishId=${wish.id}") },
                onDrop = { onDeleteWish(wish) },
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "wish-add") {
            SoftButton("+ Add a wish") { wishing = true }
        }
    }

    if (creating) FundDialog(null, state.today, onDismiss = { creating = false }) { onSaveFund(it); creating = false }
    editing?.let { fund -> FundDialog(fund, state.today, onDismiss = { editing = null }) { onSaveFund(it); editing = null } }
    closing?.let { fund ->
        AlertDialog(
            onDismissRequest = { closing = null },
            title = { Text("Close ${fund.name}?") },
            text = { Text("What's set aside goes back into your daily limit. Payments already tagged to it stay in your history.") },
            confirmButton = { TextButton({ onDeleteFund(fund); closing = null }) { Text("Close fund", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ closing = null }) { Text("Keep") } },
        )
    }
    if (wishing) WishDialog(onDismiss = { wishing = false }) { name, price -> onAddWish(name, price); wishing = false }
}

@Composable
private fun FundCard(
    fund: Essential,
    status: FundStatus,
    today: LocalDate,
    onSpend: () -> Unit,
    onEdit: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Ic.Savings)
            Text(fund.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(Money.format(status.setAside), style = MaterialTheme.typography.titleLarge, color = pocket.positive)
        }
        Bar(status.setAside + status.spent, status.target, Modifier.padding(vertical = 8.dp))
        val left = status.due.toEpochDay() - today.toEpochDay()
        Muted("${Money.format(status.target)} needed by ${status.due.format(fullDate)}" + if (left > 0) " · $left days" else "")
        Muted(if (left > 0) "${Money.format(status.perDay)} a day is kept aside" else "Fully set aside")
        if (status.spent > 0) Muted("${Money.format(status.spent)} already spent from it")
        Row(Modifier.fillMaxWidth()) {
            TextButton(onSpend) { Text("Spend from it") }
            TextButton(onEdit) { Text("Edit") }
            TextButton(onClose) { Text("Close") }
        }
    }
}

@Composable
private fun WishCard(wish: Wish, allowance: Long, now: Long, onBuy: () -> Unit, onDrop: () -> Unit, modifier: Modifier) {
    val readyAt = Wishlist.readyAt(wish.addedAt)
    val ready = now >= readyAt
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(Ic.CardGiftcard)
            Text(wish.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(Money.format(wish.price), style = MaterialTheme.typography.titleLarge)
        }
        Wishlist.daysOfSpending(wish.price, allowance)?.let {
            Muted("That's about ${if (it == 1.0) "1 day" else "$it days"} of spending", Modifier.padding(top = 4.dp))
        }
        if (ready) {
            Text("You've waited 48 hours. Still want it?", Modifier.padding(top = 8.dp))
        } else {
            val hours = ((readyAt - now + HOUR_MILLIS - 1) / HOUR_MILLIS).coerceAtLeast(1)
            val wait = when {
                hours < 24 -> if (hours == 1L) "1 hour" else "$hours hours"
                hours % 24 == 0L -> "${hours / 24} days"
                else -> "${hours / 24} day${if (hours / 24 > 1) "s" else ""} ${hours % 24}h"
            }
            Text("Wait $wait before deciding.", Modifier.padding(top = 8.dp))
            val plan = Wishlist.skipPlan(wish.price, allowance)
            Muted("Or skip ${Money.format(plan.perDay)} a day for ${plan.days} days and it's yours.")
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ready) Button(onBuy) { Text("I bought it") }
            else TextButton(onBuy) { Text("Buy anyway") }
            TextButton(onDrop) { Text(if (ready) "Not now" else "Drop it") }
        }
    }
}

@Composable
private fun FundDialog(existing: Essential?, today: LocalDate, onDismiss: () -> Unit, onSave: (Essential) -> Unit) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var amountText by remember { mutableStateOf(existing?.amount?.let(Money::plain).orEmpty()) }
    var dueDay by remember { mutableLongStateOf(existing?.dueDay?.takeIf { it > 0 } ?: (today.toEpochDay() + 90)) }
    var picking by remember { mutableStateOf(false) }
    val amount = Money.parse(amountText) ?: 0
    val days = (dueDay - today.toEpochDay()).coerceAtLeast(1)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New fund" else "Edit fund") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(name, { name = it }, "What is it for? (like: trip home)")
                AmountField(amountText, { amountText = it }, "How much will you need?")
                SectionTitle("Needed in")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30L to "1 month", 90L to "3 months", 180L to "6 months", 365L to "1 year").forEach { (count, label) ->
                        Chip(label, dueDay == today.toEpochDay() + count) { dueDay = today.toEpochDay() + count }
                    }
                }
                OutlinedButton({ picking = true }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                    Text(LocalDate.ofEpochDay(dueDay).format(fullDate))
                }
                if (amount > 0) Muted("About ${Money.format((amount + days / 2) / days)} a day is kept out of your daily limit.")
            }
        },
        confirmButton = {
            TextButton(
                {
                    onSave(
                        (existing ?: Essential(name = "", amount = 0, frequency = Frequency.GOAL))
                            .copy(name = name.trim(), amount = amount, dueDay = dueDay, frequency = Frequency.GOAL),
                    )
                },
                enabled = name.isNotBlank() && amount > 0 && dueDay > today.toEpochDay(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )

    if (picking) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = dueDay * DAY_MILLIS,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY_MILLIS > today.toEpochDay()
                override fun isSelectableYear(year: Int) = year >= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { dueDay = it / DAY_MILLIS }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
}

@Composable
private fun WishDialog(onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    var name by remember { mutableStateOf("") }
    var priceText by remember { mutableStateOf("") }
    val price = Money.parse(priceText) ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a wish") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(name, { name = it }, "What do you want?")
                AmountField(priceText, { priceText = it }, "Price")
                Muted("You'll decide in 48 hours.")
            }
        },
        confirmButton = { TextButton({ onSave(name.trim(), price) }, enabled = name.isNotBlank() && price > 0) { Text("Add") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
