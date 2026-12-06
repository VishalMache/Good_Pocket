package com.runway.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Money
import com.runway.core.TxnType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val time = DateTimeFormatter.ofPattern("h:mm a")

/** Captured payments one at a time. Answering one brings up the next. */
@Composable
fun ReviewScreen(
    state: AppState,
    go: (String) -> Unit,
    onSave: (Txn) -> Unit,
    onDelete: (Txn) -> Unit,
    onBack: () -> Unit,
) {
    var skipped by remember { mutableStateOf(emptySet<Long>()) }
    val queue = state.review.filter { it.id !in skipped }

    SubScreen(if (queue.isEmpty()) "Review" else "Review · ${queue.size} left", onBack) { modifier ->
        AnimatedContent(
            targetState = queue.firstOrNull(),
            transitionSpec = { Motion.step(forward = true) },
            contentKey = { it?.id },
            modifier = modifier.fillMaxSize(),
            label = "review",
        ) { txn ->
            if (txn == null) {
                Column(
                    Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    EmptyState(Icons.Rounded.CheckCircle, "All caught up", "Nothing left to confirm.")
                    PrimaryButton("Done", onClick = onBack)
                }
            } else {
                ReviewCard(state, txn, go, onSave, onDelete) { skipped = skipped + txn.id }
            }
        }
    }
}

@Composable
private fun ReviewCard(
    state: AppState,
    txn: Txn,
    go: (String) -> Unit,
    onSave: (Txn) -> Unit,
    onDelete: (Txn) -> Unit,
    onSkip: () -> Unit,
) {
    var essential by remember(txn.id) { mutableLongStateOf(0L) }
    var confirmDelete by remember(txn.id) { mutableStateOf(false) }
    val spent = txn.type == TxnType.EXPENSE
    val at = Instant.ofEpochMilli(txn.at).atZone(ZoneId.systemDefault()).format(time)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Panel {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Muted(if (spent) "You paid" else "You received")
                Text(Money.format(txn.amount), style = MaterialTheme.typography.displayLarge)
                Text(
                    txn.merchantName ?: if (spent) "Unknown payee" else "Unknown sender",
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Muted("${dayLabel(txn.date, state.today)} at $at")
            }
        }

        if (spent) {
            if (state.essentials.isNotEmpty()) {
                SectionTitle("From money kept for an essential? Pick it first")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.essentials.forEach {
                        Chip(it.name, essential == it.id) { essential = if (essential == it.id) 0 else it.id }
                    }
                }
            }
            SectionTitle("What was it for? One tap saves it")
            CategoryGrid(null) { onSave(txn.copy(category = it, commitmentId = essential.takeIf { id -> id > 0 })) }
            FilledTonalButton({ go("add?txnId=${txn.id}") }, Modifier.fillMaxWidth()) { Text("It was lending, or something else") }
        } else {
            val arrived = state.config?.let { state.isMonthlyMoney(txn, it) } == true
            state.repaymentCandidates(txn).forEach { person ->
                PrimaryButton("${person.name} paid me back") {
                    onSave(txn.copy(type = TxnType.REPAYMENT, personId = person.id, category = null))
                }
            }
            if (arrived) {
                PrimaryButton("It's my monthly money") {
                    onSave(txn.copy(category = "Income"))
                    go("setup?mode=PAYDAY")
                }
            }
            FilledTonalButton({ onSave(txn.copy(category = "Income")) }, Modifier.fillMaxWidth()) { Text("It's new money") }
            FilledTonalButton({ go("add?txnId=${txn.id}") }, Modifier.fillMaxWidth()) { Text("Something else") }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ confirmDelete = true }) { Text("Not a real payment", color = MaterialTheme.colorScheme.error) }
            TextButton(onSkip) { Text("Skip for now") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remove this?") },
            text = { Text("Use this when Tuckday read a message that wasn't a payment.") },
            confirmButton = { TextButton({ confirmDelete = false; onDelete(txn) }) { Text("Remove") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Keep") } },
        )
    }
}
