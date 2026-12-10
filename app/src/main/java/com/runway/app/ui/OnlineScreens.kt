package com.runway.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.online.Failure
import com.runway.app.online.Online
import com.runway.core.Kitty
import com.runway.core.KittyExpense
import com.runway.core.KittyPayment
import com.runway.core.Money
import com.runway.core.Weekly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Runs a request, showing its failure as a message and holding the buttons while it works. */
private class Job(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: Failure) {
                error = e.message
            } catch (e: Exception) {
                error = "Something went wrong. Try again."
            } finally {
                busy = false
            }
        }
    }
}

@Composable
private fun rememberJob(): Job {
    val scope = rememberCoroutineScope()
    return remember { Job(scope) }
}

@Composable
private fun Problem(text: String?) {
    if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun SignInFirst(go: (String) -> Unit) {
    Panel {
        Text("Sign in to use this", style = MaterialTheme.typography.titleSmall)
        Muted("It needs an account so only the right people can see it.", Modifier.padding(bottom = 8.dp))
        SoftButton("Sign in or create account") { go("account") }
    }
}

// ---- account ----

@Composable
fun AccountScreen(onBack: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val job = rememberJob()
    val ready = email.contains('@') && password.length >= 8 && !job.busy

    SubScreen("Account", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("What goes online") {
                Muted(
                    "Tuckday works fully without an account. If you sign in, only these leave your phone, and only when you use them:",
                    Modifier.padding(vertical = 8.dp),
                )
                Line("Live split", "names and costs you add")
                Line("Live status", "the message you choose")
                Line("Ask Tuckday", "totals, no names")
                Muted("Your transactions, notes and people never leave this phone.", Modifier.padding(vertical = 8.dp))
            }
            if (Online.signedIn) {
                Panel {
                    Text("Signed in", style = MaterialTheme.typography.titleSmall)
                    Muted(Online.email.orEmpty())
                }
                SoftButton("Sign out") { Online.signOut() }
            } else {
                OutlinedTextField(
                    email, { email = it.trim().take(120) }, Modifier.fillMaxWidth(),
                    label = { Text("Email") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    password, { password = it.take(72) }, Modifier.fillMaxWidth(),
                    label = { Text("Password (8 or more characters)") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Problem(job.error)
                PrimaryButton(if (job.busy) "Please wait..." else "Sign in", enabled = ready) {
                    job.run { Online.signIn(email, password); onBack() }
                }
                SoftButton("Create account") {
                    if (ready) job.run { Online.signUp(email, password); onBack() }
                }
                Muted("There is no password reset yet, so keep your password safe.")
            }
        }
    }
}

// ---- live kitty ----

private data class LiveKitty(val id: String, val name: String, val code: String)
private data class LivePay(val id: String, val from: String, val to: String, val amount: Long, val mine: Boolean)
private data class LiveCost(val id: String, val what: String, val amount: Long, val paidBy: String, val between: List<String>)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONArray.strings() = (0 until length()).map { getString(it) }

@Composable
fun LiveKittyScreen(myName: String, go: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val job = rememberJob()
    var kitties by remember { mutableStateOf<List<LiveKitty>?>(null) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var names by remember { mutableStateOf(mapOf<String, String>()) }
    var costs by remember { mutableStateOf(listOf<LiveCost>()) }
    var upis by remember { mutableStateOf(mapOf<String, String>()) }
    var pays by remember { mutableStateOf(listOf<LivePay>()) }
    val mePrefs = remember { context.getSharedPreferences("kitty_me", android.content.Context.MODE_PRIVATE) }
    var myUpi by rememberSaveable { mutableStateOf(mePrefs.getString("upi", "").orEmpty()) }
    var reload by remember { mutableIntStateOf(0) }

    var myNameField by rememberSaveable { mutableStateOf(myName) }
    var newName by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var what by rememberSaveable { mutableStateOf("") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var payer by rememberSaveable { mutableStateOf("") }
    var leftOut by rememberSaveable { mutableStateOf(listOf<String>()) }

    LaunchedEffect(Online.signedIn, reload, open) {
        if (!Online.signedIn) return@LaunchedEffect
        job.run {
            kitties = Online.rows("kitties?select=id,name,code&order=created_at.desc").objects()
                .map { LiveKitty(it.getString("id"), it.getString("name"), it.getString("code")) }
            val id = open
            if (id != null) {
                val members = Online.rows("kitty_members?select=user_id,name,upi&kitty_id=eq.$id").objects()
                names = members.associate { it.getString("user_id") to it.getString("name") }
                upis = members.filter { it.optString("upi").isNotBlank() }.associate { it.getString("user_id") to it.getString("upi") }
                pays = Online.rows("kitty_settlements?select=id,from_user,to_user,amount,created_by&kitty_id=eq.$id&order=created_at.asc").objects()
                    .map { LivePay(it.getString("id"), it.getString("from_user"), it.getString("to_user"), it.getLong("amount"), it.getString("created_by") == Online.userId) }
                costs = Online.rows("kitty_expenses?select=id,what,amount,paid_by,split_between&kitty_id=eq.$id&order=created_at.asc").objects()
                    .map { LiveCost(it.getString("id"), it.getString("what"), it.getLong("amount"), it.getString("paid_by"), it.getJSONArray("split_between").strings()) }
            }
        }
    }

    val selected = kitties?.firstOrNull { it.id == open }
    SubScreen(selected?.name ?: "Groups", { if (open != null) open = null else onBack() }) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!Online.signedIn) {
                SignInFirst(go)
                SoftButton("Split on this phone only (no sign-in)") { go("kitty") }
                return@Column
            }
            Problem(job.error)
            val label = myNameField.trim()

            if (selected == null) {
                Section("About you") {
                    NameField(myNameField, { myNameField = it }, "Name your friends see")
                    NameField(myUpi, { myUpi = it.trim(); mePrefs.edit().putString("upi", myUpi).apply() }, "Your UPI ID, like name@bank (so friends can pay you)")
                }
                Section("Create a group") {
                    NameField(newName, { newName = it }, "Group name, like Goa trip")
                    PrimaryButton("Create group", Modifier.padding(vertical = 8.dp), enabled = newName.isNotBlank() && label.isNotEmpty() && !job.busy) {
                        job.run {
                            val made = JSONObject(Online.rpc("create_kitty", JSONObject().put("kitty_name", newName).put("my_name", label)))
                            newName = ""
                            open = made.getString("id")
                            if (myUpi.isNotEmpty()) Online.rpc("set_my_upi", JSONObject().put("k", open).put("my_upi", myUpi))
                        }
                    }
                }
                Section("Join a group") {
                    NameField(code, { code = it.uppercase().take(8) }, "Group code")
                    SoftButton("Join", Modifier.padding(vertical = 8.dp)) {
                        if (code.length >= 6 && label.isNotEmpty() && !job.busy) job.run {
                            val joined = JSONObject(Online.rpc("join_kitty", JSONObject().put("kitty_code", code).put("my_name", label)))
                            code = ""
                            open = joined.getString("id")
                            if (myUpi.isNotEmpty()) Online.rpc("set_my_upi", JSONObject().put("k", open).put("my_upi", myUpi))
                        }
                    }
                    if (label.isEmpty()) Muted("Enter your name above first.")
                }
                val list = kitties.orEmpty()
                if (list.isNotEmpty()) Section("Your groups") {
                    list.forEach { MenuRow(Ic.Group, it.name, "Code ${it.code}") { open = it.id } }
                }
            } else {
                val ids = names.keys.toList()
                val paidBy = payer.takeIf { it in ids } ?: Online.userId.takeIf { it in ids } ?: ids.firstOrNull().orEmpty()
                val between = ids.filter { it !in leftOut }
                val amount = Money.parse(amountText)?.takeIf { it > 0 }
                val expenses = costs.map { KittyExpense(it.what, it.amount, it.paidBy, it.between) }
                val payments = pays.map { KittyPayment(it.from, it.to, it.amount) }
                val transfers = Kitty.settle(ids, expenses, payments)
                val me = Online.userId
                fun nameOf(id: String) = names[id] ?: "Someone"

                Section("Invite friends") {
                    Line("Group code", selected.code, strong = true)
                    Muted("Friends enter this code under Join a group.", Modifier.padding(bottom = 8.dp))
                    SoftButton("Share code", Modifier.padding(bottom = 8.dp)) {
                        val text = "Join my Tuckday group \"${selected.name}\" with code ${selected.code}"
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share with"))
                    }
                }
                Section("Who's in") { Text(ids.joinToString(", ") { nameOf(it) }, Modifier.padding(vertical = 8.dp)) }
                Section("Your UPI ID") {
                    NameField(myUpi, { myUpi = it.trim(); mePrefs.edit().putString("upi", myUpi).apply() }, "name@bank")
                    Muted(if (upis[me] == null) "Friends can't pay you from the app until you save this." else "Saved: ${upis[me]}", Modifier.padding(vertical = 4.dp))
                    SoftButton("Save UPI ID", Modifier.padding(bottom = 8.dp)) {
                        job.run { Online.rpc("set_my_upi", JSONObject().put("k", selected.id).put("my_upi", myUpi)); reload++ }
                    }
                }

                if (ids.size >= 2) Section("Add a cost") {
                    NameField(what, { what = it }, "What for")
                    AmountField(amountText, { amountText = it }, "Amount")
                    Muted("Paid by", Modifier.padding(top = 10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ids.forEach { id -> Chip(nameOf(id), id == paidBy) { payer = id } }
                    }
                    Muted("Split between", Modifier.padding(top = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ids.forEach { id -> Chip(nameOf(id), id !in leftOut) { leftOut = if (id in leftOut) leftOut - id else leftOut + id } }
                    }
                    PrimaryButton("Add cost", Modifier.padding(vertical = 8.dp), enabled = amount != null && between.isNotEmpty() && !job.busy) {
                        job.run {
                            Online.rpc(
                                "add_kitty_expense",
                                JSONObject().put("k", selected.id).put("what_for", what.trim().ifEmpty { "Shared cost" })
                                    .put("amt", amount!!).put("payer", paidBy).put("between_ids", JSONArray(between)),
                            )
                            what = ""
                            amountText = ""
                            leftOut = emptyList()
                            reload++
                        }
                    }
                } else Muted("Costs can be added once a second person joins.")

                fun record(from: String, to: String, amount: Long) = job.run {
                    Online.rpc("record_settlement", JSONObject().put("k", selected.id).put("from_id", from).put("to_id", to).put("amt", amount))
                    reload++
                }
                if (costs.isNotEmpty()) {
                    Section("To settle up") {
                        if (transfers.isEmpty()) Line("Everyone is even", "")
                        transfers.forEach { t ->
                            Line("${nameOf(t.from)} pays ${nameOf(t.to)}", Money.format(t.amount))
                            if (t.from == me) {
                                val upi = upis[t.to]
                                if (upi != null) {
                                    val uri = "upi://pay?pa=${Uri.encode(upi)}&pn=${Uri.encode(nameOf(t.to))}&am=${Money.plain(t.amount)}&cu=INR&tn=${Uri.encode("Tuckday " + selected.name)}"
                                    PrimaryButton("Pay ${Money.format(t.amount)} with UPI app", Modifier.padding(vertical = 4.dp)) {
                                        go("pay?code=${Uri.encode(uri)}&kitty=${selected.id}&to=${t.to}&from=${t.from}")
                                    }
                                } else Muted("${nameOf(t.to)} hasn't added a UPI ID yet.")
                                SoftButton("Mark paid (cash or other)", Modifier.padding(bottom = 8.dp)) { if (!job.busy) record(t.from, t.to, t.amount) }
                            } else if (t.to == me) {
                                SoftButton("Mark received", Modifier.padding(vertical = 4.dp)) { if (!job.busy) record(t.from, t.to, t.amount) }
                            }
                        }
                    }
                    if (pays.isNotEmpty()) Section("Settled") {
                        pays.reversed().forEach { p ->
                            Line("${nameOf(p.from)} paid ${nameOf(p.to)}", Money.format(p.amount))
                            if (p.mine) TextButton({ job.run { Online.rpc("remove_settlement", JSONObject().put("sid", p.id)); reload++ } }) { Text("Undo") }
                        }
                    }
                    Section("Costs") {
                        costs.reversed().forEach { cost ->
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Line(cost.what, Money.format(cost.amount))
                                Muted("${nameOf(cost.paidBy)} paid · split between ${cost.between.joinToString(", ") { nameOf(it) }}")
                                TextButton({ job.run { Online.rpc("remove_kitty_expense", JSONObject().put("expense", cost.id)); reload++ } }) { Text("Remove") }
                            }
                        }
                    }
                }
                SoftButton("Refresh") { reload++ }
            }
        }
    }
}

// ---- live status ----

@Composable
fun LiveStatusScreen(state: AppState, go: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val job = rememberJob()
    val message = statusMessage(state)
    var shownCode by rememberSaveable { mutableStateOf<String?>(null) }
    var lookup by rememberSaveable { mutableStateOf("") }
    var found by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    SubScreen("Live status", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!Online.signedIn) {
                SignInFirst(go)
                return@Column
            }
            Problem(job.error)
            Section("Share mine") {
                Text(message, Modifier.padding(vertical = 8.dp))
                Muted("This one message is all a parent can see. No amounts, no transactions.", Modifier.padding(bottom = 8.dp))
                PrimaryButton(if (shownCode == null) "Start sharing" else "Update what they see", Modifier.padding(bottom = 8.dp), enabled = !job.busy) {
                    job.run { shownCode = Online.rpc("publish_status", JSONObject().put("msg", message)).trim('"') }
                }
                shownCode?.let { code ->
                    Line("Their code", code, strong = true)
                    SoftButton("Send code", Modifier.padding(vertical = 8.dp)) {
                        val text = "See how I'm doing in Tuckday. Open Settings, Live status, and enter code $code"
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send to"))
                    }
                    SoftButton("Stop sharing", Modifier.padding(bottom = 8.dp)) {
                        job.run { Online.rpc("stop_sharing_status", JSONObject()); shownCode = null; notice = "Sharing stopped. The old code no longer works." }
                    }
                }
                notice?.let { Muted(it, Modifier.padding(bottom = 8.dp)) }
                Muted("The message updates only when you tap Update.", Modifier.padding(bottom = 8.dp))
            }
            Section("See someone else's") {
                NameField(lookup, { lookup = it.uppercase().take(10) }, "Their code")
                SoftButton("Look up", Modifier.padding(vertical = 8.dp)) {
                    if (lookup.length >= 6 && !job.busy) job.run {
                        val rows = JSONArray(Online.rpc("view_status", JSONObject().put("share_code", lookup)))
                        found = if (rows.length() == 0) "No one is sharing with that code." else {
                            val row = rows.getJSONObject(0)
                            row.getString("message") + "\n\nUpdated " + java.time.Duration.between(java.time.OffsetDateTime.parse(row.getString("updated_at")).toInstant(), Instant.now()).toHours() + " hours ago."
                        }
                    }
                }
                found?.let { Text(it, Modifier.padding(bottom = 8.dp)) }
            }
        }
    }
}

// ---- companion ----

/** What the companion is told: figures the app has worked out. No names, notes or single transactions. */
fun companionSummary(state: AppState): String {
    val s = state.snapshot ?: return "No data yet."
    val week = state.weeklyReview()
    return buildString {
        appendLine("Today's spending allowance: ${Money.format(s.todayAllowance)}; spent today: ${Money.format(s.spentToday)}; left today: ${Money.format(s.leftToday)}")
        appendLine("Days until next payday: ${s.daysLeft}; flexible money for the rest of the cycle: ${Money.format(s.safeToSpend.coerceAtLeast(0))}")
        appendLine("Kept aside for essentials: ${Money.format(s.reserved)}; emergency reserve: ${Money.format(s.emergency)}")
        appendLine("Total in bank and cash: ${Money.format(s.bank + s.cash)}")
        appendLine("Friends owe the person: ${Money.format(s.receivable)}; the person owes: ${Money.format(s.owing)}")
        appendLine("Last 7 days spent: ${Money.format(week.spent)}; the 7 days before: ${Money.format(week.previousSpent)}")
        week.categories.take(5).forEach { appendLine("Category ${it.name}: ${Money.format(it.amount)} (before: ${Money.format(it.previous)})") }
        appendLine("Small spends under ₹100 in the last week: ${week.smallCount}, totalling ${Money.format(week.smallTotal)}")
    }
}

@Composable
fun CompanionScreen(state: AppState, go: (String) -> Unit, onBack: () -> Unit) {
    val job = rememberJob()
    var question by rememberSaveable { mutableStateOf("") }
    var answer by rememberSaveable { mutableStateOf<String?>(null) }
    var asked by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }

    fun ask(text: String) {
        val q = text.trim()
        if (q.isEmpty() || job.busy) return
        asked = q
        job.run { answer = Online.ask(q, companionSummary(state)) }
    }

    SubScreen("Ask Tuckday", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!Online.signedIn) {
                SignInFirst(go)
                return@Column
            }
            Muted("Tuckday explains your numbers. The app does the maths; the companion only puts it in words.")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("How am I doing this week?", "Where is my money going?", "Why is today's number what it is?").forEach {
                    Chip(it, false) { question = it; ask(it) }
                }
            }
            NameField(question, { question = it.take(300) }, "Ask something")
            PrimaryButton(if (job.busy) "Thinking..." else "Ask", enabled = question.isNotBlank() && !job.busy) { ask(question) }
            Problem(job.error)
            answer?.let {
                Section(asked.take(60)) { Text(it, Modifier.padding(vertical = 10.dp)) }
            }
            TextButton({ checking = !checking }) { Text(if (checking) "Hide what is sent" else "See what is sent") }
            if (checking) Panel { Text(companionSummary(state), style = MaterialTheme.typography.bodySmall) }
            Muted("Answers are AI-written and can be wrong. 20 questions a day.")
        }
    }
}
