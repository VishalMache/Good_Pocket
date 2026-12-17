package com.runway.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.online.GroupPreview
import com.runway.app.online.GroupView
import com.runway.app.online.Online
import com.runway.app.online.SExpense
import com.runway.app.online.SMember
import com.runway.app.online.SPayment
import com.runway.app.online.SplitData
import com.runway.app.online.Splits
import com.runway.app.pay.PendingPay
import com.runway.core.Money
import com.runway.core.QuickEntry
import com.runway.core.Split
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// ---- shared bits ----

private val upiPattern = Regex("""^[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9.-]*$""")

fun validUpi(text: String) = upiPattern.matches(text.trim())

/** Digits with the country code, "" for blank, or null when it can't be a phone number. */
fun cleanPhone(text: String): String? {
    val digits = text.filter { it.isDigit() }.removePrefix("00")
    return when {
        digits.isEmpty() -> ""
        digits.length == 10 -> "91$digits"
        digits.length == 11 && digits.startsWith("0") -> "91" + digits.drop(1)
        digits.length in 11..13 -> digits
        else -> null
    }
}

private fun showPhone(phone: String) = if (phone.startsWith("91") && phone.length == 12) "+91 " + phone.drop(2) else if (phone.isEmpty()) "" else "+$phone"

private fun showCode(code: String) = code.chunked(4).joinToString("-")

@Composable
private fun balanceColor(value: Long): Color = when {
    value > 0 -> pocket.positive
    value < 0 -> pocket.negative
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun balanceText(value: Long) = when {
    value > 0 -> "gets back ${Money.format(value)}"
    value < 0 -> "owes ${Money.format(-value)}"
    else -> "settled up"
}

@Composable
private fun UpiField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val wrong = value.isNotBlank() && !validUpi(value)
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.trim().take(60)) },
        label = { Text(label) },
        singleLine = true,
        isError = wrong,
        supportingText = if (wrong) ({ Text("Looks like name@bank, for example ravi@okaxis") }) else null,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun PhoneField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val wrong = value.isNotBlank() && cleanPhone(value) == null
    OutlinedTextField(
        value = value,
        onValueChange = { typed -> if (typed.length <= 16 && typed.all { it.isDigit() || it in "+ -" }) onChange(typed) },
        label = { Text(label) },
        singleLine = true,
        isError = wrong,
        supportingText = if (wrong) ({ Text("A 10-digit mobile number") }) else null,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun CodeField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { typed -> onChange(typed.uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(9)) },
        label = { Text("Invite code") },
        placeholder = { Text("ABCD-1234") },
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

private fun upiUri(upi: String, name: String, amount: Long, note: String): String {
    val rupees = "${amount / 100}.${(amount % 100).toString().padStart(2, '0')}"
    return "upi://pay?pa=${encode(upi.trim())}&pn=${encode(name)}&am=$rupees&cu=INR&tn=${encode(note.take(40))}"
}

private fun share(context: Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send with"))
}

/** Opens WhatsApp on that person's chat with the message typed. Without a number, any app can send it. */
private fun whatsApp(context: Context, phone: String, text: String) {
    if (phone.isBlank()) return share(context, text)
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$phone?text=${encode(text)}")))
    } catch (_: ActivityNotFoundException) {
        share(context, text)
    }
}

private fun inviteText(view: GroupView) =
    "Join our group \"${view.group.name}\" on GoPo to split bills.\n" +
        "Open GoPo, go to Split, tap Join with code and enter: ${showCode(view.group.code)}"

/** The split screens need an account: this shows why and where to sign in. */
@Composable
private fun NeedsAccount(go: (String) -> Unit, onBack: () -> Unit) {
    SubScreen("Split", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            EmptyState(
                Ic.Group,
                "Split bills with friends",
                "Make a group, share its code, and everyone adds bills from their own phone. " +
                    "Each person adds their own UPI ID once, so settling up is one tap.",
            )
            SignInFirst(go)
        }
    }
}

// ---- all groups ----

@Composable
fun SplitHomeScreen(go: (String) -> Unit, onBack: () -> Unit) {
    if (!Online.signedIn) return NeedsAccount(go, onBack)
    val work = rememberWork()
    LaunchedEffect(Unit) { work.run { Splits.refresh() } }
    val data: SplitData? = Splits.data

    var view by rememberSaveable { mutableStateOf("Groups") }
    var showSettled by rememberSaveable { mutableStateOf(false) }

    SubScreen("Split", onBack, actions = { ToolButton(Ic.Redo, "Refresh") { work.run { Splits.refresh() } } }) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Margin, end = Margin, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (data != null && data.groups.isNotEmpty()) item(key = "total") {
                val net = data.owedToMe - data.iOwe
                Headline(warning = net < 0) {
                    if (data.owedToMe == 0L && data.iOwe == 0L) {
                        Eyebrow("Across your groups")
                        Text("All settled up", style = MaterialTheme.typography.headlineLarge)
                    } else {
                        Eyebrow(if (net >= 0) "Overall, you get back" else "Overall, you owe")
                        Text(Money.format(animatedAmount(abs(net))), style = MaterialTheme.typography.displayLarge)
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            Fact("You get ${Money.format(data.owedToMe)}", Ic.SouthWest)
                            Fact("You owe ${Money.format(data.iOwe)}", Ic.Handshake)
                        }
                    }
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Create group", Modifier.weight(1f)) { go("split/new") }
                    SoftButton("Join with code", Modifier.weight(1f).height(52.dp)) { go("split/join") }
                }
            }
            item(key = "status") { Problem(work.error) }
            when {
                data == null -> item(key = "loading") { Muted(if (work.busy) "Loading your groups..." else "Couldn't load your groups.") }
                data.groups.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        Ic.Group,
                        "No groups yet",
                        "Make one for your flat, a trip or a dinner, then share its code. Got a code from a friend? Tap Join with code.",
                    )
                }
                else -> {
                    item(key = "which") { Segmented(listOf("Groups", "Friends"), view, { it }) { view = it } }
                    if (view == "Friends") {
                        item(key = "friends") { FriendsBalances(data, go) }
                    } else {
                        // A group with nothing to settle and nothing spent yet is new, not finished.
                        val (done, open) = data.groups.partition { it.mine == 0L && it.total > 0 }
                        val shown = if (showSettled || open.isEmpty()) open + done else open
                        item(key = "groups") {
                            Section("Your groups") {
                                shown.forEachIndexed { index, group ->
                                    if (index > 0) InsetDivider(48.dp)
                                    GroupRow(group) { go("split/${group.group.id}") }
                                }
                            }
                        }
                        if (open.isNotEmpty() && done.isNotEmpty()) item(key = "settled") {
                            TextButton({ showSettled = !showSettled }) {
                                Text(if (showSettled) "Hide settled groups" else "Show ${done.size} settled ${if (done.size == 1) "group" else "groups"}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupRow(view: GroupView, onClick: () -> Unit) {
    val mine = view.mine
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(Ic.Group, if (mine == 0L) MaterialTheme.colorScheme.primary else balanceColor(mine))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(view.group.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val me = view.me?.id
            val lines = view.transfers.filter { it.from == me || it.to == me }
            if (lines.isEmpty()) Muted("${view.members.size} people · ${Money.format(view.total)} spent")
            lines.take(2).forEach { t ->
                Muted(
                    if (t.to == me) "${view.name(t.from)} owes you ${Money.format(t.amount)}"
                    else "You owe ${view.name(t.to)} ${Money.format(t.amount)}",
                )
            }
            if (lines.size > 2) Muted("and ${lines.size - 2} more")
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                when {
                    mine > 0 -> "you get back"
                    mine < 0 -> "you owe"
                    else -> "settled up"
                },
                style = MaterialTheme.typography.labelMedium,
                color = balanceColor(mine),
            )
            if (mine != 0L) Text(Money.format(abs(mine)), style = MaterialTheme.typography.titleMedium, color = balanceColor(mine))
        }
    }
}

// ---- new group ----

@Composable
fun NewGroupScreen(state: AppState, go: (String) -> Unit, onCreated: (String) -> Unit, onBack: () -> Unit) {
    if (!Online.signedIn) return NeedsAccount(go, onBack)
    val work = rememberWork()
    var name by rememberSaveable { mutableStateOf("") }
    var myName by rememberSaveable { mutableStateOf(state.config?.myName.orEmpty()) }
    var myUpi by rememberSaveable { mutableStateOf(state.config?.myUpiId.orEmpty()) }
    var myPhone by rememberSaveable { mutableStateOf("") }
    var friend by rememberSaveable { mutableStateOf("") }
    var friendPhone by rememberSaveable { mutableStateOf("") }
    val others = remember { mutableStateListOf<Pair<String, String>>() }

    fun addFriend(n: String, phone: String) {
        val clean = n.trim()
        if (clean.isEmpty() || others.any { it.first.equals(clean, ignoreCase = true) }) return
        others.add(clean to (cleanPhone(phone) ?: ""))
    }
    val ready = name.isNotBlank() && myName.isNotBlank() && (myUpi.isBlank() || validUpi(myUpi)) && cleanPhone(myPhone) != null && !work.busy

    SubScreen("New group", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(name, { name = it.take(40) }, "Group name")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Flat", "Trip", "Dinner", "Office lunch", "Couple").forEach { Chip(it, name == it) { name = it } }
                    }
                }
                Section("You") {
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NameField(myName, { myName = it.take(40) }, "Your name")
                        UpiField(myUpi, { myUpi = it }, "Your UPI ID, so friends can pay you")
                        PhoneField(myPhone, { myPhone = it }, "Your phone (optional, for reminders)")
                    }
                }
                Section("Add friends now (optional)") {
                    Muted(
                        "They'll get the code and add their own UPI ID when they join. Adding them now lets you put in bills straight away.",
                        Modifier.padding(vertical = 8.dp),
                    )
                    others.forEachIndexed { index, (n, phone) ->
                        if (index > 0) InsetDivider(48.dp)
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(n)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(n, style = MaterialTheme.typography.titleSmall)
                                Muted(showPhone(phone).ifEmpty { "No phone number" })
                            }
                            ToolButton(Ic.Close, "Remove $n") { others.removeAt(index) }
                        }
                    }
                    if (others.isNotEmpty()) InsetDivider()
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        NameField(friend, { friend = it.take(40) }, "Friend's name")
                        PhoneField(friendPhone, { friendPhone = it }, "Their phone (optional)")
                        SoftButton("Add friend") {
                            if (friend.isNotBlank() && cleanPhone(friendPhone) != null) {
                                addFriend(friend, friendPhone)
                                friend = ""
                                friendPhone = ""
                            }
                        }
                    }
                }
                val known = state.people.map { it.name }.filter { p -> others.none { it.first.equals(p, ignoreCase = true) } }
                if (known.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("From your people")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        known.forEach { Chip("+ $it", false) { addFriend(it, "") } }
                    }
                }
                Problem(work.error)
            }
            PrimaryButton(if (work.busy) "Creating..." else "Create group", Modifier.padding(horizontal = Margin, vertical = 12.dp), enabled = ready) {
                work.run {
                    val id = Splits.create(name.trim(), myName.trim(), myUpi.trim(), cleanPhone(myPhone).orEmpty(), others.toList())
                    onCreated(id)
                }
            }
        }
    }
}

// ---- join ----

@Composable
fun JoinGroupScreen(state: AppState, go: (String) -> Unit, onJoined: (String) -> Unit, onBack: () -> Unit) {
    if (!Online.signedIn) return NeedsAccount(go, onBack)
    val work = rememberWork()
    var code by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<GroupPreview?>(null) }
    var claim by rememberSaveable { mutableStateOf<String?>(null) }
    var myName by rememberSaveable { mutableStateOf(state.config?.myName.orEmpty()) }
    var myUpi by rememberSaveable { mutableStateOf(state.config?.myUpiId.orEmpty()) }
    var myPhone by rememberSaveable { mutableStateOf("") }
    val clean = code.filter { it.isLetterOrDigit() }

    SubScreen("Join a group", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CodeField(code) { code = it; found = null; claim = null }
                val group = found
                if (group == null) {
                    Muted("Ask whoever made the group for its 8-character code.")
                    SoftButton(if (work.busy) "Looking..." else "Find group") {
                        if (clean.length == 8 && !work.busy) work.run { found = Splits.preview(clean) }
                    }
                } else if (group.alreadyIn) {
                    Panel {
                        Text("You're already in ${group.name}", style = MaterialTheme.typography.titleSmall)
                    }
                    PrimaryButton("Open group") { onJoined(group.id) }
                } else {
                    Headline {
                        Eyebrow("You're joining")
                        Text(group.name, style = MaterialTheme.typography.headlineLarge)
                        Fact("${group.people} people in it", Ic.Group, Modifier.padding(top = 6.dp))
                    }
                    if (group.waiting.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SectionTitle("Which one are you?")
                        Muted("They added these names before you joined. Pick yours so bills already in the group count for you.")
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            group.waiting.forEach { (id, n) ->
                                Chip(n, claim == id) {
                                    claim = if (claim == id) null else id
                                    if (claim == id && myName.isBlank()) myName = n
                                }
                            }
                            Chip("I'm new here", claim == null) { claim = null }
                        }
                    }
                    Section("Your details in this group") {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NameField(myName, { myName = it.take(40) }, "Your name")
                            UpiField(myUpi, { myUpi = it }, "Your UPI ID, so friends can pay you")
                            PhoneField(myPhone, { myPhone = it }, "Your phone (optional, for reminders)")
                            Muted("Only people in this group see these.")
                        }
                    }
                }
                Problem(work.error)
            }
            val group = found
            if (group != null && !group.alreadyIn) PrimaryButton(
                if (work.busy) "Joining..." else "Join ${group.name}",
                Modifier.padding(horizontal = Margin, vertical = 12.dp),
                enabled = myName.isNotBlank() && (myUpi.isBlank() || validUpi(myUpi)) && cleanPhone(myPhone) != null && !work.busy,
            ) {
                work.run {
                    val id = Splits.join(clean, myName.trim(), myUpi.trim(), cleanPhone(myPhone).orEmpty(), claim)
                    onJoined(id)
                }
            }
        }
    }
}

// ---- one group ----

private sealed interface GroupItem {
    val at: Long
}
private data class Spent(val expense: SExpense) : GroupItem {
    override val at get() = expense.at
}
private data class Paid(val payment: SPayment) : GroupItem {
    override val at get() = payment.at
}

@Composable
fun GroupScreen(view: GroupView, today: LocalDate, go: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val work = rememberWork()
    val id = view.group.id
    var tab by rememberSaveable { mutableStateOf("Bills") }
    var undo by remember { mutableStateOf<SPayment?>(null) }
    val me = view.me
    val mine = view.mine
    LaunchedEffect(id) { work.run { Splits.refresh() } }

    fun settle() {
        val pick = view.transfers.firstOrNull { it.from == me?.id || it.to == me?.id } ?: view.transfers.firstOrNull()
        go(if (pick == null) "split/$id/settle" else "split/$id/settle?from=${pick.from}&to=${pick.to}")
    }

    SubScreen(
        view.group.name,
        onBack,
        actions = {
            Row {
                ToolButton(Ic.Redo, "Refresh") { work.run { Splits.refresh() } }
                ToolButton(Ic.Settings, "Group settings") { go("split/$id/settings") }
            }
        },
    ) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Margin, end = Margin, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "head") {
                Headline(warning = mine < 0) {
                    Eyebrow(
                        when {
                            mine > 0 -> "You get back"
                            mine < 0 -> "You owe"
                            else -> "Your balance"
                        },
                    )
                    if (mine != 0L) Text(Money.format(animatedAmount(abs(mine))), style = MaterialTheme.typography.displayLarge)
                    else Text("All settled up", style = MaterialTheme.typography.headlineLarge)
                    val lines = view.transfers.filter { it.from == me?.id || it.to == me?.id }
                    if (lines.isNotEmpty()) Rule(Modifier.padding(vertical = 10.dp))
                    lines.take(3).forEach { t ->
                        Muted(
                            if (t.to == me?.id) "${view.name(t.from)} owes you ${Money.format(t.amount)}"
                            else "You owe ${view.name(t.to)} ${Money.format(t.amount)}",
                        )
                    }
                    Fact("${view.members.size} people · ${Money.format(view.total)} spent in total", Ic.Group, Modifier.padding(top = 8.dp))
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Add bill", Modifier.weight(1f)) { go("split/$id/bill") }
                    SoftButton("Settle up", Modifier.weight(1f).height(52.dp)) { settle() }
                }
            }
            val waiting = view.members.count { !it.joined }
            if (view.group.joiningOpen && (waiting > 0 || view.members.size < 2)) item(key = "invite") {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Invite code  ${showCode(view.group.code)}", style = MaterialTheme.typography.titleSmall)
                            Muted(if (waiting > 0) "$waiting ${if (waiting == 1) "person hasn't" else "people haven't"} joined yet" else "Share it so friends can join")
                        }
                        TextButton({ share(context, inviteText(view)) }) { Text("Share") }
                    }
                }
            }
            item(key = "problem") { Problem(work.error) }
            item(key = "tabs") { Segmented(listOf("Bills", "Balances", "Totals"), tab, { it }) { tab = it } }

            if (tab == "Bills") {
                val all: List<GroupItem> = (view.expenses.map { Spent(it) } + view.payments.map { Paid(it) }).sortedByDescending { it.at }
                if (all.isEmpty()) item(key = "none") {
                    EmptyState(Ic.ReceiptLong, "No bills yet", "Add the first one and GoPo splits it for everyone.")
                }
                all.groupBy { monthLabel(it.at) }.forEach { (month, items) ->
                    item(key = "month-$month") {
                        Column {
                            Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp)) {
                                Text(month, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Muted(Money.format(items.filterIsInstance<Spent>().sumOf { it.expense.amount }))
                            }
                            Column(Modifier.fillMaxWidth().group().padding(horizontal = 14.dp, vertical = 4.dp)) {
                                items.forEachIndexed { index, item ->
                                    if (index > 0) InsetDivider(42.dp)
                                    when (item) {
                                        is Spent -> ExpenseRow(view, item.expense) { go("split/$id/bill?expenseId=${item.expense.id}") }
                                        is Paid -> PaymentRow(view, item.payment) { undo = item.payment }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (tab == "Totals") {
                item(key = "totals") { GroupTotals(view) }
            } else {
                item(key = "transfers") {
                    Section("Who pays whom") {
                        if (view.transfers.isEmpty()) Line("Everyone is settled up", "")
                        view.transfers.forEachIndexed { index, t ->
                            if (index > 0) InsetDivider(48.dp)
                            val iPay = t.from == me?.id
                            val iGet = t.to == me?.id
                            Row(
                                Modifier.fillMaxWidth().clickable { go("split/$id/settle?from=${t.from}&to=${t.to}") }
                                    .heightIn(min = 60.dp).padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconBadge(Ic.Handshake, if (iPay) pocket.negative else if (iGet) pocket.positive else MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (iPay) "You pay ${view.name(t.to)}" else "${view.name(t.from)} pays ${view.name(t.to)}",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Muted(
                                        when {
                                            iPay -> "Pay with any UPI app"
                                            iGet -> "Remind them, or mark it received"
                                            else -> "Mark it paid when it happens"
                                        },
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(Money.format(t.amount), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (iPay) "Pay" else if (iGet) "Remind" else "Record",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "people") { GroupBalances(view) }
            }
        }
    }

    undo?.let { p ->
        val mayUndo = p.createdBy == Online.userId || view.isAdmin
        AlertDialog(
            onDismissRequest = { undo = null },
            title = { Text(if (mayUndo) "Undo this payment?" else "Payment") },
            text = {
                Text(
                    "${view.name(p.from)} paid ${view.name(p.to)} ${Money.format(p.amount)}." +
                        if (mayUndo) " Undoing puts the amount back as owed." else " Only the person who recorded it, or the admin, can undo it.",
                )
            },
            confirmButton = {
                if (mayUndo) TextButton({ work.run { Splits.deletePayment(p.id) }; undo = null }) { Text("Undo") }
                else TextButton({ undo = null }) { Text("OK") }
            },
            dismissButton = { if (mayUndo) TextButton({ undo = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun PaymentRow(view: GroupView, p: SPayment, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(Ic.CheckCircle, pocket.positive)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${view.name(p.from)} paid ${view.name(p.to)}", style = MaterialTheme.typography.titleSmall)
            Muted(if (p.viaUpi) "Settled with UPI" else "Settled outside the app")
        }
        Text(Money.format(p.amount), style = MaterialTheme.typography.titleSmall, color = pocket.positive)
    }
}

// ---- add or edit a bill ----

/** Only the person who added a bill can change or delete it; everyone else can only settle it. */
@Composable
fun BillScreen(view: GroupView, existing: SExpense?, onDone: () -> Unit, onBack: () -> Unit) {
    if (existing == null || existing.createdBy == null || existing.createdBy == Online.userId) {
        BillEditor(view, existing, onDone, onBack)
        return
    }
    val adder = view.members.firstOrNull { it.userId == existing.createdBy }?.name ?: "Someone"
    SubScreen(existing.what, onBack) { modifier ->
        Column(modifier.fillMaxSize().padding(horizontal = Margin, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Line("Total", Money.format(existing.amount), strong = true)
            Line("Paid by", view.name(existing.paidBy))
            Section("Split") {
                view.shares[existing.id].orEmpty().forEach { Line(view.name(it.memberId), Money.format(it.amount)) }
            }
            Muted("$adder added this bill, so only they can edit or delete it. You can settle what you owe from Settle up.")
        }
    }
}

@Composable
private fun BillEditor(view: GroupView, existing: SExpense?, onDone: () -> Unit, onBack: () -> Unit) {
    val work = rememberWork()
    val members = view.members
    val oldShares = existing?.let { e -> view.shares[e.id].orEmpty().associate { it.memberId to it.amount } }.orEmpty()
    var amountText by rememberSaveable { mutableStateOf(existing?.let { Money.plain(it.amount) }.orEmpty()) }
    var what by rememberSaveable { mutableStateOf(existing?.what.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(existing?.category ?: "Other") }
    var picked by rememberSaveable { mutableStateOf(existing != null) }
    var paidBy by rememberSaveable { mutableStateOf(existing?.paidBy ?: view.me?.id ?: members.first().id) }
    var how by rememberSaveable { mutableStateOf(if (existing?.mode == "EXACT") "Exact" else "Equal") }
    val exact = how == "Exact"
    val shareCounts = remember { mutableStateMapOf<String, Int>().apply { members.forEach { put(it.id, 1) } } }
    val percents = remember { mutableStateMapOf<String, String>() }
    val included = remember { mutableStateListOf<String>().apply { addAll(if (existing != null) oldShares.keys else members.map { it.id }) } }
    val parts = remember {
        mutableStateMapOf<String, String>().apply { if (existing?.mode == "EXACT") oldShares.forEach { (k, v) -> put(k, Money.plain(v)) } }
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val amount = Money.parse(amountText)?.takeIf { it > 0 } ?: 0L
    val chosen = members.map { it.id }.filter { it in included }
    val equalParts = Split.equal(amount, chosen)
    val exactParts = members.associate { it.id to (Money.parse(parts[it.id].orEmpty()) ?: 0L) }.filterValues { it > 0 }
    val assigned = exactParts.values.sum()
    // Percentages are kept in hundredths, which is what Money.parse gives for "33.33".
    val hundredths = members.associate { it.id to (Money.parse(percents[it.id].orEmpty()) ?: 0L) }
    val percentTotal = hundredths.values.sum()
    val weightParts = Split.byWeights(amount, if (how == "Shares") members.associate { it.id to (shareCounts[it.id] ?: 0).toLong() } else hundredths)
        .filterValues { it > 0 }
    val finalParts = when (how) {
        "Equal" -> equalParts
        "Exact" -> exactParts
        else -> weightParts
    }
    val valid = amount > 0 && what.isNotBlank() && finalParts.isNotEmpty() && (!exact || assigned == amount) &&
        (how != "Percent" || percentTotal == 10000L) && !work.busy
    fun label(m: SMember) = if (m.id == view.me?.id) "You" else m.name

    SubScreen(
        if (existing == null) "Add bill" else "Edit bill",
        onBack,
        actions = { if (existing != null) ToolButton(Ic.DeleteOutline, "Delete") { confirmDelete = true } },
    ) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { typed -> if (typed.length <= 10 && typed.all { it.isDigit() || it == '.' }) amountText = typed },
                    prefix = { Text("₹", style = MaterialTheme.typography.headlineLarge) },
                    placeholder = { Text("0", style = MaterialTheme.typography.headlineLarge) },
                    textStyle = MaterialTheme.typography.headlineLarge,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                NameField(
                    what,
                    { text ->
                        what = text.take(60)
                        // Guess the category from the words until the person picks one.
                        if (!picked) category = QuickEntry.categoryFor(text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet())
                    },
                    "What was it for?",
                )
                SectionTitle("Category")
                CategoryGrid(category) { category = it; picked = true }

                SectionTitle("Paid by")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    members.forEach { m -> Chip(label(m), paidBy == m.id) { paidBy = m.id } }
                }

                SectionTitle("Split")
                Segmented(listOf("Equal", "Shares", "Percent", "Exact"), how, { it }) { how = it }
                Column(Modifier.fillMaxWidth().group().padding(horizontal = 14.dp, vertical = 4.dp)) {
                    members.forEachIndexed { index, m ->
                        if (index > 0) InsetDivider(48.dp)
                        if (how == "Equal") {
                            val on = m.id in included
                            Row(
                                Modifier.fillMaxWidth().clickable { if (on) included.remove(m.id) else included.add(m.id) }
                                    .heightIn(min = 56.dp).padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(m.name)
                                Spacer(Modifier.width(12.dp))
                                Text(label(m), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                if (on) Text(Money.format(equalParts[m.id] ?: 0), style = MaterialTheme.typography.titleSmall)
                                else Muted("Not in this")
                                Spacer(Modifier.width(12.dp))
                                Icon(
                                    if (on) Ic.CheckCircle else Ic.Close,
                                    if (on) "Included" else "Left out",
                                    Modifier.size(20.dp),
                                    tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                )
                            }
                        } else if (how == "Shares") {
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(m.name)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(label(m), style = MaterialTheme.typography.titleSmall)
                                    Muted(Money.format(weightParts[m.id] ?: 0))
                                }
                                Stepper(shareCounts[m.id] ?: 0) { shareCounts[m.id] = it }
                            }
                        } else if (how == "Percent") {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(m.name)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(label(m), style = MaterialTheme.typography.titleSmall)
                                    Muted(Money.format(weightParts[m.id] ?: 0))
                                }
                                OutlinedTextField(
                                    value = percents[m.id].orEmpty(),
                                    onValueChange = { typed -> if (typed.length <= 5 && typed.all { it.isDigit() || it == '.' }) percents[m.id] = typed },
                                    suffix = { Text("%") },
                                    singleLine = true,
                                    shape = MaterialTheme.shapes.medium,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(110.dp),
                                )
                            }
                        } else {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(m.name)
                                Spacer(Modifier.width(12.dp))
                                Text(label(m), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                AmountField(parts[m.id].orEmpty(), { parts[m.id] = it }, "Amount", Modifier.width(150.dp))
                            }
                        }
                    }
                }
                when {
                    amount == 0L -> Muted("Enter the total first.")
                    how == "Shares" && weightParts.isEmpty() -> Text("Give at least one person a share.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    how == "Shares" -> Muted("Split by shares. Someone with 2 pays twice as much as someone with 1.")
                    how == "Percent" && percentTotal != 10000L -> Text("The percentages add to ${Money.plain(percentTotal)}. They need to add to 100.", color = pocket.warning, style = MaterialTheme.typography.bodySmall)
                    how == "Percent" -> Muted("Adds up to 100%.")
                    how == "Equal" && chosen.isEmpty() -> Text("Pick at least one person.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    how == "Equal" -> Muted("${Money.format(amount)} split between ${chosen.size}: about ${Money.format(amount / chosen.size)} each.")
                    assigned < amount -> Text("${Money.format(amount - assigned)} still to assign.", color = pocket.warning, style = MaterialTheme.typography.bodySmall)
                    assigned > amount -> Text("${Money.format(assigned - amount)} more than the total.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    else -> Muted("Adds up to ${Money.format(amount)}.")
                }
                Muted("Everyone in the group sees this bill. Your own spending in GoPo is still tracked from your payments.")
                Problem(work.error)
            }
            PrimaryButton(if (work.busy) "Saving..." else "Save", Modifier.padding(horizontal = Margin, vertical = 12.dp), enabled = valid) {
                work.run {
                    Splits.saveExpense(view.group.id, existing?.id, what.trim(), amount, paidBy, category, if (how == "Equal") "EQUAL" else "EXACT", finalParts)
                    onDone()
                }
            }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this bill?") },
            text = { Text("It's removed for everyone in the group, and balances change back.") },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    work.run { Splits.deleteExpense(existing.id); onDone() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

// ---- settle up ----

@Composable
fun SettleScreen(view: GroupView, startFrom: String, startTo: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val work = rememberWork()
    val me = view.me
    val members = view.members
    val suggested = view.transfers.firstOrNull { it.from == me?.id || it.to == me?.id } ?: view.transfers.firstOrNull()
    var from by rememberSaveable { mutableStateOf(startFrom.takeIf { f -> members.any { it.id == f } } ?: suggested?.from ?: me?.id ?: members.first().id) }
    var to by rememberSaveable {
        mutableStateOf(startTo.takeIf { t -> members.any { it.id == t } } ?: suggested?.to ?: (members.firstOrNull { it.id != from } ?: members.first()).id)
    }
    fun owedBetween(f: String, t: String) = view.transfers.firstOrNull { it.from == f && it.to == t }?.amount ?: 0L
    var amountText by rememberSaveable { mutableStateOf(owedBetween(from, to).takeIf { it > 0 }?.let(Money::plain).orEmpty()) }
    val payer = view.member(from)
    val payee = view.member(to)
    // Someone who joined keeps their own UPI ID; for someone not joined yet it can be filled in here.
    var payeeUpi by rememberSaveable(to) { mutableStateOf(payee?.upi.orEmpty()) }
    var myUpi by rememberSaveable { mutableStateOf(me?.upi.orEmpty()) }
    val amount = Money.parse(amountText)?.takeIf { it > 0 } ?: 0L
    val owed = owedBetween(from, to)
    val iPay = from == me?.id
    val iGet = to == me?.id

    val apps = remember { upiApps(context) }
    var appPkg by rememberSaveable { mutableStateOf(lastUpiApp(context, apps)) }
    fun pick(f: String, t: String) {
        from = f
        to = t
        amountText = owedBetween(f, t).takeIf { it > 0 }?.let(Money::plain).orEmpty()
    }
    fun record() = work.run {
        Splits.recordPayment(view.group.id, from, to, amount, viaUpi = false)
        onBack()
    }

    SubScreen("Settle up", onBack) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Headline {
                    Eyebrow(if (iPay) "You pay" else "${view.name(from)} pays")
                    Text(if (iGet) "you" else view.name(to), style = MaterialTheme.typography.headlineMedium)
                    Text(Money.format(amount), style = MaterialTheme.typography.displayLarge)
                    Fact(
                        if (owed > 0) "Owed in ${view.group.name}: ${Money.format(owed)}" else "Nothing is owed between these two right now",
                        Ic.Handshake,
                        Modifier.padding(top = 6.dp),
                    )
                }
                if (view.transfers.size > 1) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle("Pending payments")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        view.transfers.sortedBy { if (it.from == me?.id || it.to == me?.id) 0 else 1 }.forEach { t -> Chip("${view.name(t.from)} → ${view.name(t.to)}", t.from == from && t.to == to) { pick(t.from, t.to) } }
                    }
                }
                AmountField(amountText, { amountText = it }, "Amount (you can pay part of it)")
                if (owed > 0 && amount > owed) Muted("That's more than the ${Money.format(owed)} owed.")

                when {
                    iPay && payee != null -> {
                        if (payee.joined) {
                            if (payee.upi.isBlank()) Panel {
                                Text("${payee.name} hasn't added a UPI ID yet", style = MaterialTheme.typography.titleSmall)
                                Muted("Ask them to add it in this group's settings, then pay here. Or pay another way and record it.")
                                TextButton({
                                    whatsApp(context, payee.phone, "Hi ${payee.name}, please add your UPI ID in our GoPo group \"${view.group.name}\" so I can pay you ${Money.format(amount)}.")
                                }) { Text("Ask ${payee.name} to add it") }
                            } else Line("Paying to", payee.upi)
                        } else {
                            UpiField(payeeUpi, { payeeUpi = it }, "${payee.name}'s UPI ID")
                            Muted("${payee.name} hasn't joined yet, so their UPI ID is filled in here. Once they join, they keep their own.")
                        }
                        Muted("GoPo opens your UPI app with ${payee.name}'s ID and ${Money.format(amount)} already filled in. Enter your PIN, and GoPo settles the group by itself when the debit shows up. If it doesn't, it asks you when you come back.")
                        if (apps.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            apps.forEach { a -> Chip(a.label, a.pkg == appPkg) { appPkg = a.pkg } }
                        }
                    }
                    iGet && payer != null -> {
                        if (me?.upi.isNullOrBlank()) UpiField(myUpi, { myUpi = it }, "Your UPI ID, so ${payer.name} can pay you")
                        else Line("They'll pay to", me!!.upi)
                        Muted(
                            if (payer.phone.isNotBlank()) "Remind opens WhatsApp with ${payer.name}'s chat and the message ready. Mark it received once the money arrives."
                            else "${payer.name} has no phone number in the group, so you pick where to send the reminder.",
                        )
                    }
                    else -> Muted("This payment is between two other people. Record it when they tell you it's done.")
                }
                Problem(work.error)
            }
            Column(Modifier.padding(horizontal = Margin, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    iPay && payee != null -> {
                        val upi = if (payee.joined) payee.upi else payeeUpi
                        val appLabel = apps.firstOrNull { it.pkg == appPkg }?.label
                        PrimaryButton(
                            if (amount <= 0) "Enter an amount" else if (appLabel != null) "Pay ${Money.format(amount)} with $appLabel" else "Pay ${Money.format(amount)}",
                            enabled = amount > 0 && validUpi(upi) && !work.busy,
                        ) {
                            work.run {
                                if (!payee.joined && upi != payee.upi) Splits.editMember(payee.id, payee.name, upi, payee.phone)
                                PendingPay.save(context, PendingPay(amount, payee.name, upi.trim(), "Other", System.currentTimeMillis(), view.group.id, from, to))
                                appPkg?.let { rememberUpiApp(context, it) }
                                if (open(context, upiUri(upi, payee.name, amount, view.group.name), appPkg)) onBack() else PendingPay.clear(context)
                            }
                        }
                        TextButton({
                            if (amount <= 0 || !validUpi(upi)) return@TextButton
                            PendingPay.save(context, PendingPay(amount, payee.name, upi.trim(), "Other", System.currentTimeMillis(), view.group.id, from, to))
                            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("UPI ID", upi.trim()))
                            Toast.makeText(context, "UPI ID copied. Pay ${Money.format(amount)} in your UPI app.", Toast.LENGTH_LONG).show()
                            appPkg?.let { rememberUpiApp(context, it) }
                            appPkg?.let { context.packageManager.getLaunchIntentForPackage(it) }?.let { context.startActivity(it) }
                            onBack()
                        }) { Text("Payment refused? Copy the ID and pay in your app") }
                        SoftButton("Paid another way") { if (amount > 0) record() }
                    }
                    iGet && payer != null -> {
                        val upi = me?.upi?.takeIf { it.isNotBlank() } ?: myUpi
                        PrimaryButton("Remind ${payer.name}", enabled = amount > 0 && validUpi(upi) && !work.busy) {
                            work.run {
                                if (me != null && upi != me.upi) Splits.editMember(me.id, me.name, upi, me.phone)
                                val text = "Hi ${payer.name}, your share for ${view.group.name} is ${Money.format(amount)}. " +
                                    "Please pay me on UPI: $upi\n" + upiUri(upi, me?.name ?: "Me", amount, view.group.name)
                                whatsApp(context, payer.phone, text)
                            }
                        }
                        SoftButton("Mark as received") { if (amount > 0) record() }
                    }
                    else -> PrimaryButton("Mark as paid", enabled = amount > 0 && !work.busy) { record() }
                }
            }
        }
    }
}

// ---- group settings ----

@Composable
fun GroupSettingsScreen(view: GroupView, onGone: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val work = rememberWork()
    val me = view.me
    var name by rememberSaveable { mutableStateOf(view.group.name) }
    var myName by rememberSaveable { mutableStateOf(me?.name.orEmpty()) }
    var myUpi by rememberSaveable { mutableStateOf(me?.upi.orEmpty()) }
    var myPhone by rememberSaveable { mutableStateOf(me?.phone?.let(::showPhone).orEmpty()) }
    var newName by rememberSaveable { mutableStateOf("") }
    var newPhone by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<SMember?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }

    val myChanged = me != null && (myName.trim() != me.name || myUpi.trim() != me.upi || cleanPhone(myPhone) != me.phone)
    val myValid = myName.isNotBlank() && (myUpi.isBlank() || validUpi(myUpi)) && cleanPhone(myPhone) != null

    SubScreen("Group settings", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Problem(work.error)
            if (me != null) Section("Your details") {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(myName, { myName = it.take(40) }, "Your name")
                    UpiField(myUpi, { myUpi = it }, "Your UPI ID")
                    PhoneField(myPhone, { myPhone = it }, "Your phone (optional)")
                    if (myChanged) PrimaryButton("Save my details", enabled = myValid && !work.busy) {
                        work.run { Splits.editMember(me.id, myName.trim(), myUpi.trim(), cleanPhone(myPhone).orEmpty()) }
                    }
                    Muted("Friends pay you at this UPI ID. Only people in this group see it.")
                }
            }

            Section("Invite") {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Line("Invite code", showCode(view.group.code), strong = true)
                    SoftButton("Share invite") { share(context, inviteText(view)) }
                    if (view.isAdmin) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Allow new people to join", style = MaterialTheme.typography.titleSmall)
                                Muted("Turn off once everyone's in.")
                            }
                            Switch(view.group.joiningOpen, { open -> work.run { Splits.setJoining(view.group.id, open) } })
                        }
                        TextButton({ confirm = "code" }) { Text("Make a new code") }
                    }
                }
            }

            if (view.isAdmin) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(name, { name = it.take(40) }, "Group name")
                if (name.isNotBlank() && name.trim() != view.group.name) SoftButton("Save name") { work.run { Splits.rename(view.group.id, name.trim()) } }
            }

            Section("People") {
                view.members.forEachIndexed { index, m ->
                    if (index > 0) InsetDivider(48.dp)
                    val editable = !m.joined
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = editable) { editing = m }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(m.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (m.id == me?.id) "${m.name} (you)" else m.name, style = MaterialTheme.typography.titleSmall)
                            Muted(
                                listOfNotNull(
                                    if (m.joined) "Joined" else "Not joined yet",
                                    "Admin".takeIf { m.isAdmin },
                                    showPhone(m.phone).takeIf { it.isNotEmpty() },
                                ).joinToString(" · "),
                            )
                        }
                        if (editable) Icon(Ic.Edit, "Edit", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                    }
                }
                InsetDivider()
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(newName, { newName = it.take(40) }, "Add someone by name")
                    PhoneField(newPhone, { newPhone = it }, "Their phone (optional)")
                    SoftButton("Add to group") {
                        if (newName.isNotBlank() && cleanPhone(newPhone) != null && !work.busy) work.run {
                            Splits.addMember(view.group.id, newName.trim(), cleanPhone(newPhone).orEmpty())
                            newName = ""
                            newPhone = ""
                        }
                    }
                    Muted("They can join later with the code and pick their name.")
                }
            }

            Column {
                TextButton({ confirm = "leave" }) { Text("Leave group", color = MaterialTheme.colorScheme.error) }
                if (view.isAdmin) TextButton({ confirm = "delete" }) { Text("Delete group for everyone", color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    editing?.let { m ->
        var n by remember(m.id) { mutableStateOf(m.name) }
        var upi by remember(m.id) { mutableStateOf(m.upi) }
        var phone by remember(m.id) { mutableStateOf(showPhone(m.phone)) }
        val canRemove = !view.involved(m.id)
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(m.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NameField(n, { n = it.take(40) }, "Name")
                    PhoneField(phone, { phone = it }, "Phone")
                    UpiField(upi, { upi = it }, "UPI ID (they can change it after joining)")
                    if (canRemove) TextButton({ work.run { Splits.removeMember(m.id) }; editing = null }) {
                        Text("Remove from group", color = MaterialTheme.colorScheme.error)
                    } else Muted("Can't be removed while they're part of bills or payments.")
                }
            },
            confirmButton = {
                TextButton(
                    { work.run { Splits.editMember(m.id, n.trim(), upi.trim(), cleanPhone(phone).orEmpty()) }; editing = null },
                    enabled = n.isNotBlank() && (upi.isBlank() || validUpi(upi)) && cleanPhone(phone) != null,
                ) { Text("Save") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } },
        )
    }

    confirm?.let { what ->
        val (title, body, action) = when (what) {
            "code" -> Triple("Make a new code?", "The old code stops working. People already in the group stay.", "New code")
            "leave" -> Triple(
                "Leave ${view.group.name}?",
                "Your name stays on past bills, but you won't see the group anymore." +
                    if (view.mine != 0L) " You still have ${Money.format(abs(view.mine))} ${if (view.mine > 0) "to get back" else "to pay"} here." else "",
                "Leave",
            )
            else -> Triple("Delete ${view.group.name} for everyone?", "All its bills and payments are removed for every member. This can't be undone.", "Delete")
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = {
                TextButton({
                    confirm = null
                    work.run {
                        when (what) {
                            "code" -> Splits.resetCode(view.group.id)
                            "leave" -> { Splits.leave(view.group.id); onGone() }
                            else -> { Splits.delete(view.group.id); onGone() }
                        }
                    }
                }) { Text(action, color = if (what == "code") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
        )
    }
}
