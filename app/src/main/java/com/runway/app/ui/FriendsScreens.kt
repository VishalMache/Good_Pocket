package com.runway.app.ui

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import com.runway.core.Lending
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Config
import com.runway.app.data.Person
import com.runway.app.share.Reminder
import com.runway.core.Money
import com.runway.core.TxnType
import java.time.LocalDate

private const val DAY_MILLIS = 86_400_000L

private fun dueText(state: AppState, personId: Long, debt: Boolean = false): Pair<String, Boolean> {
    val owedTo = if (debt) state.debts else state.owed
    if (personId !in owedTo) return "Settled" to false
    val due = (if (debt) state.debtDueDate(personId) else state.dueDate(personId)) ?: return "No date set" to false
    val late = due.isBefore(state.today)
    return (if (late) "Was due " else "Due ") + dayInSentence(due, state.today) to late
}

@Composable
fun FriendsScreen(state: AppState, go: (String) -> Unit, modifier: Modifier = Modifier) {
    // Whoever is most overdue comes first.
    val owing = state.people.filter { it.id in state.owed }
        .sortedBy { state.dueDate(it.id)?.toEpochDay() ?: Long.MAX_VALUE }
    val iOwe = state.people.filter { it.id in state.debts }
        .sortedBy { state.debtDueDate(it.id)?.toEpochDay() ?: Long.MAX_VALUE }
    val settled = state.people.filter { it.id !in state.owed && it.id !in state.debts }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Margin, end = Margin, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") {
            TabHeader("People", "Money lent and borrowed") {
                ToolButton(Ic.Settings, "Settings") { go("settings") }
            }
        }
        item(key = "total") {
            // Lead with what you owe when nobody owes you, so the big number is never a pointless zero.
            val debtOnly = state.owed.isEmpty() && state.debts.isNotEmpty()
            Headline {
                Eyebrow(if (debtOnly) "You owe" else "Friends owe you")
                Text(
                    Money.format(animatedAmount(if (debtOnly) state.debts.values.sum() else state.owed.values.sum())),
                    style = MaterialTheme.typography.displayLarge,
                )
                Text(
                    if (debtOnly) "Kept aside once it's due before your next payday."
                    else "Not counted as spendable until it comes back.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!debtOnly && state.debts.isNotEmpty()) {
                    Fact("You also owe ${Money.format(state.debts.values.sum())}", modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        item(key = "lend-borrow") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("Lend money", Modifier.weight(1f)) { go("add?type=LEND") }
                SoftButton("Borrow money", Modifier.weight(1f).height(52.dp)) { go("add?type=BORROW") }
            }
        }
        item(key = "kitty") { Panel { MenuRow(Ic.Group, "Split bills", "Groups for your flat, trips and dinners. Settle with UPI") { go("split") } } }
        if (state.people.isEmpty()) item(key = "empty") {
            EmptyState(Ic.Group, "Nothing lent or borrowed", "Tap Lend money and it shows up here until it's repaid.")
        }
        if (owing.isNotEmpty()) item(key = "owing-title") { SectionTitle("Waiting for") }
        items(owing, key = { "owed-${it.id}" }) { PersonRow(state, it, false, Modifier.animateItem()) { go("friend/${it.id}") } }
        if (iOwe.isNotEmpty()) item(key = "debt-title") { SectionTitle("You owe") }
        items(iOwe, key = { "debt-${it.id}" }) { PersonRow(state, it, true, Modifier.animateItem()) { go("friend/${it.id}") } }
        if (settled.isNotEmpty()) item(key = "settled-title") { SectionTitle("Settled") }
        items(settled, key = { "settled-${it.id}" }) { PersonRow(state, it, false, Modifier.animateItem()) { go("friend/${it.id}") } }
    }
}

@Composable
private fun PersonRow(state: AppState, person: Person, debt: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val (text, late) = dueText(state, person.id, debt)
    Panel(modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(person.name)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(person.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val amount = if (debt) state.debts[person.id] else state.owed[person.id]
            amount?.let {
                Text(Money.format(it), style = MaterialTheme.typography.titleLarge, color = if (debt) pocket.negative else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
fun FriendScreen(
    state: AppState,
    personId: Long,
    go: (String) -> Unit,
    onSaveIdentity: (name: String, upi: String) -> Unit,
    onRename: (Person, String) -> Unit,
    onDueDate: (TxnType, LocalDate?) -> Unit,
    onBack: () -> Unit,
) {
    val person = state.people.firstOrNull { it.id == personId } ?: return
    val owed = state.owed[personId]
    val owing = state.debts[personId]
    var identity by remember { mutableStateOf(false) }
    var remind by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<TxnType?>(null) }
    val (due, late) = dueText(state, personId)
    val (debtDue, debtLate) = dueText(state, personId, debt = true)

    SubScreen(
        person.name,
        onBack,
        actions = { ToolButton(Ic.Edit, "Rename") { renaming = true } },
    ) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (owed != null || owing == null) item(key = "balance") {
                Headline(warning = owed != null && late) {
                    Eyebrow(if (owed == null) "All settled" else "${person.name} owes you")
                    Text(Money.format(animatedAmount(owed ?: 0)), style = MaterialTheme.typography.displayLarge)
                    if (owed != null) Fact(due, Ic.CalendarMonth, Modifier.padding(top = 8.dp))
                }
            }
            if (owing != null) item(key = "debt") {
                Headline(warning = debtLate) {
                    Eyebrow("You owe ${person.name}")
                    Text(Money.format(animatedAmount(owing)), style = MaterialTheme.typography.displayLarge)
                    Fact(debtDue, Ic.CalendarMonth, Modifier.padding(top = 8.dp))
                }
            }
            if (owed != null) item(key = "settle") {
                Tiles {
                    ActionTile(Ic.Undo, "Got money back", it) { go("add?type=REPAYMENT&personId=$personId") }
                    ActionTile(Ic.NotificationsActive, "Send reminder", it) {
                        if (state.config?.myUpiId.isNullOrBlank()) identity = true else remind = true
                    }
                    ActionTile(Ic.VolunteerActivism, "Lend more", it) { go("add?type=LEND&personId=$personId") }
                    ActionTile(Ic.CalendarMonth, "Change date", it) { picking = TxnType.LEND }
                }
            }
            if (owing != null) item(key = "payback") {
                Tiles {
                    ActionTile(Ic.Redo, "Pay back", it) { go("add?type=PAYBACK&personId=$personId") }
                    ActionTile(Ic.Handshake, "Borrow more", it) { go("add?type=BORROW&personId=$personId") }
                    ActionTile(Ic.CalendarMonth, "Change date", it) { picking = TxnType.BORROW }
                }
            }
            if (owed == null && owing == null) item(key = "lend") {
                Tiles {
                    ActionTile(Ic.VolunteerActivism, "Lend money", it) { go("add?type=LEND&personId=$personId") }
                    ActionTile(Ic.Handshake, "Borrow money", it) { go("add?type=BORROW&personId=$personId") }
                }
            }
            Lending.history(state.txns.map { it.toEntry() }, personId)?.let { habit ->
                item(key = "habit") {
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconBadge(Ic.WorkspacePremium)
                            Column {
                                Text(
                                    when (habit.averageDays) {
                                        0 -> "Usually pays back the same day"
                                        1 -> "Usually pays back in about a day"
                                        else -> "Usually pays back in about ${habit.averageDays} days"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Muted(if (habit.loans == 1) "Based on their last repaid loan." else "Based on their last ${habit.loans} repaid loans.")
                            }
                        }
                    }
                }
            }
            val history = state.txns.filter { it.personId == personId }
            item(key = "history") {
                Section("History") {
                    history.forEachIndexed { index, txn ->
                        if (index > 0) InsetDivider(48.dp)
                        TxnRow(txn, state) { go("add?txnId=${txn.id}") }
                    }
                    if (history.isEmpty()) Muted("Nothing yet.", Modifier.padding(vertical = 12.dp))
                }
            }
        }
    }

    if (identity) {
        IdentityDialog(state.config, onDismiss = { identity = false }) { name, upi ->
            onSaveIdentity(name, upi)
            identity = false
            remind = true
        }
    }
    val config = state.config
    if (remind && owed != null && config != null && config.myUpiId.isNotBlank()) {
        ReminderSheet(person.name, owed, config.myName, config.myUpiId, { identity = true; remind = false }) { remind = false }
    }
    if (renaming) {
        var name by rememberSaveable { mutableStateOf(person.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename") },
            text = { NameField(name, { name = it }, "Name") },
            confirmButton = {
                val taken = state.people.any { it.id != person.id && it.name.equals(name.trim(), ignoreCase = true) }
                TextButton({ onRename(person, name); renaming = false }, enabled = name.isNotBlank() && !taken) { Text("Save") }
            },
            dismissButton = { TextButton({ renaming = false }) { Text("Cancel") } },
        )
    }
    picking?.let { kind ->
        val current = if (kind == TxnType.BORROW) state.debtDueDate(personId) else state.dueDate(personId)
        val picker = rememberDatePickerState(initialSelectedDateMillis = current?.toEpochDay()?.times(DAY_MILLIS))
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { onDueDate(kind, LocalDate.ofEpochDay(it / DAY_MILLIS)) }
                    picking = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ onDueDate(kind, null); picking = null }) { Text("No date") } },
        ) { DatePicker(picker) }
    }
}

/** Equal-height action tiles in one row. */
@Composable
private fun Tiles(content: @Composable RowScope.(Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().group().padding(4.dp).height(IntrinsicSize.Max)) { content(Modifier.weight(1f).fillMaxHeight()) }
}

@Composable
private fun ReminderSheet(
    friend: String,
    amount: Long,
    myName: String,
    upiId: String,
    onEditDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val card = remember(amount, myName, upiId) { Reminder.card(amount, myName, upiId) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Reminder for $friend", style = MaterialTheme.typography.titleLarge)
            Image(
                card.asImageBitmap(),
                "Payment QR code for ${Money.format(amount)}",
                Modifier.heightIn(max = 320.dp).clip(MaterialTheme.shapes.large),
            )
            Muted("Sent as a picture with a message. Your friend can scan it or use your UPI ID.")
            PrimaryButton("Send on WhatsApp") { Reminder.send(context, friend, amount, upiId, card, whatsApp = true); onDismiss() }
            SoftButton("Share another way") { Reminder.send(context, friend, amount, upiId, card, whatsApp = false); onDismiss() }
            TextButton(onEditDetails, Modifier.padding(bottom = 8.dp)) { Text("Change my UPI ID") }
        }
    }
}

@Composable
fun IdentityDialog(config: Config?, onDismiss: () -> Unit, onSave: (name: String, upi: String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(config?.myName.orEmpty()) }
    var upi by rememberSaveable { mutableStateOf(config?.myUpiId.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your payment details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Added to reminders so friends can pay you.")
                NameField(name, { name = it }, "Your name")
                NameField(upi, { upi = it.trim() }, "Your UPI ID, like name@bank")
            }
        },
        confirmButton = { TextButton({ onSave(name.trim(), upi) }, enabled = '@' in upi) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
