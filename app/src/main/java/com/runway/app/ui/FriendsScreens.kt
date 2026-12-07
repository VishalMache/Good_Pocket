package com.runway.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.FilledTonalButton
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "total") {
            Panel {
                Muted("Friends owe you")
                Text(Money.format(animatedAmount(state.owed.values.sum())), style = MaterialTheme.typography.displaySmall)
                Muted("Not counted as spendable until it comes back.")
                if (state.debts.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Muted("You owe")
                    Text(Money.format(animatedAmount(state.debts.values.sum())), style = MaterialTheme.typography.headlineMedium)
                    Muted("Kept aside from your daily limit once it falls due before your next payday.")
                }
            }
        }
        item(key = "borrowed") {
            OutlinedButton({ go("add?type=BORROW") }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                Text("I borrowed money")
            }
        }
        if (state.people.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Rounded.Group, "Nothing lent or borrowed", "Tap Lend money and it shows up here until it's repaid.")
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
    Panel(modifier, onClick = onClick, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Initial(person.name)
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
            amount?.let { Text(Money.format(it), style = MaterialTheme.typography.titleLarge) }
        }
    }
}

@Composable
private fun Initial(name: String) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) { Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium) }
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
        actions = { IconButton({ renaming = true }) { Icon(Icons.Rounded.Edit, "Rename") } },
    ) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (owed != null || owing == null) item(key = "balance") {
                Panel {
                    Muted(if (owed == null) "All settled" else "Owes you")
                    Text(Money.format(animatedAmount(owed ?: 0)), style = MaterialTheme.typography.displayLarge)
                    if (owed != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                due,
                                Modifier.weight(1f),
                                color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton({ picking = TxnType.LEND }) { Text("Change date") }
                        }
                    }
                }
            }
            if (owing != null) item(key = "debt") {
                Panel {
                    Muted("You owe")
                    Text(Money.format(animatedAmount(owing)), style = MaterialTheme.typography.displayLarge)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            debtDue,
                            Modifier.weight(1f),
                            color = if (debtLate) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton({ picking = TxnType.BORROW }) { Text("Change date") }
                    }
                }
            }
            if (owed != null) item(key = "settle") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Got money back") { go("add?type=REPAYMENT&personId=$personId") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            { if (state.config?.myUpiId.isNullOrBlank()) identity = true else remind = true },
                            Modifier.weight(1f),
                        ) { Text("Send reminder") }
                        FilledTonalButton({ go("add?type=LEND&personId=$personId") }, Modifier.weight(1f)) { Text("Lend more") }
                    }
                }
            }
            if (owing != null) item(key = "payback") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (owed == null) PrimaryButton("I paid back") { go("add?type=PAYBACK&personId=$personId") }
                    else FilledTonalButton({ go("add?type=PAYBACK&personId=$personId") }, Modifier.fillMaxWidth()) { Text("I paid back") }
                    FilledTonalButton({ go("add?type=BORROW&personId=$personId") }, Modifier.fillMaxWidth()) { Text("Borrow more") }
                }
            }
            if (owed == null && owing == null) item(key = "lend") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Lend money") { go("add?type=LEND&personId=$personId") }
                    FilledTonalButton({ go("add?type=BORROW&personId=$personId") }, Modifier.fillMaxWidth()) { Text("Borrow money") }
                }
            }
            item(key = "history-title") { SectionTitle("History") }
            items(state.txns.filter { it.personId == personId }, key = { it.id }) { txn ->
                Panel(padding = PaddingValues(0.dp)) { TxnRow(txn, state) { go("add?txnId=${txn.id}") } }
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
            Button(
                { Reminder.send(context, friend, amount, upiId, card, whatsApp = true); onDismiss() },
                Modifier.fillMaxWidth(),
            ) { Text("Send on WhatsApp") }
            FilledTonalButton(
                { Reminder.send(context, friend, amount, upiId, card, whatsApp = false); onDismiss() },
                Modifier.fillMaxWidth(),
            ) { Text("Share another way") }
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
