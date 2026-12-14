package com.runway.app.ui

import androidx.compose.ui.unit.sp
import java.time.temporal.ChronoUnit
import com.runway.core.Bills
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.runway.core.TxnType
import java.time.LocalTime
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
import com.runway.core.RunwayEstimate
import com.runway.core.Snapshot
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** One thing GoPo would like the user to do. */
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
    trackingOn: Boolean,
    go: (String) -> Unit,
    onJar: (Boolean) -> Unit,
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
        // Bills first: a missed bill costs more than a late question.
        val soon = Bills.within(state.bills, state.today, 7)
        if (soon.isNotEmpty()) {
            val short = Bills.shortfall(soon, snapshot.bank + snapshot.cash)
            val first = soon.first()
            val inDays = ChronoUnit.DAYS.between(state.today, first.date).toInt()
            if (short > 0) {
                add(
                    Prompt(
                        "bills-short", "Bills due this week may not be covered",
                        "${Money.format(short)} short for ${soon.joinToString { it.name }}. Check your balances, or add the money that's coming.",
                        "Check balances",
                    ) { go("checkin") },
                )
            } else if (inDays <= 2) {
                val whenText = when (inDays) { 0 -> "today"; 1 -> "tomorrow"; else -> "in $inDays days" }
                add(
                    Prompt(
                        "bill-${first.id}", "${first.name} ${Money.format(first.amount)} is due $whenText",
                        "It's already set aside. Record it once it's paid.", "I've paid it",
                    ) { go("add?type=EXPENSE&essentialId=${first.id}&amount=${first.amount}") },
                )
            }
        }
        val pending = state.review.size
        if (pending > 0) {
            add(
                Prompt(
                    "review", if (pending == 1) "1 payment to confirm" else "$pending payments to confirm",
                    "Already counted. One tap each tells GoPo what they were.", "Review payments",
                ) { go("review") },
            )
        }
        if (state.reviewDue) {
            add(Prompt("week-review", "Your week in 60 seconds", "Where the money went, and one thing to try.", "See my week") { go("week") })
        }
        state.subscriptions(dismissedSubscriptions).firstOrNull()?.let { found ->
            val every = if (found.every == Frequency.MONTHLY) "monthly" else "weekly"
            add(
                Prompt(
                    "subscription-${found.key}", "${found.name} looks like a $every payment",
                    "${Money.format(found.amount)} each time, next around ${found.next.format(DateTimeFormatter.ofPattern("d MMM"))}. " +
                        "Add it as an essential and GoPo keeps that money aside.",
                    "Add it", "Not this", { onDismissSubscription(found.key) },
                ) { onAddSubscription(found) },
            )
        }
        if (state.checkInDue) {
            add(Prompt("checkin", "Weekly money check", "Two numbers keep your daily limit honest.", "Update balances") { go("checkin") })
        }
        val lastNoticed = state.lastNoticed
        if (trackingOn && lastNoticed != null) {
            val quiet = ChronoUnit.DAYS.between(lastNoticed.date, state.today).toInt()
            val addedByHand = state.txns.any { !it.auto && it.type == TxnType.EXPENSE && it.at > lastNoticed.at }
            // Spending is being typed in while no payment has been noticed for days: alerts have probably stopped.
            if (quiet >= 3 && addedByHand) {
                add(
                    Prompt(
                        "quiet", "No payment noticed for $quiet days",
                        "Alerts may be blocked, so your number could look safer than it is. Check tracking and your balances.",
                        "Check tracking",
                    ) { go("tracking") },
                )
            }
        }
        if (trackingOff) {
            add(Prompt("tracking", "Track payments automatically", "Turn it on once. Nothing leaves your phone.", "Turn it on") { go("tracking") })
        }
    }
    var allPrompts by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Margin, end = Margin, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "header") {
            TabHeader(greeting(), state.today.format(longDay)) {
                ToolButton(Ic.Settings, "Settings") { go("settings") }
            }
        }
        // The balance sits inside the daily card; runway mode has no daily card, so it gets its own.
        if (state.runway != null) item(key = "balance") { BalanceCard(state, snapshot, go) }
        item(key = "hero") {
            val runway = state.runway
            if (runway != null) RunwayNumber(runway) else DailyNumber(state, snapshot)
        }
        item(key = "actions") { QuickActions(go) }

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

        if (!state.runwayMode) item(key = "jar") { LeftoverJar(state, snapshot, go, onJar) }

        item(key = "week") { WeekSection(state, go) }

        if (state.projection?.perDay?.let { it > 0 } == true) item(key = "forecast") { ForecastCard(state) }

        item(key = "money") { MoneySection(snapshot, state.runwayMode, go) }

        if (snapshot.receivable > 0 || snapshot.owing > 0) item(key = "people") { PeopleSummary(snapshot, go) }

        if (state.recurring.isNotEmpty()) item(key = "essentials") { Essentials(state, snapshot, go) }

        item(key = "categories") { MonthCategories(state) }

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
    val allowance = snapshot.todayAllowance
    val left = animatedAmount(abs(snapshot.leftToday))
    val share = if (!over && allowance > 0) (snapshot.leftToday.toFloat() / allowance).coerceIn(0f, 1f) else 0f
    var hidden by rememberSaveable { mutableStateOf(false) }
    fun money(amount: Long) = if (hidden) "••••" else Money.format(amount)
    val note = when {
        snapshot.safeToSpend < 0 -> "${Money.format(-snapshot.safeToSpend)} short of essentials and reserve."
        snapshot.cycleEnded -> "Spreading what's left over 7 days."
        snapshot.daysLeft == 1 -> "Last day before your money arrives."
        else -> null
    }
    Headline(warning = over) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Eyebrow(if (over) "Over today's limit" else "Left to spend today")
                Text(
                    Money.format(left),
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp, lineHeight = 48.sp),
                    maxLines = 1,
                )
                Muted("${Money.format(snapshot.spentToday)} spent of ${Money.format(allowance)}")
                if (note == null) {
                    Text(
                        "${state.daysLabel} to payday",
                        Modifier.padding(top = 10.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            TickDial(share, Modifier.size(116.dp))
        }
        if (note != null) Fact(note, Ic.CalendarMonth, Modifier.padding(top = 10.dp))
        if (snapshot.guardActive) Muted("Kept 20% lower for your first ${Ledger.GUARD_DAYS} days.", Modifier.padding(top = 8.dp))

        Rule(Modifier.padding(top = 16.dp, bottom = 12.dp))
        Row {
            Column(Modifier.weight(1f)) {
                Muted("Tomorrow")
                Text(Money.format(snapshot.tomorrowAllowance), style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
            Column(
                Modifier.weight(1f).clickable(onClickLabel = if (hidden) "Show balance" else "Hide balance") { hidden = !hidden },
                horizontalAlignment = Alignment.End,
            ) {
                Muted("Balance")
                Text(money(snapshot.bank + snapshot.cash), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                if (snapshot.cash != 0L) Muted("Bank ${money(snapshot.bank)} · Cash ${money(snapshot.cash)}")
            }
        }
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

/** What people do most: record a spend, by hand or by voice. The other common starts sit under it. */
@Composable
private fun QuickActions(go: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton("Add a spend", Modifier.weight(1f)) { go("add?type=EXPENSE") }
            Box(
                Modifier.size(52.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = "Say it") { go("add?type=EXPENSE&listen=true") },
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.Mic, "Say it", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary) }
        }
        Row(Modifier.fillMaxWidth().group().padding(4.dp).height(IntrinsicSize.Max)) {
            val each = Modifier.weight(1f).fillMaxHeight()
            ActionTile(Ic.ArrowDownward, "Money in", each) { go("add?type=INCOME") }
            ActionTile(Ic.CheckCircle, "Can I afford?", each) { go("afford") }
            ActionTile(Ic.VolunteerActivism, "Lent", each) { go("add?type=LEND") }
            ActionTile(Ic.Group, "Split a bill", each) { go("split") }
        }
    }
}

/** Money between you and friends, so it is never far from the daily number. */
@Composable
private fun PeopleSummary(snapshot: Snapshot, go: (String) -> Unit) {
    Section("Between friends", action = "See all", onAction = { go("friends") }) {
        if (snapshot.receivable > 0) Line("Friends owe you", Money.format(snapshot.receivable))
        if (snapshot.owing > 0) Line("You owe", Money.format(snapshot.owing))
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
    Section("Free to spend this cycle") {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    Money.format(snapshot.safeToSpend),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (snapshot.safeToSpend < 0) pocket.negative else MaterialTheme.colorScheme.onSurface,
                )
                Muted("after ${Money.format(kept)} set aside")
            }
            Text(
                if (expanded) "Hide" else "How?",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                if (expanded) Ic.ExpandLess else Ic.ExpandMore,
                null,
                Modifier.padding(start = 4.dp).size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(bottom = 4.dp)) {
                Rule(Modifier.padding(bottom = 4.dp))
                Line("Bank and cash", Money.format(snapshot.bank + snapshot.cash))
                Line("Kept for essentials", "−" + Money.format(snapshot.reserved))
                Line("Emergency reserve", "−" + Money.format(snapshot.emergency))
                if (snapshot.saved > 0) Line("Saved", "−" + Money.format(snapshot.saved))
                if (snapshot.fundsReserved > 0) Line("Sinking funds", "−" + Money.format(snapshot.fundsReserved))
                if (snapshot.debtReserved > 0) Line("Money you owe, due soon", "−" + Money.format(snapshot.debtReserved))
                Rule(Modifier.padding(vertical = 4.dp))
                Line("Free to spend", Money.format(snapshot.safeToSpend), strong = true)
                if (snapshot.owing > snapshot.debtReserved) {
                    Muted("You also owe ${Money.format(snapshot.owing - snapshot.debtReserved)} that falls due after your next payday.")
                }
                if (snapshot.receivable > 0) {
                    Muted("Friends owe you ${Money.format(snapshot.receivable)}. It counts only once it's back.")
                }
            }
        }
        if (!runwayMode) {
            Rule(Modifier.padding(top = 4.dp))
            TextButton({ go("setup?mode=PAYDAY") }, Modifier.padding(top = 2.dp)) {
                Text("Money came early? Start a new cycle")
            }
        }
    }
}

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

/** What is in the bank and in the wallet, on one line. A tap hides the amounts. */
@Composable
private fun BalanceCard(state: AppState, snapshot: Snapshot, go: (String) -> Unit) {
    var hidden by rememberSaveable { mutableStateOf(false) }
    fun shown(amount: Long) = if (hidden) "••••" else Money.format(amount)
    Row(
        Modifier.fillMaxWidth().group().clickable(onClickLabel = if (hidden) "Show amounts" else "Hide amounts") { hidden = !hidden }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.AccountBalanceWallet, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text("Balance", style = MaterialTheme.typography.labelLarge)
            Muted("Bank ${shown(snapshot.bank)} · Cash ${shown(snapshot.cash)}", Modifier)
        }
        Text(shown(animatedAmount(snapshot.bank + snapshot.cash)), style = MaterialTheme.typography.titleLarge, maxLines = 1)
    }
}

/** Where free money stands on payday if the recent pace holds, and when it runs out if it won't. */
@Composable
private fun ForecastCard(state: AppState) {
    val p = state.projection ?: return
    val snapshot = state.snapshot ?: return
    val short = p.endBalance < 0
    val out = p.runsOutOn
    Section("If you keep this pace") {
        Column(Modifier.padding(vertical = 10.dp)) {
            if (short && out != null) {
                val early = ChronoUnit.DAYS.between(out, state.today.plusDays(p.daysLeft.toLong())).toInt().coerceAtLeast(1)
                Text(
                    "Runs out ${dayInSentence(out, state.today)}",
                    style = MaterialTheme.typography.titleLarge,
                    color = pocket.negative,
                )
                Muted("$early ${if (early == 1) "day" else "days"} before your money arrives")
                val until = ChronoUnit.DAYS.between(state.today, out).toInt().coerceIn(0, p.daysLeft)
                Bar(until.toLong(), p.daysLeft.toLong(), Modifier.padding(top = 12.dp, bottom = 8.dp), color = pocket.negative, height = 4.dp)
            } else {
                Text(Money.format(p.endBalance), style = MaterialTheme.typography.titleLarge, color = pocket.positive)
                Muted("left to spend when your money arrives, ${state.daysLabel} from now")
            }
            val lasts = snapshot.safeToSpend.coerceAtLeast(0) / p.daysLeft
            Muted(
                "You've been spending about ${Money.format(p.perDay)} a day." +
                    if (short) " Keeping to ${Money.format(lasts)} a day would last to payday." else "",
                Modifier.padding(top = if (short) 0.dp else 8.dp),
            )
        }
    }
}

@Composable
private fun Essentials(state: AppState, snapshot: Snapshot, go: (String) -> Unit) {
    Section("Essentials", action = "Edit", onAction = { go("setup?mode=EDIT") }) {
        var shown = 0
        snapshot.essentials.forEach { status ->
            val item = state.essentials.firstOrNull { it.id == status.id } ?: return@forEach
            val name = item.name
            shown++
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                        item.dueDayOfMonth?.takeIf { status.paid < status.total }?.let {
                            Muted("Due ${Bills.nextDue(it, state.today).format(DateTimeFormatter.ofPattern("d MMM"))}")
                        }
                    }
                    Muted("${Money.format(status.paid)} of ${Money.format(status.total)}")
                }
                Bar(status.paid, status.total, Modifier.padding(top = 8.dp))
            }
        }
        if (shown == 0) Muted("Nothing due this cycle.", Modifier.padding(vertical = 8.dp))
    }
}
