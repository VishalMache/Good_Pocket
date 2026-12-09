package com.runway.app.ui

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runway.app.data.KittyGroup
import com.runway.app.data.KittyStore
import com.runway.core.Kitty
import com.runway.core.KittyExpense
import com.runway.core.Money

/** Who paid for what in a shared home or trip, and who should pay whom. */
@Composable
fun KittyScreen(myName: String, go: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { KittyStore(context) }
    var group by remember { mutableStateOf(store.load()) }
    fun update(next: KittyGroup) {
        group = next
        store.save(next)
    }

    var name by rememberSaveable { mutableStateOf("") }
    var what by rememberSaveable { mutableStateOf("") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var payer by rememberSaveable { mutableStateOf("") }
    var leftOut by rememberSaveable { mutableStateOf(listOf<String>()) }
    var removing by remember { mutableStateOf<Int?>(null) }
    var clearing by remember { mutableStateOf(false) }

    val members = group.members
    val paidBy = payer.takeIf { it in members } ?: members.firstOrNull().orEmpty()
    val between = members.filter { it !in leftOut }
    val amount = Money.parse(amountText)?.takeIf { it > 0 }
    val transfers = Kitty.settle(members, group.expenses)
    val newName = name.trim()
    val canAdd = newName.isNotEmpty() && members.none { it.equals(newName, ignoreCase = true) }

    SubScreen("Split", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Muted("Kept on this phone only. It doesn't change your balance or daily number.")
            SoftButton("Split live with friends on their phones") { go("livekitty") }

            Section("Who's in") {
                if (members.isNotEmpty()) Text(members.joinToString(", "), Modifier.padding(vertical = 8.dp))
                NameField(name, { name = it }, if (members.isEmpty()) "Your name" else "Add a person")
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton("Add person") {
                        if (canAdd) {
                            update(group.copy(members = members + newName))
                            name = ""
                        }
                    }
                    if (members.isEmpty() && myName.isNotBlank()) {
                        SoftButton("Add me ($myName)") { update(group.copy(members = listOf(myName.trim()))) }
                    }
                }
            }

            if (members.size >= 2) {
                Section("Add a cost") {
                    NameField(what, { what = it }, "What for")
                    AmountField(amountText, { amountText = it }, "Amount")
                    Muted("Paid by", Modifier.padding(top = 10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        members.forEach { member -> Chip(member, member == paidBy) { payer = member } }
                    }
                    Muted("Split between", Modifier.padding(top = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        members.forEach { member ->
                            Chip(member, member !in leftOut) {
                                leftOut = if (member in leftOut) leftOut - member else leftOut + member
                            }
                        }
                    }
                    PrimaryButton("Add cost", Modifier.padding(vertical = 8.dp), enabled = amount != null && between.isNotEmpty()) {
                        val cost = KittyExpense(what.trim().ifEmpty { "Shared cost" }, amount!!, paidBy, between)
                        update(group.copy(expenses = group.expenses + cost))
                        what = ""
                        amountText = ""
                        leftOut = emptyList()
                    }
                }
            }

            if (group.expenses.isNotEmpty()) {
                Section("To settle up") {
                    if (transfers.isEmpty()) Line("Everyone is even", "")
                    transfers.forEach { Line("${it.from} pays ${it.to}", Money.format(it.amount)) }
                }
                SoftButton("Share summary") {
                    val message = buildString {
                        appendLine("Shared costs: ${Money.format(group.expenses.sumOf { it.amount })}")
                        group.expenses.forEach { appendLine("- ${it.what}: ${Money.format(it.amount)}, paid by ${it.paidBy}") }
                        appendLine()
                        if (transfers.isEmpty()) append("Everyone is even.")
                        else append(transfers.joinToString("\n") { "${it.from} pays ${it.to} ${Money.format(it.amount)}" })
                    }
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                    context.startActivity(Intent.createChooser(send, "Share with"))
                }
                Section("Costs", action = "Clear all", onAction = { clearing = true }) {
                    group.expenses.indices.reversed().forEach { index ->
                        val cost = group.expenses[index]
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Line(cost.what, Money.format(cost.amount))
                            Muted("${cost.paidBy} paid · split between ${cost.between.joinToString(", ")}")
                            TextButton({ removing = index }) { Text("Remove") }
                        }
                    }
                }
            } else if (members.isNotEmpty()) {
                SoftButton("Start over") { clearing = true }
            }
        }
    }

    removing?.let { index ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this cost?") },
            confirmButton = {
                TextButton({
                    update(group.copy(expenses = group.expenses.filterIndexed { i, _ -> i != index }))
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } },
        )
    }

    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear this split?") },
            text = { Text("Removes all its people and costs.") },
            confirmButton = {
                TextButton({
                    update(KittyGroup())
                    leftOut = emptyList()
                    clearing = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton({ clearing = false }) { Text("Cancel") } },
        )
    }
}
