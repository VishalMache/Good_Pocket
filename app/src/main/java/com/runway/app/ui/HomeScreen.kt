package com.runway.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.SouthWest
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "hero") {
            val runway = state.runway
            if (runway != null) RunwayHero(runway) else Hero(state, snapshot)
        }
        item(key = "actions") { QuickActions(go) }
        item(key = "scan") {
            Panel(padding = PaddingValues(0.dp)) {
                MenuRow(Icons.Rounded.QrCodeScanner, "Scan & pay", "See what it costs you before you pay") { go("scan") }
            }
        }

        val arrived = state.monthlyMoney
        if (arrived != null) {
            item(key = "arrived") {
                Nudge(
                    "${Money.format(arrived.amount)} arrived. New month?",
                    "Check your essentials and reserve, and get a fresh daily number.",
                    "Start new cycle",
                    Modifier.animateItem(),
                    dismiss = "Not this one",
                    onDismiss = { onNotMonthlyMoney(arrived.id) },
                ) { go("setup?mode=PAYDAY") }
            }
        } else if (snapshot.cycleEnded && !state.runwayMode) {
            item(key = "ended") {
                Nudge(
                    "Has your money arrived?",
                    "Your payday has passed. Start a new cycle for a fresh daily number.",
                    "Start new cycle",
                    Modifier.animateItem(),
                ) { go("setup?mode=PAYDAY") }
            }
        }
        val pending = state.review.size
        if (pending > 0) item(key = "review") {
            Nudge(
                if (pending == 1) "1 payment to confirm" else "$pending payments to confirm",
                "Already counted. One tap each tells Tuckday what they were.",
                "Review",
                Modifier.animateItem(),
            ) { go("review") }
        }
        if (state.reviewDue) item(key = "week") {
            Nudge("Your week in 60 seconds", "Where the money went, and one thing to try.", "Open", Modifier.animateItem()) {
                go("week")
            }
        }
        val subscription = state.subscriptions(dismissedSubscriptions).firstOrNull()
        if (subscription != null) item(key = "subscription-${subscription.key}") {
            val every = if (subscription.every == Frequency.MONTHLY) "monthly" else "weekly"
            Nudge(
                "${subscription.name} looks like a $every payment",
                "${Money.format(subscription.amount)} each time, next around ${subscription.next.format(DateTimeFormatter.ofPattern("d MMM"))}. " +
                    "Add it as an essential and Tuckday keeps that money aside.",
                "Add it",
                Modifier.animateItem(),
                dismiss = "Not this",
                onDismiss = { onDismissSubscription(subscription.key) },
            ) { onAddSubscription(subscription) }
        }
        if (state.checkInDue) item(key = "checkin") {
            Nudge("Weekly money check", "Two numbers keep your daily limit honest.", "Check now", Modifier.animateItem()) {
                go("checkin")
            }
        }
        if (trackingOff) item(key = "tracking") {
            Nudge("Track payments automatically", "Turn it on once. Nothing leaves your phone.", "Set up", Modifier.animateItem()) {
                go("tracking")
            }
        }

        if (state.config?.rollover == Rollover.SAVE || snapshot.saved > 0) item(key = "goal") {
            Goal(state, snapshot) { go("setup?mode=EDIT") }
        }

        item(key = "money-title") { SectionTitle("Your money") }
        item(key = "money") { MoneyCard(snapshot, state.runwayMode, go) }

        if (state.recurring.isNotEmpty()) {
            item(key = "essentials-title") { SectionTitle("Essentials this cycle") }
            item(key = "essentials") {
                Panel(onClick = { go("setup?mode=EDIT") }) {
                    snapshot.essentials.forEach { status ->
                        val name = state.essentials.firstOrNull { it.id == status.id }?.name ?: return@forEach
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            Text(name, Modifier.weight(1f))
                            Muted("${Money.format(status.paid)} of ${Money.format(status.total)}")
                        }
                        Bar(status.paid, status.total, Modifier.padding(top = 4.dp, bottom = 6.dp))
                    }
                }
            }
        }

        item(key = "recent-title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Recent", Modifier.weight(1f))
                TextButton({ go("activity") }) { Text("See all") }
            }
        }
        item(key = "recent") {
            Panel(padding = PaddingValues(vertical = 4.dp)) {
                state.txns.take(4).forEach { txn -> TxnRow(txn, state) { go("add?txnId=${txn.id}") } }
                if (state.txns.isEmpty()) Text("Nothing yet.", Modifier.padding(16.dp))
            }
        }
    }
}

@Composable
fun Bar(value: Long, total: Long, modifier: Modifier = Modifier) {
    val fraction = if (total > 0) (value.toFloat() / total).coerceIn(0f, 1f) else 0f
    val shown by animateFloatAsState(fraction, tween(500), label = "bar")
    LinearProgressIndicator(
        progress = { shown },
        modifier = modifier.fillMaxWidth().height(6.dp),
        drawStopIndicator = {},
    )
}

@Composable
private fun Hero(state: AppState, snapshot: Snapshot) {
    val over = snapshot.leftToday < 0
    val soft = Color.White.copy(alpha = 0.78f)
    val amount = animatedAmount(abs(snapshot.leftToday))
    val used by animateFloatAsState(
        when {
            snapshot.todayAllowance > 0 -> (snapshot.spentToday.toFloat() / snapshot.todayAllowance).coerceIn(0f, 1f)
            snapshot.spentToday > 0 -> 1f
            else -> 0f
        },
        tween(600),
        label = "used",
    )
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(heroBrush(over)).padding(22.dp)) {
        Text(if (over) "Over today's limit by" else "You can spend today", color = soft, style = MaterialTheme.typography.titleSmall)
        Text(Money.format(amount), color = Color.White, style = MaterialTheme.typography.displayLarge, maxLines = 1)
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { used },
            modifier = Modifier.fillMaxWidth().height(8.dp),
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.22f),
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Spent ${Money.format(snapshot.spentToday)} of ${Money.format(snapshot.todayAllowance)}",
            color = soft,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(14.dp))
        when {
            snapshot.safeToSpend < 0 -> HeroNote("${Money.format(-snapshot.safeToSpend)} short of essentials and reserve")
            snapshot.cycleEnded -> HeroNote("Spreading what's left over 7 days")
            snapshot.daysLeft == 1 -> HeroNote("Last day before your money arrives")
            else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeroNote("${state.daysLabel} to go")
                    HeroNote("Tomorrow ${Money.format(snapshot.tomorrowAllowance)}")
                }
                if (snapshot.guardActive) HeroNote("Kept 20% lower for your first ${Ledger.GUARD_DAYS} days")
            }
        }
    }
}

@Composable
private fun RunwayHero(runway: RunwayEstimate) {
    val soft = Color.White.copy(alpha = 0.78f)
    val days = runway.days
    val low = days != null && days < 14
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(heroBrush(low)).padding(22.dp)) {
        Text("Your money lasts until", color = soft, style = MaterialTheme.typography.titleSmall)
        Text(
            runway.until?.format(DateTimeFormatter.ofPattern("d MMM")) ?: "—",
            color = Color.White,
            style = MaterialTheme.typography.displayLarge,
        )
        Spacer(Modifier.height(10.dp))
        if (days == null) {
            HeroNote("Record some spending and a date appears")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroNote(if (days == 1) "1 day at your recent pace" else "$days days at your recent pace")
                HeroNote("About ${Money.format(runway.perDay)} a day · ${Money.format(runway.available.coerceAtLeast(0))} free")
            }
        }
    }
}

@Composable
private fun HeroNote(text: String) {
    Text(
        text,
        Modifier.clip(MaterialTheme.shapes.small).background(Color.White.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 6.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun QuickActions(go: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickAction(Icons.Rounded.NorthEast, "Spent", Modifier.weight(1f)) { go("add?type=EXPENSE") }
        QuickAction(Icons.Rounded.SouthWest, "Received", Modifier.weight(1f)) { go("add?type=INCOME") }
        QuickAction(Icons.Rounded.Handshake, "Lent", Modifier.weight(1f)) { go("add?type=LEND") }
        QuickAction(Icons.Rounded.Undo, "Got back", Modifier.weight(1f)) { go("add?type=REPAYMENT") }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconBadge(icon, MaterialTheme.colorScheme.primaryContainer, size = 40)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun Goal(state: AppState, snapshot: Snapshot, onClick: () -> Unit) {
    val config = state.config ?: return
    Panel(onClick = onClick) {
        Muted("Saving for")
        Row(verticalAlignment = Alignment.Bottom) {
            Text(config.goalName.ifBlank { "A rainy day" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(Money.format(snapshot.saved), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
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
private fun MoneyCard(snapshot: Snapshot, runwayMode: Boolean, go: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val kept = snapshot.reserved + snapshot.emergency + snapshot.saved + snapshot.debtReserved + snapshot.fundsReserved
    Panel {
        Row {
            Column(Modifier.weight(1f)) {
                Muted("In bank")
                Text(Money.format(snapshot.bank), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Muted("Cash in hand")
                Text(Money.format(snapshot.cash), style = MaterialTheme.typography.titleLarge)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Safe to spend", style = MaterialTheme.typography.titleMedium)
                Muted("${Money.format(kept)} is set aside")
            }
            Text(Money.format(snapshot.safeToSpend), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                if (expanded) "Hide details" else "Show details",
                Modifier.padding(start = 6.dp),
            )
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(top = 6.dp)) {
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
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!runwayMode) {
                OutlinedButton({ go("setup?mode=PAYDAY") }, Modifier.weight(1f)) { Text("Money arrived", maxLines = 1) }
            }
            OutlinedButton({ go("checkin") }, Modifier.weight(1f)) { Text("Check balances", maxLines = 1) }
        }
    }
}
