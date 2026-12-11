package com.runway.app.ui

import androidx.compose.material3.AlertDialog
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
import com.runway.core.Money
import com.runway.core.Weekly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Runs a request, showing its failure as a message and holding the buttons while it works. */
class Work(private val scope: CoroutineScope) {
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
fun rememberWork(): Work {
    val scope = rememberCoroutineScope()
    return remember { Work(scope) }
}

@Composable
fun Problem(text: String?) {
    if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

@Composable
fun SignInFirst(go: (String) -> Unit) {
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
    val job = rememberWork()
    val ready = email.contains('@') && password.length >= 8 && !job.busy
    var forgot by rememberSaveable { mutableStateOf(false) }
    var sent by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }

    SubScreen("Account", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("What goes online") {
                Muted(
                    "GoPo works fully without an account. If you sign in, only these leave your phone, and only when you use them:",
                    Modifier.padding(vertical = 8.dp),
                )
                Line("Split groups", "names, phones, UPI IDs, bills")
                Line("Live status", "the message you choose")
                Line("Ask GoPo", "totals, no names")
                Muted("Your transactions, notes and people never leave this phone.", Modifier.padding(vertical = 8.dp))
            }
            if (Online.signedIn) {
                Panel {
                    Text("Signed in", style = MaterialTheme.typography.titleSmall)
                    Muted(Online.email.orEmpty())
                }
                SoftButton("Sign out") { Online.signOut(); com.runway.app.online.Splits.clear() }
                Problem(job.error)
                Section("Delete account") {
                    Muted(
                        "Removes your account and what you shared online: your place in split groups, your live status and your Ask GoPo count. " +
                            "Groups carry on for the others, and bills you added stay so their sums still add up. " +
                            "Money records on this phone are not touched.",
                        Modifier.padding(vertical = 8.dp),
                    )
                    TextButton({ deleting = true }, enabled = !job.busy) {
                        Text("Delete my account", color = MaterialTheme.colorScheme.error)
                    }
                }
                if (deleting) AlertDialog(
                    onDismissRequest = { deleting = false },
                    title = { Text("Delete your account?") },
                    text = { Text("This can't be undone. You can create a new account later, but your old split groups won't come back.") },
                    confirmButton = {
                        TextButton({
                            deleting = false
                            job.run { Online.deleteAccount(); com.runway.app.online.Splits.clear(); onBack() }
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton({ deleting = false }) { Text("Keep it") } },
                )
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
                TextButton({ forgot = !forgot }) { Text("Forgot your password?") }
                if (forgot) {
                    Muted("Enter your email above. We'll send a link; open it on this phone and GoPo will ask for a new password.")
                    SoftButton(if (sent) "Send the link again" else "Email me a reset link") {
                        if (email.contains('@') && !job.busy) job.run { Online.requestReset(email); sent = true }
                    }
                    if (sent) Muted("If that email has an account, a link is on its way. Check spam too.")
                }
            }
        }
    }
}

/** Opened by the link in a password reset email. */
@Composable
fun NewPasswordScreen(go: (String) -> Unit, onBack: () -> Unit) {
    var password by rememberSaveable { mutableStateOf("") }
    var again by rememberSaveable { mutableStateOf("") }
    val job = rememberWork()
    val ok = password.length >= 8 && password == again && !job.busy
    SubScreen("New password", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!Online.resetPending) {
                Panel {
                    Text("This reset link has expired", style = MaterialTheme.typography.titleSmall)
                    Muted("Ask for a new one from Account, then Forgot your password.", Modifier.padding(bottom = 8.dp))
                    SoftButton("Go to Account") { go("account") }
                }
                return@Column
            }
            Muted("Choose a new password. You'll be signed in with it.")
            OutlinedTextField(
                password, { password = it.take(72) }, Modifier.fillMaxWidth(),
                label = { Text("New password (8 or more characters)") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            OutlinedTextField(
                again, { again = it.take(72) }, Modifier.fillMaxWidth(),
                label = { Text("Type it again") }, singleLine = true, shape = MaterialTheme.shapes.medium,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = again.isNotEmpty() && again != password,
            )
            Problem(job.error)
            PrimaryButton(if (job.busy) "Please wait..." else "Save password", enabled = ok) {
                job.run { Online.finishReset(password); onBack() }
            }
        }
    }
}

// ---- live status ----

@Composable
fun LiveStatusScreen(state: AppState, go: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val job = rememberWork()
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
                    SoftButton("Share code", Modifier.padding(vertical = 8.dp)) {
                        val text = "See how I'm doing in GoPo. Open Settings, Live status, and enter code $code"
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send to"))
                    }
                    TextButton({
                        job.run { Online.rpc("stop_sharing_status", JSONObject()); shownCode = null; notice = "Sharing stopped. The old code no longer works." }
                    }) { Text("Stop sharing", color = MaterialTheme.colorScheme.error) }
                }
                notice?.let { Muted(it, Modifier.padding(bottom = 8.dp)) }
                Muted("The message updates only when you tap Update what they see.", Modifier.padding(bottom = 8.dp))
            }
            Section("See someone else's") {
                NameField(lookup, { lookup = it.uppercase().take(10) }, "Their code")
                SoftButton("See status", Modifier.padding(vertical = 8.dp)) {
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
    val job = rememberWork()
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

    SubScreen("Ask GoPo", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!Online.signedIn) {
                SignInFirst(go)
                return@Column
            }
            Muted("GoPo explains your numbers. The app does the maths; the companion only puts it in words.")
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
