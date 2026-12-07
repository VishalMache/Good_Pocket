package com.runway.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Entry
import com.runway.core.Ledger
import com.runway.core.Lending
import com.runway.core.Money
import com.runway.core.TxnType
import com.runway.core.Wallet
import kotlin.math.abs

private val entryTypes = listOf(
    TxnType.EXPENSE to "Spent",
    TxnType.INCOME to "Received",
    TxnType.LEND to "Lent",
    TxnType.REPAYMENT to "Got back",
    TxnType.BORROW to "Borrowed",
    TxnType.PAYBACK to "Paid back",
    TxnType.TRANSFER to "Moved",
)

/** Types that are about one particular person. */
private val withPerson = setOf(TxnType.LEND, TxnType.REPAYMENT, TxnType.BORROW, TxnType.PAYBACK)

/** Adds a new transaction, or edits and confirms [existing]. */
@Composable
fun EntryScreen(
    state: AppState,
    existing: Txn?,
    startType: TxnType,
    startPerson: Long?,
    startAmount: Long = 0,
    startNote: String = "",
    startEssential: Long = 0,
    startCategory: String? = null,
    onSave: (Txn, newPerson: String?) -> Unit,
    onDelete: (Txn) -> Unit,
    onBack: () -> Unit,
) {
    var type by rememberSaveable { mutableStateOf(existing?.type ?: startType) }
    var amountText by rememberSaveable {
        mutableStateOf(
            existing?.let { Money.plain(abs(it.amount)) }
                // Coming from a friend's "Got back": fill in what they owe.
                ?: startPerson?.takeIf { startType == TxnType.REPAYMENT }?.let { state.owed[it] }?.let(Money::plain)
                ?: startPerson?.takeIf { startType == TxnType.PAYBACK }?.let { state.debts[it] }?.let(Money::plain)
                ?: startAmount.takeIf { it > 0 }?.let(Money::plain)
                ?: "",
        )
    }
    var wallet by rememberSaveable { mutableStateOf(existing?.wallet ?: Wallet.BANK) }
    var category by rememberSaveable { mutableStateOf(existing?.category?.takeIf { name -> categories.any { it.first == name } } ?: startCategory) }
    var essential by rememberSaveable { mutableLongStateOf(existing?.commitmentId ?: startEssential) }
    var person by rememberSaveable { mutableLongStateOf(existing?.personId ?: startPerson ?: 0L) }
    var newName by rememberSaveable { mutableStateOf("") }
    var dueDay by rememberSaveable { mutableStateOf(existing?.dueDay) }
    var note by rememberSaveable { mutableStateOf(existing?.note ?: startNote) }
    // A payment that already has its amount does not need the number pad in the way.
    var keypad by rememberSaveable { mutableStateOf(existing == null && amountText.isEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    // Starting balances and corrections can be deleted but not turned into something else.
    val fixed = existing?.type == TxnType.OPENING || existing?.type == TxnType.ADJUSTMENT
    val amount = Money.parse(amountText) ?: 0
    val personOk = when (type) {
        TxnType.LEND, TxnType.BORROW -> person > 0 || newName.isNotBlank()
        TxnType.REPAYMENT, TxnType.PAYBACK -> person > 0
        else -> true
    }

    fun save() {
        val needsPerson = type in withPerson
        val base = existing ?: Txn(type = type, amount = amount)
        onSave(
            base.copy(
                type = type,
                amount = amount,
                wallet = wallet,
                category = when (type) {
                    TxnType.EXPENSE -> category ?: "Other"
                    TxnType.INCOME -> "Income"
                    else -> null
                },
                commitmentId = essential.takeIf { type == TxnType.EXPENSE && it > 0 },
                personId = person.takeIf { needsPerson && it > 0 },
                note = note.trim(),
                dueDay = dueDay.takeIf { type == TxnType.LEND || type == TxnType.BORROW },
            ),
            newName.takeIf { (type == TxnType.LEND || type == TxnType.BORROW) && person == 0L },
        )
    }

    val title = when {
        existing == null -> "Add"
        existing.needsReview -> "What was this?"
        else -> "Edit"
    }
    SubScreen(
        title,
        onBack,
        actions = {
            if (existing != null) IconButton({ confirmDelete = true }) { Icon(Icons.Rounded.DeleteOutline, "Delete") }
        },
    ) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            if (!fixed) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    entryTypes.forEach { (value, label) ->
                        Chip(label, type == value) {
                            type = value
                            if (value !in withPerson) person = 0
                        }
                    }
                }
            }

            Text(
                "₹" + amountText.ifEmpty { "0" },
                Modifier.fillMaxWidth()
                    .clickable(enabled = !fixed) { focus.clearFocus(); keypad = !keypad }
                    .padding(vertical = 8.dp),
                style = MaterialTheme.typography.displayLarge,
                color = if (amountText.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            if (!fixed) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    Wallet.entries.forEach {
                        val label = when {
                            type != TxnType.TRANSFER -> walletName(it)
                            it == Wallet.BANK -> "Bank → Cash"
                            else -> "Cash → Bank"
                        }
                        Chip(label, wallet == it) { wallet = it }
                    }
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (type == TxnType.LEND && existing == null && amount > 0) {
                    // A typed name that matches someone already listed gets the same history.
                    val friend = person.takeIf { it > 0 }
                        ?: state.people.firstOrNull { it.name.equals(newName.trim(), ignoreCase = true) }?.id
                        ?: 0L
                    LendImpact(state, amount, wallet, friend)
                }
                if (type == TxnType.BORROW && existing == null) {
                    Panel(Modifier.padding(top = 8.dp)) {
                        Text("Borrowed money is kept aside, so your daily limit doesn't go up until you've paid it back.")
                    }
                }
                existing?.merchantName?.let { Muted("Noticed automatically: $it", Modifier.fillMaxWidth()) }

                if (existing != null && existing.needsReview && type == TxnType.INCOME) {
                    state.repaymentCandidates(existing).firstOrNull()?.let { match ->
                        Nudge(
                            "Is this ${match.name} paying you back?",
                            "They owe you ${Money.format(state.owed[match.id] ?: 0)}. A repayment is not new income.",
                            "Yes, it's a repayment",
                        ) {
                            type = TxnType.REPAYMENT
                            person = match.id
                        }
                    }
                }

                when (type) {
                    TxnType.EXPENSE -> {
                        CategoryGrid(category) { category = it; keypad = keypad && amount == 0L }
                        if (state.essentials.isNotEmpty()) {
                            SectionTitle("Paid from an essential? (optional)")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.essentials.forEach {
                                    Chip(it.name, essential == it.id) { essential = if (essential == it.id) 0 else it.id }
                                }
                            }
                        }
                    }
                    TxnType.LEND -> {
                        SectionTitle("Who to?")
                        if (state.people.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.people.forEach { Chip(it.name, person == it.id) { person = it.id; newName = "" } }
                            }
                        }
                        NameField(newName, { newName = it; person = 0 }, "New name")
                        SectionTitle("Expected back")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3L to "In 3 days", 7L to "In a week", 14L to "In 2 weeks", 30L to "In a month").forEach { (days, label) ->
                                val day = state.today.toEpochDay() + days
                                Chip(label, dueDay == day) { dueDay = if (dueDay == day) null else day }
                            }
                        }
                    }
                    TxnType.REPAYMENT -> {
                        SectionTitle("From whom?")
                        val owing = state.people.filter { it.id in state.owed || it.id == person }
                        if (owing.isEmpty()) Muted("Nobody owes you money right now.")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            owing.forEach {
                                Chip("${it.name} · ${Money.format(state.owed[it.id] ?: 0)}", person == it.id) {
                                    person = it.id
                                    if (amount == 0L) amountText = state.owed[it.id]?.let(Money::plain).orEmpty()
                                }
                            }
                        }
                    }
                    TxnType.BORROW -> {
                        SectionTitle("From whom?")
                        if (state.people.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.people.forEach { Chip(it.name, person == it.id) { person = it.id; newName = "" } }
                            }
                        }
                        NameField(newName, { newName = it; person = 0 }, "New name")
                        SectionTitle("Pay back by")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3L to "In 3 days", 7L to "In a week", 14L to "In 2 weeks", 30L to "In a month").forEach { (days, label) ->
                                val day = state.today.toEpochDay() + days
                                Chip(label, dueDay == day) { dueDay = if (dueDay == day) null else day }
                            }
                        }
                    }
                    TxnType.PAYBACK -> {
                        SectionTitle("To whom?")
                        val owing = state.people.filter { it.id in state.debts || it.id == person }
                        if (owing.isEmpty()) Muted("You don't owe anyone right now.")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            owing.forEach {
                                Chip("${it.name} · ${Money.format(state.debts[it.id] ?: 0)}", person == it.id) {
                                    person = it.id
                                    if (amount == 0L) amountText = state.debts[it.id]?.let(Money::plain).orEmpty()
                                }
                            }
                        }
                    }
                    TxnType.TRANSFER -> Muted("Moving money between bank and cash is not spending.")
                    else -> {}
                }

                if (!fixed) NameField(note, { note = it }, "Note (optional)", Modifier.padding(bottom = 8.dp))
            }

            if (!fixed) {
                AnimatedVisibility(
                    visible = keypad && !WindowInsets.isImeVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) { Keypad(amountText) { amountText = it } }
                PrimaryButton(
                    if (existing?.needsReview == true) "Confirm" else "Save",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    enabled = amount > 0 && personOk,
                    onClick = ::save,
                )
            }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this entry?") },
            text = { Text("Your balances will change as if it never happened.") },
            confirmButton = {
                TextButton({ confirmDelete = false; onDelete(existing) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Keep") } },
        )
    }
}

@Composable
fun CategoryGrid(selected: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Column(modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        categories.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, icon) ->
                    val chosen = name == selected
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                            .background(
                                if (chosen) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            .clickable { onSelect(name) }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(icon, null, tint = if (chosen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary)
                        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Shows what lending this amount does to the daily limit, and how this person has repaid before. */
@Composable
private fun LendImpact(state: AppState, amount: Long, wallet: Wallet, person: Long) {
    val config = state.config ?: return
    val before = state.snapshot ?: return
    val entries = state.txns.map { it.toEntry() }
    val loan = Entry(Long.MAX_VALUE, TxnType.LEND, amount, wallet, state.today, System.currentTimeMillis(), -1)
    val after = Ledger.snapshot(
        entries + loan,
        state.essentials.map { it.toCommitment() },
        config.toPlan(),
        state.today,
    )
    val history = if (person > 0) Lending.history(entries, person) else null
    val name = state.people.firstOrNull { it.id == person }?.name
    Panel(Modifier.padding(top = 8.dp)) {
        val runway = state.runway
        Text(
            if (runway != null && runway.perDay > 0) {
                val until = state.today.plusDays((runway.available - amount).coerceAtLeast(0) / runway.perDay)
                "Until it's back, your money lasts until ${dayInSentence(until, state.today)}."
            } else if (after.safeToSpend < 0) "This would eat into your essentials or emergency reserve."
            else "Your daily limit goes from ${Money.format(before.todayAllowance)} to " +
                "${Money.format(after.todayAllowance)} until it's back.",
        )
        if (name != null) {
            val owes = state.owed[person]
            val line = when {
                owes != null -> "$name already owes you ${Money.format(owes)}."
                history != null -> {
                    val loans = if (history.loans == 1) "their last loan" else "their last ${history.loans} loans"
                    val days = when (history.averageDays) {
                        0 -> "the same day"
                        1 -> "after about 1 day"
                        else -> "after about ${history.averageDays} days"
                    }
                    "$name paid back $loans $days."
                }
                else -> "$name hasn't paid back a loan with Tuckday yet."
            }
            Muted(line, Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun Keypad(value: String, onChange: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    fun press(key: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val next = when {
            key == "⌫" -> value.dropLast(1)
            key == "." -> if ('.' in value) value else value.ifEmpty { "0" } + "."
            value.substringAfter('.', "").length >= 2 -> value
            value == "0" -> key
            value.substringBefore('.').length >= 8 && '.' !in value -> value
            else -> value + key
        }
        onChange(next)
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        listOf("123", "456", "789", ".0⌫").forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { char ->
                    val key = char.toString()
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(MaterialTheme.shapes.medium).clickable { press(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (key == "⌫") Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete digit")
                        else Text(key, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
    }
}
