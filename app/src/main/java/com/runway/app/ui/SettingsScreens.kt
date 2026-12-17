package com.runway.app.ui

import java.time.format.DateTimeFormatter
import androidx.compose.material3.AlertDialog
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runway.app.capture.InstalledApp
import com.runway.app.capture.Sources
import com.runway.app.data.AppState
import com.runway.app.data.CaptureRecord
import com.runway.app.online.Online
import com.runway.app.data.MerchantRule
import com.runway.core.Money
import com.runway.core.PaymentParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Self-healing balances: two numbers bring the ledger back in line with reality. */
@Composable
fun CheckInScreen(state: AppState, onSave: (bank: Long, cash: Long) -> Unit, onBack: () -> Unit) {
    val snapshot = state.snapshot ?: return
    var bankText by rememberSaveable { mutableStateOf(Money.plain(snapshot.bank.coerceAtLeast(0))) }
    var cashText by rememberSaveable { mutableStateOf(Money.plain(snapshot.cash.coerceAtLeast(0))) }
    val bank = Money.parse(bankText)
    val cash = Money.parse(cashText)

    SubScreen("Money check", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("What do you really have right now?", style = MaterialTheme.typography.headlineSmall)
            Muted("Check your bank app and wallet. Any difference is recorded, with no judgement.")
            AmountField(bankText, { bankText = it }, "In your bank")
            AmountField(cashText, { cashText = it }, "Cash in hand")
            if (bank != null && cash != null) {
                val gap = bank + cash - snapshot.bank - snapshot.cash
                Panel {
                    Text(
                        when {
                            gap < 0 -> "${Money.format(-gap)} went untracked. It will be recorded now."
                            gap > 0 -> "You have ${Money.format(gap)} more than expected. It will be added."
                            else -> "Everything matches."
                        },
                    )
                }
            }
            PrimaryButton("Save balances", enabled = bank != null && cash != null) { onSave(bank!!, cash!!) }
        }
    }
}

@Composable
fun SettingsScreen(
    state: AppState,
    access: Access,
    unreadCount: Int,
    go: (String) -> Unit,
    onSaveIdentity: (name: String, upi: String) -> Unit,
    onPinned: (Boolean) -> Unit,
    onReleaseSavings: () -> Unit,
    onBack: () -> Unit,
) {
    var editIdentity by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val config = state.config ?: return
    val saved = state.snapshot?.saved ?: 0
    val flush = PaddingValues(0.dp)

    val context = LocalContext.current
    SubScreen("Settings", onBack) { modifier ->
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Margin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Section("Appearance") {
                Segmented(ThemeMode.entries.toList(), Appearance.mode, { it.label }, Modifier.padding(vertical = 8.dp)) {
                    Appearance.set(context, it)
                }
                Muted("Auto follows your phone.", Modifier.padding(bottom = 6.dp))
            }

            Section("Tracking") {
                MenuRow(
                    Ic.Bolt,
                    "Automatic tracking",
                    when {
                        !access.trackingSupported -> "Not in this version"
                        access.tracking -> "On"
                        else -> "Off. Tap to set up"
                    },
                ) { go("tracking") }
                InsetDivider(48.dp)
                MenuRow(Ic.Apps, "Apps GoPo reads", "Add your bank's app") { go("sources") }
                InsetDivider(48.dp)
                MenuRow(Ic.Storefront, "Remembered payees", "Shops filed without asking") { go("payees") }
                if (unreadCount > 0) {
                    InsetDivider(48.dp)
                    MenuRow(Ic.AccountBalance, "Messages not understood", "$unreadCount kept on this phone") { go("unread") }
                }
            }

            Section("Your money") {
                MenuRow(Ic.BarChart, "Your week", "Where the money went") { go("week") }
                InsetDivider(48.dp)
                MenuRow(Ic.Tune, "Your plan", "Essentials, reserve and goal") { go("setup?mode=EDIT") }
                InsetDivider(48.dp)
                MenuRow(Ic.CalendarMonth, "Start a new cycle", "When your money arrives") { go("setup?mode=PAYDAY") }
                InsetDivider(48.dp)
                MenuRow(Ic.AccountBalance, "Import bank history", "From a CSV statement") { go("import") }
                if (saved > 0) {
                    InsetDivider(48.dp)
                    MenuRow(
                        Ic.Savings, "Spend the saved ${Money.format(saved)}", "Also switches saving off",
                        onReleaseSavings,
                    )
                }
                InsetDivider(48.dp)
                MenuRow(
                    Ic.Payments,
                    "Your name and UPI ID",
                    config.myUpiId.ifBlank { "Needed for reminders" },
                ) { editIdentity = true }
            }

            Section("Family") {
                MenuRow(Ic.Group, "Share my status", "How you're doing, with no amounts") { sharing = true }
            }

            Section("Online") {
                MenuRow(Ic.Person, "Account", Online.email ?: "Not signed in. Everything works without it") { go("account") }
                InsetDivider(48.dp)
                MenuRow(Ic.Notifications, "Live status", "Let a parent see how you're doing") { go("livestatus") }
                InsetDivider(48.dp)
                MenuRow(Ic.Bolt, "Ask GoPo", "Plain answers about your numbers") { go("companion") }
            }

            if (access.notifications) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        IconBadge(Ic.Notifications)
                        Column(Modifier.weight(1f)) {
                            Text("Pinned notification", style = MaterialTheme.typography.titleSmall)
                            Muted("Keep today's number in the notification bar")
                        }
                        Switch(config.pinnedNotification, onPinned)
                    }
                }
            }

            if (com.runway.app.online.Online.signedIn) {
                val context = androidx.compose.ui.platform.LocalContext.current
                var alerts by remember { mutableStateOf(com.runway.app.online.SplitWatch.enabled(context)) }
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        IconBadge(Ic.Notifications)
                        Column(Modifier.weight(1f)) {
                            Text("Split alerts", style = MaterialTheme.typography.titleSmall)
                            Muted("Tells you when someone adds, changes or settles a bill that involves you. Checked every 15 minutes or so.")
                        }
                        Switch(alerts, { alerts = it; com.runway.app.online.SplitWatch.setEnabled(context, it) })
                    }
                }
            }

            Muted(
                "Version 0.31.0. Your records stay on this phone and are not backed up. Uninstalling erases them. The internet is used only if you sign in.",
                Modifier.padding(vertical = 8.dp),
            )
        }
    }

    if (sharing) {
        val message = statusMessage(state)
        AlertDialog(
            onDismissRequest = { sharing = false },
            title = { Text("This is all they get") },
            text = { Text(message) },
            confirmButton = {
                TextButton({
                    sharing = false
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                    context.startActivity(Intent.createChooser(send, "Share with"))
                }) { Text("Share") }
            },
            dismissButton = { TextButton({ sharing = false }) { Text("Cancel") } },
        )
    }

    if (editIdentity) {
        IdentityDialog(config, onDismiss = { editIdentity = false }) { name, upi ->
            onSaveIdentity(name, upi)
            editIdentity = false
        }
    }
}

/** A summary for family: whether the money will last, and nothing about what it was spent on. */
fun statusMessage(state: AppState): String {
    val day = DateTimeFormatter.ofPattern("d MMM")
    val snapshot = state.snapshot ?: return "No status yet."
    val runway = state.runway
    val config = state.config
    val status = if (runway != null) {
        val until = runway.until
        when {
            runway.available <= 0 -> "I've run short."
            until == null -> "I'm okay for now."
            else -> "My money should last until about ${until.format(day)}."
        }
    } else {
        val payday = config?.payday?.takeIf { it.isAfter(state.today) }
        val next = if (payday != null) " My next money is due on ${payday.format(day)}." else ""
        when {
            snapshot.safeToSpend < 0 -> "I'm short for what I still have to pay.$next"
            snapshot.leftToday < 0 -> "I went over my budget today, but my essentials are covered.$next"
            else -> "I'm on track.$next"
        }
    }
    return "My money check, ${state.today.format(day)}: $status (from GoPo)"
}

/** Lets the user add a bank app that GoPo does not know about. */
@Composable
fun SourcesScreen(sources: Sources, added: Set<String>, onBack: () -> Unit) {
    // Listing apps takes a moment, so it happens off the main thread.
    val apps by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.Default) { sources.installedApps() }
    }
    var query by rememberSaveable { mutableStateOf("") }

    SubScreen("Apps GoPo reads", onBack) { modifier ->
        val list = apps.orEmpty()
            .filter { PaymentParser.kindOf(it.packageName) == null && it.label.contains(query, ignoreCase = true) }
            .sortedByDescending { it.packageName in added }
        LazyColumn(modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(horizontal = Margin, vertical = 16.dp)) {
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Muted("GPay, PhonePe, Paytm, BHIM and your SMS app are always read. Switch on your bank's app if it sends payment alerts. Choose only money apps.")
                    NameField(query, { query = it }, "Search apps")
                }
            }
            if (apps == null) item(key = "loading") { Muted("Loading…", Modifier.padding(16.dp)) }
            items(list, key = { it.packageName }) { app ->
                Panel(Modifier.padding(top = 8.dp).animateItem()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(app.label, Modifier.weight(1f))
                        Switch(app.packageName in added, { sources.set(app.packageName, it) })
                    }
                }
            }
        }
    }
}

@Composable
fun PayeesScreen(rules: List<MerchantRule>, onForget: (String) -> Unit, onBack: () -> Unit) {
    SubScreen("Remembered payees", onBack) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "intro") { Muted("Payments to these are filed without asking. Forget one to be asked again.") }
            if (rules.isEmpty()) item(key = "empty") {
                EmptyState(Ic.Storefront, "Nobody yet", "Confirm a captured payment and the payee is remembered.")
            }
            items(rules, key = { it.key }) { rule ->
                Panel(Modifier.animateItem()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.key, style = MaterialTheme.typography.titleSmall)
                            Muted(rule.category)
                        }
                        TextButton({ onForget(rule.key) }) { Text("Forget") }
                    }
                }
            }
        }
    }
}

@Composable
fun UnreadScreen(unread: List<CaptureRecord>, onClear: () -> Unit, onBack: () -> Unit) {
    SubScreen(
        "Not understood",
        onBack,
        actions = { if (unread.isNotEmpty()) TextButton(onClear) { Text("Clear") } },
    ) { modifier ->
        LazyColumn(
            modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Margin, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "intro") {
                Muted("These mentioned money but weren't read as payments. Long-press to copy one when reporting it, and remove personal details first.")
            }
            items(unread, key = { it.id }) { record ->
                Panel { SelectionContainer { Text(record.unreadText.orEmpty(), style = MaterialTheme.typography.bodySmall) } }
            }
        }
    }
}
