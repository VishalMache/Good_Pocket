package com.runway.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.core.Afford
import com.runway.core.Bills
import com.runway.core.Forecast
import com.runway.core.Money
import com.runway.core.Wishlist
import java.time.format.DateTimeFormatter

private val presets = listOf(100L, 250L, 500L, 1_000L, 2_000L, 5_000L)

/** Before paying anyone: what spending this amount would do to today, tomorrow and the bills coming up. */
@Composable
fun AffordScreen(state: AppState, startAmount: Long, go: (String) -> Unit, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(if (startAmount > 0) Money.plain(startAmount) else "") }
    val amount = Money.parse(text) ?: 0
    SubScreen("Can I afford this?", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AmountField(text, { text = it }, "How much?")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { rupees -> Chip(Money.format(rupees * 100), amount == rupees * 100) { text = rupees.toString() } }
                }
                when {
                    state.config == null || state.snapshot == null -> Muted("Set GoPo up first, then this can tell you.")
                    amount <= 0 -> Muted("Type an amount to see what it does to today, tomorrow and your upcoming bills. Nothing is recorded.")
                    state.runway != null -> RunwayAnswer(state, amount)
                    else -> CycleAnswer(state, amount)
                }
            }
            if (amount > 0 && state.snapshot != null) {
                PrimaryButton("I'm buying it, add as a spend", Modifier.padding(horizontal = Margin, vertical = 12.dp)) {
                    go("add?type=EXPENSE&amount=$amount")
                }
            }
        }
    }
}

@Composable
private fun CycleAnswer(state: AppState, amount: Long) {
    val config = state.config ?: return
    val afford = remember(state.txns, state.essentials, amount, state.today) {
        Afford.check(state.txns.map { it.toEntry() }, state.essentials.map { it.toCommitment() }, config.toPlan(), state.today, amount)
    }
    val before = afford.before
    val after = afford.after
    val bad = afford.dipsIntoReserve || !afford.fitsToday

    Headline(warning = bad) {
        Eyebrow(Money.format(amount))
        Text(
            when {
                afford.dipsIntoReserve -> "Not without using money kept for bills"
                !afford.fitsToday -> "Over today's limit by ${Money.format(-after.leftToday)}"
                afford.amount * 10 > before.leftToday * 7 -> "Yes, but it uses most of today"
                else -> "Yes, you can"
            },
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            when {
                afford.dipsIntoReserve ->
                    "${Money.format(afford.shortfall)} of it would come out of money set aside for essentials, debts or your reserve."
                !afford.fitsToday -> "You can still pay it. Later days make up for it: tomorrow's limit drops by ${Money.format(afford.tomorrowDrop.coerceAtLeast(0))}."
                else -> "${Money.format(after.leftToday)} would still be left for today."
            },
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
    }

    Section("What changes") {
        Line("Left today", "${Money.format(before.leftToday)} → ${Money.format(after.leftToday)}")
        Line("Tomorrow's limit", "${Money.format(before.tomorrowAllowance)} → ${Money.format(after.tomorrowAllowance)}")
        val now = state.projection
        val later = Forecast.project(after.safeToSpend, state.pace, after.spentToday, after.daysLeft, state.today)
        if (now != null) {
            Line("Left on payday at your pace", "${Money.format(now.endBalance.coerceAtLeast(0))} → ${Money.format(later.endBalance.coerceAtLeast(0))}")
        }
        Wishlist.daysOfSpending(amount, state.dayWorth)?.let { Line("That's", "$it days of spending") }
    }

    // Bills coming up this week, against what is in hand once this is spent.
    val soon = Bills.within(state.bills, state.today, 7)
    if (soon.isNotEmpty()) {
        val short = Bills.shortfall(soon, before.bank + before.cash - amount)
        val day = DateTimeFormatter.ofPattern("d MMM")
        Panel {
            Text(
                if (short > 0) "Bills this week wouldn't be covered" else "Bills this week stay covered",
                style = MaterialTheme.typography.titleSmall,
                color = if (short > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            soon.forEach { Line(it.name + " · " + it.date.format(day), Money.format(it.amount)) }
            if (short > 0) Muted("${Money.format(short)} short once this is spent.")
        }
    }
}

@Composable
private fun RunwayAnswer(state: AppState, amount: Long) {
    val runway = state.runway ?: return
    val days = runway.days
    Headline(warning = false) {
        Eyebrow(Money.format(amount))
        if (runway.perDay > 0) {
            val after = state.today.plusDays((runway.available - amount).coerceAtLeast(0) / runway.perDay)
            Text("Your money would last until ${dayInSentence(after, state.today)}", style = MaterialTheme.typography.headlineMedium)
            runway.until?.let { Text("Now it lasts until ${dayInSentence(it, state.today)}.", Modifier.padding(top = 8.dp)) }
        } else {
            Text("Record some spending first and this can tell you.", style = MaterialTheme.typography.titleMedium)
        }
        if (days != null && days < 14) Muted("Your money is already running short.", Modifier.padding(top = 4.dp))
    }
    Wishlist.daysOfSpending(amount, state.dayWorth)?.let { Muted("That's $it days of spending.") }
}
