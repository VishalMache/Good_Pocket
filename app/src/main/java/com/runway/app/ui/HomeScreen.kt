package com.runway.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.core.Frequency
import com.runway.core.Ledger
import com.runway.core.Money
import com.runway.core.Recurring
import com.runway.core.Rollover
import com.runway.core.RunwayEstimate
import com.runway.core.Snapshot
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** One thing Tuckday would like the user to do. */
private data class Prompt(
    val key: String,
    val title: String,
    val body: String,
    val action: String,
    val dismiss: String? = null,
    val onDismiss: () -> Unit = {},
    val onClick: () -> Unit,
)

private val longDay = DateTimeFormatter.ofPattern("EEEE, d MMMM")

@Composable
fun HomeScreen(
    state: AppState,
    trackingOff: Boolean,
    go: (String) -> Unit,
    onNotMonthlyMoney: (Long) -> Unit,
    dismissedSubscriptions: Set<String>,
    onAddSubscription: (Recurring) -> Unit,
    onDismissSubscription: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = state.snapshot ?: return

    // Most urgent first. Only the first shows until the user asks for the rest.
    val prompts = buildList {
        val arrived = state.monthlyMoney
        if (arrived != null) {
            add(
                Prompt(
                    "arrived", "${Money.format(arrived.amount)} arrived. New month?",
                    "Check your essentials and reserve, and get a fresh daily number.", "Start new cycle",
                    "Not this one", { onNotMonthlyMoney(arrived.id) },
                ) { go("setup?mode=PAYDAY") },
            )
        } else if (snapshot.cycleEnded && !state.runwayMode) {
            add(
                Prompt(
                    "ended", "Has your money arrived?",
                    "Your payday has passed. Start a new cycle for a fresh daily number.", "Start new cycle",
                ) { go("setup?mode=PAYDAY") },
            )
        }
        val pending = state.review.size
        if (pending > 0) {
            add(
                Prompt(
                    "review", if (pending == 1) "1 payment to confirm" else "$pending payments to confirm",
                    "Already counted. One tap each tells Tuckday what they were.", "Review",
                ) { go("review") },
            )
        }
        if (state.reviewDue) {
            add(Prompt("week", "Your week in 60 seconds", "Where the money went, and one thing to try.", "Open") { go("week") })
        }
        state.subscriptions(dismissedSubscriptions).firstOrNull()?.let { found ->
            val every = if (found.every == Frequency.MONTHLY) "monthly" else "weekly"
            add(
                Prompt(
                    "subscription-${found.key}", "${found.name} looks like a $every payment",
                    "${Money.format(found.amount)} each time, next around ${found.next.format(DateTimeFormatter.ofPattern("d MMM"))}. " +
                        "Add it as an essential and Tuckday keeps that money aside.",
                    "Add it", "Not this", { onDismissSubscription(found.key) },
                ) { onAddSubscription(found) },
            )
        }
        if (state.checkInDue) {
            add(Prompt("checkin", "Weekly money check", "Two numbers keep your daily limit honest.", "Check now") { go("checkin") })
        }
        if (trackingOff) {
            add(Prompt("tracking", "Track payments automatically", "Turn it on once. Nothing leaves your phone.", "Set up") { go("tracking") })
        }
    }
    var allPrompts by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Margin, end = Margin, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") {
            TabHeader("Today", state.today.format(longDay)) {
                ToolButton(Ic.QrCodeScanner, "Scan & pay") { go("scan") }
                ToolButton(Ic.Settings, "Settings") { go("settings") }
            }
        }
        item(key = "hero") {
            val runway = state.runway
            if (runway != null) RunwayNumber(runway) else DailyNumber(state, snapshot)
        }
        item(key = "actions") { QuickActions(go) }
        item(key = "quick") {
            Panel { MenuRow(Ic.Edit, "Type or say it", "Like: 40 chai, 60 auto") { go("quick") } }
        }

        items(if (allPrompts) prompts else prompts.take(1), key = { it.key }) { prompt ->
            Nudge(
                prompt.title, prompt.body, prompt.action, Modifier.animateItem(),
                dismiss = prompt.dismiss, onDismiss = prompt.onDismiss, onClick = prompt.onClick,
            )
        }
        if (prompts.size > 1) item(key = "more") {
            TextButton({ allPrompts = !allPrompts }, Modifier.animateItem()) {
                Text(if (allPrompts) "Show less" else "${prompts.size - 1} more to look at")
            }
        }

        if (state.config?.rollover == Rollover.SAVE || snapshot.saved > 0) item(key = "goal") {
            Goal(state, snapshot) { go("setup?mode=EDIT") }
        }

        item(key = "money") { MoneySection(snapshot, state.runwayMode, go) }

        if (state.recurring.isNotEmpty()) item(key = "essentials") { Essentials(state, snapshot, go) }

        item(key = "recent") {
            Section("Recent", action = "See all", onAction = { go("activity") }) {
                state.txns.take(4).forEachIndexed { index, txn ->
                    if (index > 0) InsetDivider(48.dp)
                    TxnRow(txn, state) { go("add?txnId=${txn.id}") }
                }
                if (state.txns.isEmpty()) Muted("Nothing yet.", Modifier.padding(vertical = 12.dp))
            }
        }
    }
}

/** A figure with its name under it. */
@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Muted(label)
    }
}

@Composable
private fun DailyNumber(state: AppState, snapshot: Snapshot) {
    val over = snapshot.leftToday < 0
    val amount = animatedAmount(abs(snapshot.leftToday))
    val allowance = snapshot.todayAllowance
    Headline(warning = over) {
        Eyebrow(if (over) "Over today's limit by" else "Safe to spend today")
        Text(Money.format(amount), style = MaterialTheme.typography.displayLarge, maxLines = 1)
        Bar(
            if (allowance > 0) snapshot.spentToday else if (snapshot.spentToday > 0) 1 else 0,
            if (allowance > 0) allowance else 1,
            Modifier.padding(top = 12.dp, bottom = 8.dp),
            height = 4.dp,
        )
        Muted("${Money.format(snapshot.spentToday)} spent of ${Money.format(allowance)}")

        Rule(Modifier.padding(vertical = 16.dp))
        val note = when {
            snapshot.safeToSpend < 0 -> "${Money.format(-snapshot.safeToSpend)} short of essentials and reserve."
            snapshot.cycleEnded -> "Spreading what's left over 7 days."
            snapshot.daysLeft == 1 -> "Last day before your money arrives."
            else -> null
        }
        if (note != null) {
            Text(note, style = MaterialTheme.typography.bodyMedium)
        } else {
            Row {
                Stat(state.daysLabel, "until your money", Modifier.weight(1f))
                Stat(Money.format(snapshot.tomorrowAllowance), "tomorrow's number", Modifier.weight(1f))
            }
        }
        if (snapshot.guardActive) Muted("Kept 20% lower for your first ${Ledger.GUARD_DAYS} days.", Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun RunwayNumber(runway: RunwayEstimate) {
    val days = runway.days
    val low = days != null && days < 14
    Headline(warning = low) {
        Eyebrow("Your money lasts until")
        Text(
            runway.until?.format(DateTimeFormatter.ofPattern("d MMM")) ?: "—",
            style = MaterialTheme.typography.displayLarge,
        )
        if (days == null) {
            Muted("Record some spending and a date appears.")
        } else {
            Rule(Modifier.padding(vertical = 16.dp))
            Row {
                Stat(if (days == 1) "1 day" else "$days days", "at your recent pace", Modifier.weight(1f))
                Stat(Money.format(runway.perDay), "spent a day", Modifier.weight(1f))
            }
            Muted("${Money.format(runway.available.coerceAtLeast(0))} is free to live on.", Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun QuickActions(go: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().group().padding(4.dp).height(IntrinsicSize.Max)) {
        val each = Modifier.weight(1f).fillMaxHeight()
        ActionTile(Ic.ShoppingCart, "Spent", each) { go("add?type=EXPENSE") }
        ActionTile(Ic.ArrowDownward, "Received", each) { go("add?type=INCOME") }
        ActionTile(Ic.VolunteerActivism, "Lent", each) { go("add?type=LEND") }
        ActionTile(Ic.Undo, "Got back", each) { go("add?type=REPAYMENT") }
        ActionTile(Ic.Group, "Split", each) { go("livekitty") }
    }
}

@Composable
private fun Goal(state: AppState, snapshot: Snapshot, onClick: () -> Unit) {
    val config = state.config ?: return
    Section("Saving for", action = "Edit", onAction = onClick) {
        Line(config.goalName.ifBlank { "A rainy day" }, Money.format(snapshot.saved))
        if (config.goalTarget > 0) {
            Bar(snapshot.saved, config.goalTarget, Modifier.padding(vertical = 8.dp))
            val remaining = config.goalTarget - snapshot.saved
            Muted(if (remaining > 0) "${Money.format(remaining)} to go" else "Goal reached")
        } else {
            Muted("Grows when you spend less than your daily limit.")
        }
    }
}

@Composable
private fun MoneySection(snapshot: Snapshot, runwayMode: Boolean, go: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val kept = snapshot.reserved + snapshot.emergency + snapshot.saved + snapshot.debtReserved + snapshot.fundsReserved
    Section("Your money") {
        Line("Bank", Money.format(snapshot.bank))
        Line("Cash", Money.format(snapshot.cash))
        Rule(Modifier.padding(vertical = 8.dp))
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Safe to spend", style = MaterialTheme.typography.titleMedium)
                Muted("${Money.format(kept)} is set aside")
            }
            Text(Money.format(snapshot.safeToSpend), style = MaterialTheme.typography.titleLarge)
            Icon(
                if (expanded) Ic.ExpandLess else Ic.ExpandMore,
                if (expanded) "Hide details" else "Show details",
                Modifier.padding(start = 8.dp).size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(top = 4.dp)) {
                Line("Kept for essentials", "−" + Money.format(snapshot.reserved))
                Line("Emergency reserve", "−" + Money.format(snapshot.emergency))
                if (snapshot.saved > 0) Line("Saved", "−" + Money.format(snapshot.saved))
                if (snapshot.fundsReserved > 0) Line("Sinking funds", "−" + Money.format(snapshot.fundsReserved))
                if (snapshot.debtReserved > 0) Line("Money you owe, due soon", "−" + Money.format(snapshot.debtReserved))
                if (snapshot.owing > snapshot.debtReserved) {
                    Muted("You also owe ${Money.format(snapshot.owing - snapshot.debtReserved)} that falls due after your next payday.")
                }
                if (snapshot.receivable > 0) {
                    Muted("Friends owe you ${Money.format(snapshot.receivable)}. It counts only once it's back.")
                }
            }
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!runwayMode) SoftButton("Money arrived", Modifier.weight(1f)) { go("setup?mode=PAYDAY") }
            SoftButton("Check balances", Modifier.weight(1f)) { go("checkin") }
        }
    }
}

@Composable
private fun Essentials(state: AppState, snapshot: Snapshot, go: (String) -> Unit) {
    Section("Essentials", action = "Edit", onAction = { go("setup?mode=EDIT") }) {
        var shown = 0
        snapshot.essentials.forEach { status ->
            val name = state.essentials.firstOrNull { it.id == status.id }?.name ?: return@forEach
            shown++
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Muted("${Money.format(status.paid)} of ${Money.format(status.total)}")
                }
                Bar(status.paid, status.total, Modifier.padding(top = 8.dp))
            }
        }
        if (shown == 0) Muted("Nothing due this cycle.", Modifier.padding(vertical = 8.dp))
    }
}
