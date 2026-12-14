package com.runway.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runway.app.online.GroupView
import com.runway.app.online.SExpense
import com.runway.app.online.SplitData
import com.runway.core.Money
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** What one friend and you owe each other, added up over every group you share. */
data class Friend(val name: String, val parts: List<FriendPart>) {
    /** Positive: they owe you. */
    val net get() = parts.sumOf { it.amount }
}

data class FriendPart(val groupId: String, val groupName: String, val from: String, val to: String, val amount: Long)

fun friendsOf(data: SplitData): List<Friend> {
    val found = linkedMapOf<String, Pair<String, MutableList<FriendPart>>>()
    data.groups.forEach { view ->
        val me = view.me?.id ?: return@forEach
        view.transfers.filter { it.from == me || it.to == me }.forEach { t ->
            val other = view.member(if (t.from == me) t.to else t.from) ?: return@forEach
            // Someone who hasn't joined has no account yet, so only their name can tie groups together.
            val key = other.userId ?: ("name:" + other.name.trim().lowercase())
            found.getOrPut(key) { other.name to mutableListOf() }.second +=
                FriendPart(view.group.id, view.group.name, t.from, t.to, if (t.to == me) t.amount else -t.amount)
        }
    }
    return found.values.map { Friend(it.first, it.second) }.sortedByDescending { abs(it.net) }
}

@Composable
fun FriendsBalances(data: SplitData, go: (String) -> Unit) {
    val friends = friendsOf(data)
    if (friends.isEmpty()) {
        EmptyState(Ic.CheckCircle, "Nobody owes anybody", "Balances with each friend show up here, added up across your groups.")
        return
    }
    val widest = friends.maxOf { abs(it.net) }.coerceAtLeast(1)
    Section("With each friend") {
        friends.forEachIndexed { index, friend ->
            if (index > 0) InsetDivider(48.dp)
            val biggest = friend.parts.maxBy { abs(it.amount) }
            Column(
                Modifier.fillMaxWidth()
                    .clickable { go("split/${biggest.groupId}/settle?from=${biggest.from}&to=${biggest.to}") }
                    .padding(vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(friend.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(friend.name, style = MaterialTheme.typography.titleSmall)
                        Muted(friend.parts.joinToString(" · ") { "${it.groupName} ${if (it.amount < 0) "−" else "+"}${Money.format(abs(it.amount))}" })
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val ink = if (friend.net >= 0) pocket.positive else pocket.negative
                        Text(
                            if (friend.net > 0) "owes you" else if (friend.net < 0) "you owe" else "even",
                            style = MaterialTheme.typography.labelMedium, color = ink,
                        )
                        Text(Money.format(abs(friend.net)), style = MaterialTheme.typography.titleMedium, color = ink)
                    }
                }
                SideBar(friend.net, widest, Modifier.padding(start = 48.dp, top = 8.dp))
            }
        }
    }
}

/** A bar from the middle: to the right when money is coming, to the left when it is owed. */
@Composable
fun SideBar(net: Long, widest: Long, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val ink = if (net >= 0) pocket.positive else pocket.negative
    val middle = MaterialTheme.colorScheme.outline
    Box(
        modifier.fillMaxWidth().height(6.dp).clip(CircleShape).drawBehind {
            drawRect(track)
            val half = size.width / 2f
            val long = half * (abs(net).toFloat() / widest.coerceAtLeast(1)).coerceIn(0f, 1f)
            drawRect(ink, Offset(if (net >= 0) half else half - long, 0f), Size(long, size.height))
            drawRect(middle, Offset(half - 1.dp.toPx() / 2f, 0f), Size(1.dp.toPx(), size.height))
        },
    )
}

/** Everyone's balance side by side, so who is ahead is seen at once. */
@Composable
fun GroupBalances(view: GroupView) {
    val widest = view.balances.values.maxOfOrNull { abs(it) }?.coerceAtLeast(1) ?: 1
    Section("Everyone") {
        view.members.sortedByDescending { view.balances[it.id] ?: 0 }.forEach { m ->
            val net = view.balances[m.id] ?: 0
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (m.id == view.me?.id) "${m.name} (you)" else m.name, style = MaterialTheme.typography.titleSmall)
                        Muted(
                            listOfNotNull(
                                "Not joined yet".takeIf { !m.joined },
                                "Admin".takeIf { m.isAdmin },
                                if (m.upi.isNotBlank()) "UPI added" else "No UPI ID",
                            ).joinToString(" · "),
                        )
                    }
                    Text(
                        if (net > 0) "gets ${Money.format(net)}" else if (net < 0) "owes ${Money.format(-net)}" else "settled",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (net > 0) pocket.positive else if (net < 0) pocket.negative else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SideBar(net, widest, Modifier.padding(top = 6.dp))
            }
        }
    }
}

/** Where the group's money went and what your part of it was. */
@Composable
fun GroupTotals(view: GroupView) {
    val me = view.me?.id
    val paid = view.expenses.filter { it.paidBy == me }.sumOf { it.amount }
    val share = view.expenses.sumOf { e -> view.shares[e.id].orEmpty().filter { it.memberId == me }.sumOf { it.amount } }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Group spent" to view.total, "Your share" to share, "You paid" to paid).forEach { (label, value) ->
                Column(Modifier.weight(1f).group().padding(12.dp)) {
                    Text(Money.format(value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Muted(label)
                }
            }
        }
        val byCategory = view.expenses.groupBy { it.category }.map { (name, list) -> name to list.sumOf { it.amount } }.sortedByDescending { it.second }
        if (byCategory.isNotEmpty()) Section("By category") {
            byCategory.forEach { (name, amount) ->
                val part = amount.toFloat() / view.total.coerceAtLeast(1)
                val ink = categoryColor(name.takeIf { it != "Other" })
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(categoryIcon(name) ?: Ic.MoreHoriz, ink)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, style = MaterialTheme.typography.titleSmall)
                        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(ink.copy(alpha = 0.16f))) {
                            Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(ink))
                        }
                    }
                    Text(Money.format(amount), style = MaterialTheme.typography.titleSmall)
                }
            }
        } else Muted("Totals appear once there is a bill.")
    }
}

private val monthName = DateTimeFormatter.ofPattern("MMMM yyyy")
private val shortMonth = DateTimeFormatter.ofPattern("MMM")

fun monthLabel(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(monthName)

/** A bill with its date on a tile, what it was, and what it did to your balance. */
@Composable
fun ExpenseRow(view: GroupView, expense: SExpense, onClick: () -> Unit) {
    val effect = view.myEffect(expense)
    val date = Instant.ofEpochMilli(expense.at).atZone(ZoneId.systemDefault()).toLocalDate()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Muted(date.format(shortMonth))
            Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.width(10.dp))
        IconBadge(categoryIcon(expense.category) ?: Ic.Receipt, categoryColor(expense.category))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(expense.what, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted("${view.name(expense.paidBy)} paid ${Money.format(expense.amount)}")
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            val ink = if (effect > 0) pocket.positive else if (effect < 0) pocket.negative else MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                if (effect > 0) "you lent" else if (effect < 0) "you borrowed" else "not involved",
                style = MaterialTheme.typography.labelMedium, color = ink,
            )
            if (effect != 0L) Text(Money.format(abs(effect)), style = MaterialTheme.typography.titleSmall, color = ink)
        }
    }
}

/** A minus and a plus around a count of shares. */
@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable
        fun key(sign: String, next: Int) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(pocket.selected).clickable { onChange(next.coerceIn(0, 99)) },
                contentAlignment = Alignment.Center,
            ) { Text(sign, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
        }
        key("−", value - 1)
        Text(value.toString(), Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        key("+", value + 1)
    }
}
