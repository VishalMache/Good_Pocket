package com.runway.app.ui

import java.time.format.TextStyle as DayStyle
import java.util.Locale
import java.time.format.DateTimeFormatter
import java.time.LocalDate
import java.time.DayOfWeek
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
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
    var calendar by rememberSaveable { mutableStateOf(false) }
    var monthDay by rememberSaveable { mutableStateOf(state.today.withDayOfMonth(1).toEpochDay()) }
    var pickedDay by rememberSaveable { mutableStateOf(state.today.toEpochDay()) }
    val month = LocalDate.ofEpochDay(monthDay)
    val picked = LocalDate.ofEpochDay(pickedDay)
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
                ToolButton(if (calendar) Ic.ListView else Ic.CalendarMonth, if (calendar) "Show as list" else "Show calendar") {
                    calendar = !calendar
                    searching = false
                    query = ""
                }
                if (!calendar) ToolButton(if (searching) Ic.Close else Ic.Search, if (searching) "Close search" else "Search") {
                    searching = !searching
                    if (!searching) query = ""
                }
                ToolButton(Ic.Settings, "Settings") { go("settings") }
            }
        }
        if (calendar) {
            item(key = "calendar") {
                MonthCalendar(
                    state, month, picked,
                    onMonth = { monthDay = it.toEpochDay() },
                    onDay = { pickedDay = it.toEpochDay() },
                )
            }
            item(key = "picked") {
                val txns = state.txns.filter { it.date == picked }
                val net = txns.sumOf(::signedAmount)
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
                        Text(dayLabel(picked, state.today), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (net != 0L) Muted((if (net > 0) "+" else "−") + Money.format(abs(net)))
                    }
                    Column(Modifier.fillMaxWidth().group().padding(horizontal = 14.dp, vertical = 4.dp)) {
                        if (txns.isEmpty()) Muted("Nothing on this day.", Modifier.padding(vertical = 14.dp))
                        txns.forEachIndexed { index, txn ->
                            if (index > 0) InsetDivider(48.dp)
                            TxnRow(txn, state, showDay = false) { go("add?txnId=${txn.id}") }
                        }
                    }
                }
            }
            return@LazyColumn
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
            else EmptyState(Ic.ReceiptLong, "Nothing here yet", "Spends you add or GoPo notices show up here.")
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

/** Rupees in a few characters, for a calendar cell: 840, 1.2k, 1.5L. */
private fun short(paise: Long): String {
    val rupees = paise / 100.0
    fun one(value: Double) = String.format(Locale.US, "%.1f", value).removeSuffix(".0")
    return when {
        rupees >= 100_000 -> one(rupees / 100_000) + "L"
        rupees >= 1_000 -> one(rupees / 1_000) + "k"
        else -> rupees.toLong().toString()
    }
}

/** A month of days, each shaded by how much was spent, with money that came in marked by a dot. */
@Composable
private fun MonthCalendar(
    state: AppState,
    month: LocalDate,
    picked: LocalDate,
    onMonth: (LocalDate) -> Unit,
    onDay: (LocalDate) -> Unit,
) {
    val inMonth = remember(state.txns, month) { state.txns.filter { it.date.year == month.year && it.date.month == month.month } }
    val spent = remember(inMonth) { inMonth.filter { it.type == TxnType.EXPENSE }.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.amount } } }
    val came = remember(inMonth) { inMonth.filter { it.type == TxnType.INCOME || it.type == TxnType.REPAYMENT }.map { it.date }.toSet() }
    val most = spent.values.maxOrNull() ?: 0L
    val ink = MaterialTheme.colorScheme.primary
    val shape = MaterialTheme.shapes.small

    Column(Modifier.fillMaxWidth().group().padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolButton(Ic.KeyboardArrowLeft, "Previous month") { onMonth(month.minusMonths(1)) }
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            val latest = !month.isBefore(state.today.withDayOfMonth(1))
            ToolButton(Ic.KeyboardArrowRight, "Next month", Modifier.alpha(if (latest) 0.3f else 1f)) {
                if (!latest) onMonth(month.plusMonths(1))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp)) {
            DayOfWeek.entries.forEach {
                Text(
                    it.getDisplayName(DayStyle.NARROW, Locale.getDefault()),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        val blanks = month.dayOfWeek.value - 1
        val cells = (List(blanks) { null } + (1..month.lengthOfMonth()).map { month.withDayOfMonth(it) })
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                week.forEach { day ->
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val amount = spent[day] ?: 0L
                        val future = day.isAfter(state.today)
                        val isPicked = day == picked
                        val isToday = day == state.today
                        val fill = when {
                            isPicked -> ink
                            amount > 0 && most > 0 -> ink.copy(alpha = 0.08f + 0.32f * (amount.toFloat() / most))
                            else -> Color.Transparent
                        }
                        val text = if (isPicked) pocket.onBrand else MaterialTheme.colorScheme.onSurface
                        Column(
                            Modifier.weight(1f)
                                .height(54.dp)
                                .clip(shape)
                                .background(fill)
                                .then(if (isToday && !isPicked) Modifier.border(1.5.dp, ink, shape) else Modifier)
                                .clickable(enabled = !future) { onDay(day) }
                                .alpha(if (future) 0.35f else 1f)
                                .padding(top = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                day.dayOfMonth.toString(),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = text,
                            )
                            if (amount > 0) {
                                Text(short(amount), style = MaterialTheme.typography.labelSmall, color = text.copy(alpha = 0.8f), maxLines = 1)
                            }
                            if (day in came) {
                                Box(
                                    Modifier.padding(top = 2.dp).size(5.dp).clip(CircleShape)
                                        .background(if (isPicked) pocket.onBrand else pocket.positive),
                                )
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Rule(Modifier.padding(top = 8.dp))
        val received = inMonth.filter { it.type == TxnType.INCOME }.sumOf { it.amount }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Muted("Spent")
                Text(Money.format(spent.values.sum()), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f)) {
                Muted("Received")
                Text(Money.format(received), style = MaterialTheme.typography.titleMedium, color = pocket.positive)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(pocket.positive))
                Muted("money in")
            }
        }
    }
}

