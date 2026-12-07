package com.runway.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Money
import com.runway.core.TxnType

private enum class Filter(val label: String, val matches: (Txn) -> Boolean) {
    ALL("All", { true }),
    REVIEW("To confirm", { it.needsReview }),
    SPENT("Spent", { it.type == TxnType.EXPENSE }),
    RECEIVED("Received", { it.type == TxnType.INCOME }),
    FRIENDS(
        "Friends",
        { it.type == TxnType.LEND || it.type == TxnType.REPAYMENT || it.type == TxnType.BORROW || it.type == TxnType.PAYBACK },
    ),
}

@Composable
fun ActivityScreen(state: AppState, go: (String) -> Unit, modifier: Modifier = Modifier) {
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    val shown = state.txns.filter(filter.matches)

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
        item(key = "filters") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Filter.entries.forEach { Chip(it.label, filter == it) { filter = it } }
            }
        }
        if (shown.isEmpty()) item(key = "empty") {
            EmptyState(Icons.Rounded.ReceiptLong, "Nothing here yet", "Spends you add or Tuckday notices show up here.")
        }
        shown.groupBy { it.date }.forEach { (date, txns) ->
            item(key = "day-$date") {
                val spent = txns.filter { it.type == TxnType.EXPENSE }.sumOf { it.amount }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).animateItem()) {
                    SectionTitle(dayLabel(date, state.today), Modifier.weight(1f))
                    if (spent > 0) SectionTitle("Spent ${Money.format(spent)}")
                }
            }
            items(txns, key = { it.id }) { txn ->
                Panel(Modifier.padding(vertical = 3.dp).animateItem(), padding = PaddingValues(0.dp)) {
                    TxnRow(txn, state, showDay = false) { go("add?txnId=${txn.id}") }
                }
            }
        }
    }
}
