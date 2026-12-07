package com.runway.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Money
import com.runway.core.TxnType
import kotlin.math.abs

private enum class Filter(val label: String, val matches: (Txn) -> Boolean) {
    ALL("All", { true }),
    REVIEW("To confirm", { it.needsReview }),
    SPENT("Spent", { it.type == TxnType.EXPENSE }),
    RECEIVED("Received", { it.type == TxnType.INCOME }),
    FRIENDS(
        "People",
        { it.type == TxnType.LEND || it.type == TxnType.REPAYMENT || it.type == TxnType.BORROW || it.type == TxnType.PAYBACK },
    ),
}

@Composable
fun ActivityScreen(state: AppState, go: (String) -> Unit, modifier: Modifier = Modifier) {
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val text = query.trim()
    val shown = state.txns.filter(filter.matches).filter {
        text.isEmpty() || listOfNotNull(txnTitle(it, state), it.category, it.note, Money.plain(abs(it.amount)))
            .any { part -> part.contains(text, ignoreCase = true) }
    }
    val week = state.txns.count { it.date.isAfter(state.today.minusDays(7)) }

    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = Margin, end = Margin, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            TabHeader("Activity", "Last 7 days · $week ${if (week == 1) "entry" else "entries"}") {
                ToolButton(if (searching) Ic.Close else Ic.Search, if (searching) "Close search" else "Search") {
                    searching = !searching
                    if (!searching) query = ""
                }
                ToolButton(Ic.Settings, "Settings") { go("settings") }
            }
        }
        item(key = "filters") {
            Column {
                AnimatedVisibility(searching) { NameField(query, { query = it }, "Search name, category or amount") }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Filter.entries.forEach { Chip(it.label, filter == it) { filter = it } }
                }
            }
        }
        if (shown.isEmpty()) item(key = "empty") {
            if (text.isNotEmpty()) EmptyState(Ic.Search, "No matches", "Try another name or amount.")
            else EmptyState(Ic.ReceiptLong, "Nothing here yet", "Spends you add or Tuckday notices show up here.")
        }
        shown.groupBy { it.date }.forEach { (date, txns) ->
            item(key = "day-$date") {
                val net = txns.sumOf(::signedAmount)
                Column(Modifier.animateItem().fillMaxWidth().padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
                        Text(dayLabel(date, state.today), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (net != 0L) Muted((if (net > 0) "+" else "−") + Money.format(abs(net)))
                    }
                    Column(Modifier.fillMaxWidth().group().padding(horizontal = 14.dp, vertical = 4.dp)) {
                        txns.forEachIndexed { index, txn ->
                            if (index > 0) InsetDivider(48.dp)
                            TxnRow(txn, state, showDay = false) { go("add?txnId=${txn.id}") }
                        }
                    }
                }
            }
        }
    }
}
