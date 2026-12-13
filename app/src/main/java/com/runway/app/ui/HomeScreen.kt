package com.runway.app.ui

import java.time.temporal.ChronoUnit
import com.runway.core.Bills
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.material3.AlertDialog
import kotlin.math.sin
import kotlin.math.cos
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.runway.core.TxnType
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.time.format.TextStyle as DayStyle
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
        item(key = "balance") { BalanceCard(state, snapshot, go) }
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
    val spentShare = when {
        allowance > 0 -> (snapshot.spentToday.toFloat() / allowance).coerceIn(0f, 1f)
        snapshot.spentToday > 0 -> 1f
        else -> 0f
    }
    // Waking hours, 7 am to 11 pm: where the day is, so the gauge can say whether spending is ahead of it.
    val now = remember(state.today) { LocalTime.now() }
    val dayShare = (((now.hour + now.minute / 60f) - 7f) / 16f).coerceIn(0f, 1f)
    Headline(warning = over) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow(if (over) "Over today's limit" else "Safe to spend today", Modifier.weight(1f))
            if (!over && allowance > 0) {
                Tag(if (spentShare <= dayShare + 0.05f) "On pace" else "Spending fast")
            }
        }
        Gauge(
            fuel = if (over) 0f else 1f - spentShare,
            marker = 1f - dayShare,
            over = over,
            modifier = Modifier.fillMaxWidth().height(156.dp).padding(top = 8.dp),
        ) {
            Text(Money.format(left), style = MaterialTheme.typography.displayLarge, maxLines = 1)
            Muted(if (over) "more than your ${Money.format(allowance)}" else "left of ${Money.format(allowance)}")
        }

        Rule(Modifier.padding(top = 18.dp, bottom = 14.dp))
        val note = when {
            snapshot.safeToSpend < 0 -> "${Money.format(-snapshot.safeToSpend)} short of essentials and reserve."
            snapshot.cycleEnded -> "Spreading what's left over 7 days."
            snapshot.daysLeft == 1 -> "Last day before your money arrives."
            else -> null
        }
        Row {
            Stat(Money.format(snapshot.spentToday), "spent today", Modifier.weight(1f))
            Stat(Money.format(snapshot.tomorrowAllowance), "tomorrow", Modifier.weight(1f))
            if (note == null) Stat(state.daysLabel, "to payday", Modifier.weight(1f))
        }
        if (note != null) Fact(note, Ic.CalendarMonth, Modifier.padding(top = 10.dp))
        if (snapshot.guardActive) Muted("Kept 20% lower for your first ${Ledger.GUARD_DAYS} days.", Modifier.padding(top = 8.dp))
    }
}

/** A small label on the headline block. */
@Composable
private fun Tag(text: String) {
    Text(
        text,
        Modifier.clip(MaterialTheme.shapes.small).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium,
    )
}

/**
 * A half-circle fuel gauge: the bright arc is what is left of today, and the white dot is where
 * the day is. Staying right of the dot means spending is keeping pace with the day.
 */
@Composable
private fun Gauge(fuel: Float, marker: Float, over: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val shown by animateFloatAsState(fuel.coerceIn(0f, 1f), tween(800), label = "fuel")
    val ink = MaterialTheme.colorScheme.primary
    val warm = Color(0xFFFFC9B8)
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = 14.dp.toPx()
            val r = minOf(size.width / 2f, size.height) - stroke
            val center = Offset(size.width / 2f, size.height - stroke / 2f)
            val topLeft = Offset(center.x - r, center.y - r)
            val box = Size(r * 2, r * 2)
            // Quarter ticks just outside the arc.
            for (i in 0..4) {
                val angle = Math.toRadians(180.0 + 45.0 * i)
                val inner = r + stroke * 0.9f
                val outer = inner + 5.dp.toPx()
                drawLine(
                    Color.White.copy(alpha = 0.35f),
                    Offset(center.x + inner * cos(angle).toFloat(), center.y + inner * sin(angle).toFloat()),
                    Offset(center.x + outer * cos(angle).toFloat(), center.y + outer * sin(angle).toFloat()),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawArc(
                if (over) warm.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.16f),
                180f, 180f, false, topLeft, box,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (shown > 0.005f) {
                drawArc(ink, 180f, 180f * shown, false, topLeft, box, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            if (!over) {
                val angle = Math.toRadians(180.0 + 180.0 * marker.coerceIn(0f, 1f))
                val dot = Offset(center.x + r * cos(angle).toFloat(), center.y + r * sin(angle).toFloat())
                drawCircle(Color.White, stroke * 0.42f, dot)
                drawCircle(Color.Black.copy(alpha = 0.25f), stroke * 0.42f, dot, style = Stroke(1.dp.toPx()))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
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

/**
 * Where unspent daily money goes. Collecting: it drops into the jar each night and is kept out of spending.
 * Not collecting: it raises the coming days, and the card offers to collect it instead.
 */
@Composable
private fun LeftoverJar(state: AppState, snapshot: Snapshot, go: (String) -> Unit, onJar: (Boolean) -> Unit) {
    val config = state.config ?: return
    val collecting = config.rollover == Rollover.SAVE
    var emptying by remember { mutableStateOf(false) }
    val tonight = snapshot.leftToday.coerceAtLeast(0)
    val target = config.goalTarget
    val fill = when {
        !collecting -> 0f
        target > 0 -> snapshot.saved.toFloat() / target
        snapshot.todayAllowance > 0 -> snapshot.saved.toFloat() / (snapshot.todayAllowance * 10)
        else -> 0f
    }.coerceIn(0f, 1f)
    Section("Leftover jar", action = if (collecting) "Edit goal" else null, onAction = { go("setup?mode=EDIT") }) {
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Jar(fill, Modifier.size(width = 56.dp, height = 68.dp))
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                if (collecting) {
                    Text(Money.format(animatedAmount(snapshot.saved)), style = MaterialTheme.typography.headlineSmall)
                    Muted(config.goalName.ifBlank { "Saved from your daily limits" })
                    if (tonight > 0) {
                        Text(
                            "+${Money.format(tonight)} goes in tonight if you don't spend it",
                            Modifier.padding(top = 6.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = pocket.positive,
                        )
                    }
                } else {
                    Text("Keep what you don't spend", style = MaterialTheme.typography.titleMedium)
                    Muted(
                        if (tonight > 0) "Today's unspent ${Money.format(tonight)} would raise your coming days. Collect it here instead."
                        else "Unspent money raises your coming days. Collect it here instead.",
                    )
                }
            }
        }
        if (collecting && target > 0) {
            Bar(snapshot.saved, target, Modifier.padding(bottom = 6.dp))
            val remaining = target - snapshot.saved
            Muted(if (remaining > 0) "${Money.format(remaining)} to go" else "Goal reached", Modifier.padding(bottom = 6.dp))
        }
        Rule(Modifier.padding(top = 4.dp))
        if (collecting) {
            TextButton({ emptying = true }) { Text("Use jar money") }
        } else {
            TextButton({ onJar(true) }) { Text("Start collecting leftovers") }
        }
    }
    if (emptying) {
        AlertDialog(
            onDismissRequest = { emptying = false },
            title = { Text("Use your jar money?") },
            text = {
                Text(
                    "${Money.format(snapshot.saved)} goes back into what you can spend, and the jar stops collecting. " +
                        "You can start collecting again any time.",
                )
            },
            confirmButton = { TextButton({ emptying = false; onJar(false) }) { Text("Use it") } },
            dismissButton = { TextButton({ emptying = false }) { Text("Keep saving") } },
        )
    }
}

/** A jar outline that fills from the bottom. */
@Composable
private fun Jar(fill: Float, modifier: Modifier) {
    val shown by animateFloatAsState(fill, tween(900), label = "jar")
    val glass = MaterialTheme.colorScheme.outline
    val liquid = pocket.positive
    Canvas(modifier) {
        val line = 2.dp.toPx()
        val neckH = size.height * 0.16f
        val neckInset = size.width * 0.2f
        val body = Size(size.width, size.height - neckH)
        val radius = CornerRadius(12.dp.toPx())
        val top = neckH
        val inner = Size(body.width - line * 4, body.height - line * 4)
        val level = inner.height * shown
        if (level > 0f) {
            clipRect(top = top + line * 2 + inner.height - level, bottom = size.height) {
                drawRoundRect(
                    liquid.copy(alpha = 0.85f),
                    Offset(line * 2, top + line * 2),
                    inner,
                    CornerRadius(9.dp.toPx()),
                )
            }
        }
        drawRoundRect(glass, Offset(0f, top), body, radius, style = Stroke(line))
        // Lid.
        drawRoundRect(
            glass,
            Offset(neckInset, 0f),
            Size(size.width - neckInset * 2, neckH * 0.75f),
            CornerRadius(3.dp.toPx()),
        )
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

/** Spending for each of the last seven days, against the daily limit. */
@Composable
private fun WeekSection(state: AppState, go: (String) -> Unit) {
    val days = remember(state.today) { (6 downTo 0).map { state.today.minusDays(it.toLong()) } }
    val spent = remember(state.txns, state.today) {
        val byDay = state.txns.filter { it.type == TxnType.EXPENSE }.groupBy { it.date }
        days.map { day -> byDay[day]?.sumOf { it.amount } ?: 0L }
    }
    val limit = state.dayWorth
    val total = spent.sum()
    Section("Last 7 days", action = "All activity", onAction = { go("activity") }) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(Money.format(total), style = MaterialTheme.typography.titleLarge)
                Muted("spent this week")
            }
            if (limit > 0) {
                val within = spent.count { it <= limit }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$within of 7", style = MaterialTheme.typography.titleLarge)
                    Muted("days within limit")
                }
            }
        }
        WeekBars(days, spent, limit, state.today, Modifier.padding(top = 16.dp, bottom = 8.dp))
        if (limit > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(width = 14.dp, height = 2.dp).background(MaterialTheme.colorScheme.onSurfaceVariant))
                Muted("Daily limit ${Money.format(limit)}")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun WeekBars(days: List<LocalDate>, spent: List<Long>, limit: Long, today: LocalDate, modifier: Modifier = Modifier) {
    val top = maxOf(spent.maxOrNull() ?: 0L, limit, 1L).toFloat() * 1.1f
    val guide = MaterialTheme.colorScheme.onSurfaceVariant
    val calm = MaterialTheme.colorScheme.primary
    val over = pocket.warning
    val empty = MaterialTheme.colorScheme.outlineVariant
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(110.dp).drawBehind {
                if (limit > 0) {
                    val y = size.height * (1f - limit / top)
                    drawLine(
                        guide.copy(alpha = 0.7f), Offset(0f, y), Offset(size.width, y),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                    )
                }
            },
            verticalAlignment = Alignment.Bottom,
        ) {
            days.forEachIndexed { i, day ->
                val value = spent[i]
                val fraction by animateFloatAsState((value / top).coerceIn(0f, 1f), tween(600), label = "day")
                val color = when {
                    value == 0L -> empty
                    limit > 0 && value > limit -> over
                    day == today -> calm
                    else -> calm.copy(alpha = 0.45f)
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.width(18.dp)
                            .fillMaxHeight(if (value == 0L) 0.02f else fraction.coerceAtLeast(0.04f))
                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(color),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            days.forEach { day ->
                val isToday = day == today
                Text(
                    if (isToday) "Today" else day.dayOfWeek.getDisplayName(DayStyle.SHORT, Locale.getDefault()),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Where this month's spending went, as one bar split by category. */
@Composable
private fun MonthCategories(state: AppState) {
    val month = state.today.withDayOfMonth(1)
    val totals = remember(state.txns, month) {
        state.txns.filter { it.type == TxnType.EXPENSE && !it.date.isBefore(month) }
            .groupBy { it.category ?: "Other" }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }
    }
    val total = totals.sumOf { it.value }
    if (total <= 0) return
    Section("${state.today.format(DateTimeFormatter.ofPattern("MMMM"))} by category") {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp).height(10.dp).clip(RoundedCornerShape(5.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            totals.forEach { (name, amount) ->
                Box(Modifier.weight(amount.toFloat()).fillMaxHeight().background(categoryColor(name.takeIf { it != "Other" })))
            }
        }
        totals.take(5).forEach { (name, amount) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(categoryColor(name.takeIf { it != "Other" })))
                Text(name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyLarge)
                Muted("${(amount * 100 / total)}%", Modifier.padding(end = 12.dp))
                Text(Money.format(amount), style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (totals.size > 5) Muted("and ${totals.size - 5} more", Modifier.padding(bottom = 8.dp))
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
