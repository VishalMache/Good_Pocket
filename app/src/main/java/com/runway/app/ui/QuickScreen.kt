package com.runway.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Money
import com.runway.core.QuickEntry
import com.runway.core.QuickItem
import com.runway.core.TxnType
import com.runway.core.Wallet

/** A parsed item matched against the people already known. [problem] says why it can't be saved. */
private data class Ready(val txn: Txn, val newPerson: String?, val title: String, val detail: String, val problem: String?)

private fun ready(item: QuickItem, state: AppState): Ready {
    val person = item.person?.let { name -> state.people.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    val name = person?.name ?: item.person
    var type = item.type
    var note = item.note
    // "Got 500 from Dad" is income unless Dad owes you.
    if (type == TxnType.REPAYMENT && (person == null || person.id !in state.owed)) {
        type = TxnType.INCOME
        note = "From $name"
    }
    val problem = if (type == TxnType.PAYBACK && (person == null || person.id !in state.debts)) {
        "You don't owe $name anything, so this can't be a payback."
    } else null
    val aboutPerson = type == TxnType.LEND || type == TxnType.BORROW || type == TxnType.REPAYMENT || type == TxnType.PAYBACK
    val title = when (type) {
        TxnType.EXPENSE -> note.ifBlank { item.category ?: "Spent" }
        TxnType.INCOME -> note.ifBlank { "Money received" }
        TxnType.TRANSFER -> if (item.wallet == Wallet.BANK) "Bank to cash" else "Cash to bank"
        TxnType.LEND -> "Lent to $name"
        TxnType.REPAYMENT -> "$name paid back"
        TxnType.BORROW -> "Borrowed from $name"
        TxnType.PAYBACK -> "Paid back $name"
        else -> "Entry"
    }
    val detail = listOfNotNull(
        item.category.takeIf { type == TxnType.EXPENSE },
        walletName(item.wallet).takeIf { type != TxnType.TRANSFER },
        "New person".takeIf { aboutPerson && person == null && problem == null },
    ).joinToString(" · ")
    val txn = Txn(
        type = type,
        amount = item.amount,
        wallet = item.wallet,
        category = when (type) {
            TxnType.EXPENSE -> item.category
            TxnType.INCOME -> "Income"
            else -> null
        },
        note = note,
        personId = person?.id.takeIf { aboutPerson },
    )
    return Ready(txn, item.person.takeIf { aboutPerson && person == null }, title, detail, problem)
}

/** Type or say entries in your own words, check them, then save them together. */
@Composable
fun QuickScreen(state: AppState, onSave: (List<Pair<Txn, String?>>) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    val entries = QuickEntry.parse(text).map { ready(it, state) }
    val savable = entries.filter { it.problem == null }

    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!heard.isNullOrBlank()) text = if (text.isBlank()) heard else "$text\n$heard"
        }
    }
    fun speak() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say something like: 40 chai")
        try {
            listen.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "This phone has no voice typing app. Use the keyboard's mic instead.", Toast.LENGTH_LONG).show()
        }
    }

    SubScreen("Quick entry", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 500) text = it },
                    label = { Text("What happened?") },
                    placeholder = { Text("40 chai, 60 auto cash") },
                    shape = MaterialTheme.shapes.medium,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Speak", Modifier.weight(1f)) { speak() }
                    SoftButton("Clear", Modifier.weight(1f)) { text = "" }
                }
                if (entries.isEmpty()) {
                    Section("Try") {
                        listOf("40 chai", "250 groceries cash", "lent 500 to Rahul", "got 300 from Rahul", "withdrew 1000")
                            .forEach { example -> Line(example, "") }
                    }
                } else {
                    Section("Check before saving") {
                        entries.forEachIndexed { index, entry ->
                            if (index > 0) InsetDivider()
                            Column(Modifier.padding(vertical = 8.dp)) {
                                Line(entry.title, Money.format(entry.txn.amount), strong = true)
                                if (entry.detail.isNotEmpty()) Muted(entry.detail)
                                entry.problem?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    Muted("Only the lines listed here are saved. Each needs an amount, and a name for lending or borrowing.")
                }
            }
            PrimaryButton(
                when (savable.size) {
                    0, 1 -> "Save entry"
                    else -> "Save ${savable.size} entries"
                },
                Modifier.padding(horizontal = Margin, vertical = 12.dp),
                // Blocked while any line shows a problem.
                enabled = savable.isNotEmpty() && savable.size == entries.size,
            ) { onSave(savable.map { it.txn to it.newPerson }) }
        }
    }
}
