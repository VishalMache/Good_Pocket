package com.runway.app.ui

import androidx.compose.material3.OutlinedTextField
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Essential
import com.runway.app.data.PlanInput
import com.runway.core.Entry
import com.runway.core.Frequency
import com.runway.core.Ledger
import com.runway.core.Money
import com.runway.core.Plan
import com.runway.core.Rollover
import com.runway.core.TxnType
import com.runway.core.Wallet
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class SetupMode { ONBOARD, PAYDAY, EDIT }

/** [money] is the bank balance when onboarding and the amount received on payday. */
data class SetupResult(val money: Long, val cash: Long, val plan: PlanInput)

private val longDate = DateTimeFormatter.ofPattern("EEE, d MMMM")

private fun Frequency.label() = when (this) {
    Frequency.DAILY -> "a day"
    Frequency.WEEKLY -> "a week"
    Frequency.MONTHLY -> "a month"
    Frequency.GOAL -> "by a date"
}

/** First setup, the payday ritual and plan editing share the same questions. */
@Composable
fun SetupScreen(state: AppState, mode: SetupMode, onDone: (SetupResult) -> Unit, onBack: (() -> Unit)?) {
    val config = state.config
    var moneyText by rememberSaveable { mutableStateOf("") }
    var cashText by rememberSaveable { mutableStateOf("") }
    var paydayDay by rememberSaveable {
        val existing = config?.payday?.takeIf { it.isAfter(state.today) && mode == SetupMode.EDIT }
        mutableStateOf((existing ?: state.today.plusMonths(1)).toEpochDay())
    }
    var essentials by remember { mutableStateOf(state.recurring) }
    var emergencyText by rememberSaveable { mutableStateOf(config?.emergency?.takeIf { it > 0 }?.let(Money::plain).orEmpty()) }
    var rollover by rememberSaveable { mutableStateOf(config?.rollover ?: Rollover.SPREAD) }
    var goalName by rememberSaveable { mutableStateOf(config?.goalName.orEmpty()) }
    var goalText by rememberSaveable { mutableStateOf(config?.goalTarget?.takeIf { it > 0 }?.let(Money::plain).orEmpty()) }
    var noPayday by rememberSaveable { mutableStateOf(config?.runwayMode ?: false) }
    var guard by rememberSaveable { mutableStateOf(config?.firstDaysGuard ?: false) }
    var step by rememberSaveable { mutableIntStateOf(0) }

    val payday = LocalDate.ofEpochDay(paydayDay)
    val money = Money.parse(moneyText) ?: 0
    val cash = Money.parse(cashText) ?: 0
    val emergency = Money.parse(emergencyText) ?: 0
    val plan = PlanInput(payday, emergency, rollover, essentials, goalName.trim(), Money.parse(goalText) ?: 0, guard, noPayday)

    val steps = when (mode) {
        SetupMode.ONBOARD -> listOf("welcome", "money", "date", "essentials", "safety")
        SetupMode.PAYDAY -> listOf("money", "date", "essentials", "safety")
        SetupMode.EDIT -> listOf("all")
    }
    val index = step.coerceIn(steps.indices)
    val last = index == steps.lastIndex
    BackHandler(enabled = index > 0) { step-- }

    val title = when (mode) {
        SetupMode.ONBOARD -> "Set up GoPo"
        SetupMode.PAYDAY -> "New money cycle"
        SetupMode.EDIT -> "Your plan"
    }
    val back: (() -> Unit)? = if (index > 0) ({ step-- }) else onBack

    SubScreen(title, back) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            if (steps.size > 1) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    steps.indices.forEach {
                        val fill by animateColorAsState(
                            if (it <= index) pocket.brand else MaterialTheme.colorScheme.surfaceVariant,
                            label = "progress",
                        )
                        Box(Modifier.weight(1f).height(3.dp).background(fill))
                    }
                    Muted("${index + 1} of ${steps.size}", Modifier.padding(start = 4.dp))
                }
            }
            AnimatedContent(
                targetState = index,
                transitionSpec = { Motion.step(forward = targetState > initialState) },
                modifier = Modifier.weight(1f),
                label = "step",
            ) { shownIndex ->
                val current = steps[shownIndex]
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    fun show(name: String) = current == name || current == "all"

                    if (current == "welcome") Welcome()
                    if (current == "money") {
                        if (mode == SetupMode.ONBOARD) {
                            Heading("What do you have right now?", "Count only money you actually hold. Leave out what friends owe you.")
                            AmountField(moneyText, { moneyText = it }, "In your bank")
                            AmountField(cashText, { cashText = it }, "Cash in hand")
                        } else {
                            Heading("How much arrived?", "Leave empty if GoPo already recorded it.")
                            state.monthlyMoney?.let { Muted("Already recorded: ${Money.format(it.amount)}") }
                            AmountField(moneyText, { moneyText = it }, "Money received in bank")
                        }
                    }
                    if (show("date")) {
                        Heading("When does money next arrive?", "Your daily number spreads what you have until then.")
                        if (!noPayday) DateChoice(payday, state.today) { paydayDay = it.toEpochDay() }
                        Panel(onClick = { noPayday = !noPayday }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("No fixed payday", style = MaterialTheme.typography.titleMedium)
                                    Muted("For freelancers. GoPo shows how long your money lasts instead of a daily limit.")
                                }
                                Switch(noPayday, { noPayday = it })
                            }
                        }
                    }
                    if (show("essentials")) {
                        Heading("What must you pay for before then?", "This money is set aside, so you can't spend it by accident.")
                        Essentials(essentials) { essentials = it }
                    }
                    if (show("safety")) {
                        Heading("Keep something for emergencies", "Optional, but it saves you on a bad week.")
                        AmountField(emergencyText, { emergencyText = it }, "Emergency reserve")
                        val used = state.snapshot?.reserveUsed ?: 0
                        if (used > 0 && mode == SetupMode.PAYDAY) {
                            Muted("You used ${Money.format(used)} of your reserve last cycle. Keep the amount above to fill it back up.")
                        } else if (used > 0 && mode == SetupMode.EDIT && emergency != config?.emergency) {
                            Muted("Setting a new amount makes that exactly what your reserve holds from now on.")
                        }
                        if (!noPayday) {
                            SectionTitle("When you spend less than your daily limit")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Chip("Raise later days", rollover == Rollover.SPREAD) { rollover = Rollover.SPREAD }
                                Chip("Save it for a goal", rollover == Rollover.SAVE) { rollover = Rollover.SAVE }
                            }
                        }
                        AnimatedVisibility(rollover == Rollover.SAVE && !noPayday) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                NameField(goalName, { goalName = it }, "Saving for (like: trip home)")
                                AmountField(goalText, { goalText = it }, "Target amount (optional)")
                            }
                        }
                        AnimatedVisibility(rollover == Rollover.SPREAD && !noPayday) {
                            Panel(onClick = { guard = !guard }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Go gently at first", style = MaterialTheme.typography.titleMedium)
                                        Muted("Keeps your daily limit 20% lower for the first ${Ledger.GUARD_DAYS} days, when most overspending happens. The rest is spread over later days.")
                                    }
                                    Switch(guard, { guard = it })
                                }
                            }
                        }
                        if (!noPayday) Preview(state, mode, money, cash, plan)
                    }
                }
            }
            PrimaryButton(
                when {
                    steps[index] == "welcome" -> "Get started"
                    !last -> "Continue"
                    mode == SetupMode.EDIT -> "Save"
                    else -> "Start"
                },
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                enabled = !(mode == SetupMode.ONBOARD && steps[index] == "money" && moneyText.isBlank() && cashText.isBlank()),
            ) {
                if (last) onDone(SetupResult(money, cash, plan)) else step = index + 1
            }
        }
    }
}

@Composable
private fun Welcome() {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("GoPo", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Heading("Know what you can spend today", "Not what's in your bank. What's really free to use.")
        Point(Ic.Today, "One daily number", "Essentials and your reserve are already taken out.")
        Point(Ic.Bolt, "Payments noticed for you", "Turn on tracking and stop typing every spend.")
        Point(Ic.Handshake, "Money you lent", "It stays out of your budget until it comes back.")
        Muted("No account and no internet. Your records stay on this phone.")
    }
}

@Composable
private fun Point(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(
        Modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        IconBadge(icon, MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Muted(body)
        }
    }
}

@Composable
private fun Heading(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DateChoice(payday: LocalDate, today: LocalDate, onChange: (LocalDate) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val days = payday.toEpochDay() - today.toEpochDay()
    Panel {
        MenuRow(Ic.Today, payday.format(longDate), "In $days days. Tap to change") { picking = true }
    }
    if (picking) {
        val dayMillis = 86_400_000L
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = payday.toEpochDay() * dayMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / dayMillis > today.toEpochDay()
                override fun isSelectableYear(year: Int) = year >= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { onChange(LocalDate.ofEpochDay(it / dayMillis)) }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
}

@Composable
private fun Essentials(items: List<Essential>, onChange: (List<Essential>) -> Unit) {
    var adding by remember { mutableStateOf<String?>(null) }
    items.forEach { item ->
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium)
                    Muted("${Money.format(item.amount)} ${item.frequency.label()}")
                }
                IconButton({ onChange(items - item) }) { Icon(Ic.Close, "Remove ${item.name}") }
            }
        }
    }
    SectionTitle("Add an essential")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Food", "Travel", "Rent", "Recharge", "Laundry", "Other").forEach { name ->
            Chip("+ $name", false) { adding = if (name == "Other") "" else name }
        }
    }

    adding?.let { start ->
        var name by remember { mutableStateOf(start) }
        var amountText by remember { mutableStateOf("") }
        var frequency by remember { mutableStateOf(Frequency.MONTHLY) }
        var dayText by remember { mutableStateOf("") }
        val amount = Money.parse(amountText) ?: 0
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text("Essential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(name, { name = it }, "Name")
                    AmountField(amountText, { amountText = it }, "Amount")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Frequency.entries.filter { it != Frequency.GOAL }.forEach { Chip(it.label(), frequency == it) { frequency = it } }
                    }
                    if (frequency == Frequency.MONTHLY) {
                        OutlinedTextField(
                            dayText, { dayText = it.filter(Char::isDigit).take(2) },
                            label = { Text("Due on day of month (optional)") },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                            singleLine = true,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    {
                        val nextId = minOf(0L, items.minOfOrNull { it.id } ?: 0L) - 1
                        onChange(items + Essential(nextId, name.trim(), amount, frequency, dueDay = if (frequency == Frequency.MONTHLY) (dayText.toLongOrNull()?.takeIf { it in 1..31 } ?: 0) else 0))
                        adding = null
                    },
                    enabled = name.isNotBlank() && amount > 0,
                ) { Text("Add") }
            },
            dismissButton = { TextButton({ adding = null }) { Text("Cancel") } },
        )
    }
}

/** The daily number these answers would produce. */
@Composable
private fun Preview(state: AppState, mode: SetupMode, money: Long, cash: Long, input: PlanInput) {
    val config = state.config
    val now = System.currentTimeMillis()
    val extra = when (mode) {
        SetupMode.ONBOARD -> listOf(
            Entry(-1, TxnType.OPENING, money, Wallet.BANK, state.today, now),
            Entry(-2, TxnType.OPENING, cash, Wallet.CASH, state.today, now),
        )
        SetupMode.PAYDAY -> listOf(Entry(Long.MAX_VALUE, TxnType.INCOME, money, Wallet.BANK, state.today, now))
        SetupMode.EDIT -> emptyList()
    }
    val keeping = mode == SetupMode.EDIT && config != null
    val plan = Plan(
        start = if (keeping) config!!.start else state.today,
        nextPayday = input.payday,
        emergency = input.emergency,
        rollover = input.rollover,
        savedCarried = when (mode) {
            SetupMode.ONBOARD -> 0
            SetupMode.PAYDAY -> (state.snapshot?.saved ?: 0) + state.jarUsedFrom(state.today)
            SetupMode.EDIT -> config?.savedCarried ?: 0
        },
        // Switching saving on starts today, not at the beginning of the cycle.
        savingSince = when {
            keeping && config!!.rollover == Rollover.SAVE -> config.toPlan().savingSince
            else -> state.today
        },
        firstDaysGuard = input.firstDaysGuard,
        // A reserve set afresh is whole, so what came out of the old one is not taken off again.
        reserveFromAt = when {
            mode == SetupMode.PAYDAY -> now
            keeping && input.emergency != config!!.emergency -> now
            keeping -> config!!.reserveFromAt
            else -> 0
        },
    )
    val result = Ledger.snapshot(
        state.txns.map { it.toEntry() } + extra,
        (input.essentials + state.funds).map { it.toCommitment() },
        plan,
        state.today,
    )
    Headline(warning = result.safeToSpend < 0) {
        if (result.safeToSpend < 0) {
            Eyebrow("Short by")
            Text(Money.format(-result.safeToSpend), style = MaterialTheme.typography.displayMedium)
            Text(
                "Your essentials and reserve are more than the money you have. Lower one of them, or continue and see it on the home screen.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Eyebrow("Safe to spend a day")
            Text(Money.format(animatedAmount(result.todayAllowance)), style = MaterialTheme.typography.displayLarge)
            Text(
                "${Money.format(result.safeToSpend)} flexible money over ${result.daysLeft} days",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
