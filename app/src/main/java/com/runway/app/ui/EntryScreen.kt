package com.runway.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.runway.app.data.AppState
import com.runway.app.data.Txn
import com.runway.core.Entry
import com.runway.core.Ledger
import com.runway.core.Lending
import com.runway.core.Money
import com.runway.core.QuickEntry
import com.runway.core.QuickItem
import com.runway.core.TxnType
import com.runway.core.Wallet
import kotlin.math.abs

private val entryTypes = listOf(
    TxnType.EXPENSE to "Spent",
    TxnType.INCOME to "Received",
    TxnType.LEND to "Lent",
    TxnType.REPAYMENT to "Got back",
    TxnType.BORROW to "Borrowed",
    TxnType.PAYBACK to "Paid back",
    TxnType.TRANSFER to "Moved",
)

/** Types that are about one particular person. */
private val withPerson = setOf(TxnType.LEND, TxnType.REPAYMENT, TxnType.BORROW, TxnType.PAYBACK)

private val cashWord = Regex("""\bcash\b""", RegexOption.IGNORE_CASE)
private val hasWords = Regex("[A-Za-z]")

/**
 * Adds a new transaction, or edits and confirms [existing].
 * The one field takes a plain amount or words ("40 chai, 60 auto cash"), typed or spoken.
 * Words fill in the details below; several entries at once are checked and saved together.
 */
@Composable
fun EntryScreen(
    state: AppState,
    existing: Txn?,
    startType: TxnType,
    startPerson: Long?,
    startAmount: Long = 0,
    startNote: String = "",
    startEssential: Long = 0,
    startCategory: String? = null,
    startListening: Boolean = false,
    onSave: (Txn, newPerson: String?) -> Unit,
    onSaveMany: (List<Pair<Txn, String?>>) -> Unit = {},
    onDelete: (Txn) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var type by rememberSaveable { mutableStateOf(existing?.type ?: startType) }
    var text by rememberSaveable {
        mutableStateOf(
            existing?.let { Money.plain(abs(it.amount)) }
                // Coming from a friend's "Got back": fill in what they owe.
                ?: startPerson?.takeIf { startType == TxnType.REPAYMENT }?.let { state.owed[it] }?.let(Money::plain)
                ?: startPerson?.takeIf { startType == TxnType.PAYBACK }?.let { state.debts[it] }?.let(Money::plain)
                ?: startAmount.takeIf { it > 0 }?.let(Money::plain)
                ?: "",
        )
    }
    var wallet by rememberSaveable { mutableStateOf(existing?.wallet ?: Wallet.BANK) }
    var category by rememberSaveable { mutableStateOf(existing?.category?.takeIf { it in categoryNames } ?: startCategory) }
    var essential by rememberSaveable { mutableLongStateOf(existing?.commitmentId ?: startEssential) }
    var source by rememberSaveable {
        mutableStateOf(
            when {
                existing?.fromReserve == true -> MoneySource.RESERVE
                existing?.fromSaved == true -> MoneySource.SAVED
                else -> MoneySource.LIMIT
            },
        )
    }
    var confirmReserve by remember { mutableStateOf(false) }
    var person by rememberSaveable { mutableLongStateOf(existing?.personId ?: startPerson ?: 0L) }
    var newName by rememberSaveable { mutableStateOf("") }
    var dueDay by rememberSaveable { mutableStateOf(existing?.dueDay) }
    var note by rememberSaveable { mutableStateOf(existing?.note ?: startNote) }
    // What the words set, so deleting the words undoes it.
    var typeByText by rememberSaveable { mutableStateOf(false) }
    var walletByText by rememberSaveable { mutableStateOf(false) }
    var noteByText by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }

    // Starting balances and corrections can be deleted but not turned into something else.
    val fixed = existing?.type == TxnType.OPENING || existing?.type == TxnType.ADJUSTMENT
    val parsed = remember(text) { QuickEntry.parse(text) }
    // Several entries at once only make sense for a fresh, open-ended entry.
    val many = parsed.size > 1 && existing == null && startPerson == null
    val batch = if (many) parsed.map { ready(it, state) } else emptyList()
    val amount = when {
        parsed.size == 1 -> parsed[0].amount
        else -> Money.parse(text.trim()) ?: 0
    }
    val personOk = when (type) {
        TxnType.LEND, TxnType.BORROW -> person > 0 || newName.isNotBlank()
        TxnType.REPAYMENT, TxnType.PAYBACK -> person > 0
        else -> true
    }

    fun read(value: String) {
        if (value.length > 300) return
        text = value
        val item = QuickEntry.parse(value).singleOrNull() ?: return
        if (!hasWords.containsMatchIn(value)) return
        val found = ready(item, state)
        if (startPerson == null && existing == null) {
            if (found.txn.type != TxnType.EXPENSE) {
                type = found.txn.type
                typeByText = true
            } else if (typeByText) {
                type = startType
                typeByText = false
            }
        }
        if (type == TxnType.EXPENSE) found.txn.category?.takeIf { it != "Other" }?.let { category = it }
        if (cashWord.containsMatchIn(value)) {
            wallet = Wallet.CASH
            walletByText = true
        } else if (walletByText) {
            wallet = Wallet.BANK
            walletByText = false
        }
        if (found.txn.note.isNotBlank()) {
            note = found.txn.note
            noteByText = true
        } else if (noteByText) {
            note = ""
            noteByText = false
        }
        if (type in withPerson && startPerson == null) {
            found.txn.personId?.let { person = it; newName = "" }
            found.newPerson?.let { newName = it; person = 0 }
        }
    }

    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!heard.isNullOrBlank()) read(if (text.isBlank() || !hasWords.containsMatchIn(text)) heard else "$text, $heard")
        }
    }
    fun speak() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say something like: 40 chai")
        try {
            listen.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "This phone has no voice typing app. Use the keyboard's mic instead.", Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(Unit) {
        when {
            startListening -> speak()
            existing == null && text.isEmpty() -> runCatching { field.requestFocus() }
        }
    }

    fun save() {
        val needsPerson = type in withPerson
        val base = existing ?: Txn(type = type, amount = amount)
        onSave(
            base.copy(
                type = type,
                amount = amount,
                wallet = wallet,
                category = when (type) {
                    TxnType.EXPENSE -> category ?: "Other"
                    TxnType.INCOME -> "Income"
                    else -> null
                },
                commitmentId = essential.takeIf { type == TxnType.EXPENSE && it > 0 },
                fromSaved = source == MoneySource.SAVED && type == TxnType.EXPENSE && essential == 0L,
                fromReserve = source == MoneySource.RESERVE && type == TxnType.EXPENSE && essential == 0L,
                personId = person.takeIf { needsPerson && it > 0 },
                note = note.trim(),
                dueDay = dueDay.takeIf { type == TxnType.LEND || type == TxnType.BORROW },
            ),
            newName.takeIf { (type == TxnType.LEND || type == TxnType.BORROW) && person == 0L },
        )
    }

    val title = when {
        existing == null -> "Add entry"
        existing.needsReview -> "What was this?"
        else -> "Edit entry"
    }
    SubScreen(
        title,
        onBack,
        actions = {
            if (existing != null) ToolButton(Ic.DeleteOutline, "Delete") { confirmDelete = true }
        },
    ) { modifier ->
        Column(modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Margin),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!fixed && startPerson == null && existing == null) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        entryTypes.forEach { (value, label) ->
                            Pill(typeIcon(value), label, type == value) {
                                type = value
                                typeByText = false
                                if (value !in withPerson) person = 0
                            }
                        }
                    }
                }

                AmountInput(
                    text = text,
                    onText = ::read,
                    enabled = !fixed,
                    words = existing == null && startPerson == null,
                    focus = field,
                    onDone = { focus.clearFocus() },
                    onSpeak = ::speak,
                )

                if (many) {
                    Section("${batch.size} entries") {
                        batch.forEachIndexed { index, entry ->
                            if (index > 0) InsetDivider()
                            Column(Modifier.padding(vertical = 8.dp)) {
                                Line(entry.title, Money.format(entry.txn.amount), strong = true)
                                if (entry.detail.isNotEmpty()) Muted(entry.detail)
                                entry.problem?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    Muted("Separate entries with a comma or a new line. Each needs an amount, and a name for lending or borrowing.")
                } else {
                    if (!fixed && (existing != null || startPerson != null)) {
                        // Editing, or a flow that already knows the person: the kind of entry still shows, small.
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            entryTypes.filter { startPerson == null || it.first in withPerson }.forEach { (value, label) ->
                                Pill(typeIcon(value), label, type == value) {
                                    type = value
                                    if (value !in withPerson) person = 0
                                }
                            }
                        }
                    }
                    EntryDetails(
                        state = state,
                        existing = existing,
                        fixed = fixed,
                        type = type,
                        amount = amount,
                        wallet = wallet,
                        onWallet = { wallet = it; walletByText = false },
                        category = category,
                        onCategory = { category = it },
                        essential = essential,
                        onEssential = { essential = it; if (it > 0) source = MoneySource.LIMIT },
                        source = source,
                        onSource = { source = it; if (it != MoneySource.LIMIT) essential = 0 },
                        person = person,
                        newName = newName,
                        onPerson = { id, name -> person = id; newName = name },
                        onAmount = { text = it },
                        dueDay = dueDay,
                        onDueDay = { dueDay = it },
                        onRepayment = { id -> type = TxnType.REPAYMENT; person = id },
                    )
                    if (!fixed) NameField(note, { note = it; noteByText = false }, "Note (optional)", Modifier.padding(bottom = 12.dp))
                }
            }

            if (!fixed) {
                if (many) {
                    val savable = batch.filter { it.problem == null }
                    PrimaryButton(
                        "Save ${batch.size} entries",
                        Modifier.padding(horizontal = Margin, vertical = 12.dp),
                        enabled = savable.isNotEmpty() && savable.size == batch.size,
                    ) { onSaveMany(savable.map { it.txn to it.newPerson }) }
                } else {
                    PrimaryButton(
                        if (existing?.needsReview == true) "Confirm entry" else if (existing != null) "Save changes" else "Save entry",
                        Modifier.padding(horizontal = Margin, vertical = 12.dp),
                        enabled = amount > 0 && personOk,
                        // The reserve is safety money, so using it takes a second, deliberate tap.
                        onClick = {
                            if (source == MoneySource.RESERVE && type == TxnType.EXPENSE && essential == 0L && existing?.fromReserve != true) {
                                confirmReserve = true
                            } else {
                                save()
                            }
                        },
                    )
                }
            }
        }
    }

    if (confirmReserve) {
        val left = state.reserveFor(existing)
        val taken = minOf(amount, left)
        AlertDialog(
            onDismissRequest = { confirmReserve = false },
            title = { Text("Use your emergency reserve?") },
            text = {
                Text(
                    "${Money.format(taken)} comes out of the ${Money.format(left)} you have in reserve" +
                        (if (amount > left) ", and ${Money.format(amount - left)} counts against today" else "") +
                        ". It stays that way until you set the reserve again at your next payday, so use it only if this can't wait.",
                )
            },
            confirmButton = { TextButton({ confirmReserve = false; save() }) { Text("Use reserve") } },
            dismissButton = { TextButton({ confirmReserve = false }) { Text("Go back") } },
        )
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this entry?") },
            text = { Text("Your balances will change as if it never happened.") },
            confirmButton = {
                TextButton({ confirmDelete = false; onDelete(existing) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Keep") } },
        )
    }
}

/** The one field: a big amount, or words that are read as they are typed. */
@Composable
private fun AmountInput(
    text: String,
    onText: (String) -> Unit,
    enabled: Boolean,
    words: Boolean,
    focus: FocusRequester,
    onDone: () -> Unit,
    onSpeak: () -> Unit,
) {
    val sentence = hasWords.containsMatchIn(text)
    val style = if (sentence) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayMedium
    Column(Modifier.fillMaxWidth().group().padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "₹",
                Modifier.padding(end = 6.dp),
                style = style,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text("0", style = style, color = MaterialTheme.colorScheme.outline)
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    enabled = enabled,
                    textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = if (words) androidx.compose.ui.text.input.KeyboardType.Text
                        else androidx.compose.ui.text.input.KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { onDone() }),
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            if (words && enabled) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(pocket.brand).clickable(onClickLabel = "Say it", onClick = onSpeak),
                    contentAlignment = Alignment.Center,
                ) { Icon(Ic.Mic, "Say it", Modifier.size(24.dp), tint = pocket.onBrand) }
            }
        }
        if (words && enabled) {
            Muted(
                if (sentence) "Read as you type. Add more with a comma." else "Type an amount, or words like 40 chai, 60 auto cash",
                Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** A small choice with an icon. */
@Composable
internal fun Pill(icon: ImageVector?, label: String, selected: Boolean, tint: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Row(
        Modifier.height(40.dp)
            .clip(shape)
            .background(if (selected) tint.copy(alpha = if (pocket.dark) 0.22f else 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, if (selected) tint else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Everything under the amount for a single entry. */
@Composable
private fun EntryDetails(
    state: AppState,
    existing: Txn?,
    fixed: Boolean,
    type: TxnType,
    amount: Long,
    wallet: Wallet,
    onWallet: (Wallet) -> Unit,
    category: String?,
    onCategory: (String) -> Unit,
    essential: Long,
    onEssential: (Long) -> Unit,
    source: MoneySource,
    onSource: (MoneySource) -> Unit,
    person: Long,
    newName: String,
    onPerson: (Long, String) -> Unit,
    onAmount: (String) -> Unit,
    dueDay: Long?,
    onDueDay: (Long?) -> Unit,
    onRepayment: (Long) -> Unit,
) {
    if (!fixed) {
        if (type == TxnType.EXPENSE) {
            SectionTitle("Category")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                categoryNames.forEach { name ->
                    Pill(categoryIcon(name), name, name == category, categoryColor(name)) { onCategory(name) }
                }
            }
        }
        SectionTitle(if (type == TxnType.TRANSFER) "Direction" else "Paid with")
        Segmented(
            Wallet.entries.toList(), wallet,
            label = {
                when {
                    type != TxnType.TRANSFER -> walletName(it)
                    it == Wallet.BANK -> "Bank → Cash"
                    else -> "Cash → Bank"
                }
            },
        ) { onWallet(it) }
    }

    if (type == TxnType.LEND && existing == null && amount > 0) {
        // A typed name that matches someone already listed gets the same history.
        val friend = person.takeIf { it > 0 }
            ?: state.people.firstOrNull { it.name.equals(newName.trim(), ignoreCase = true) }?.id
            ?: 0L
        LendImpact(state, amount, wallet, friend)
    }
    if (type == TxnType.BORROW && existing == null) {
        Panel(Modifier.padding(top = 8.dp)) {
            Text("Borrowed money is kept aside, so your daily limit doesn't go up until you've paid it back.")
        }
    }
    existing?.merchantName?.let { Muted("Noticed automatically: $it", Modifier.fillMaxWidth()) }

    if (existing != null && existing.needsReview && type == TxnType.INCOME) {
        state.repaymentCandidates(existing).firstOrNull()?.let { match ->
            Nudge(
                "Is this ${match.name} paying you back?",
                "They owe you ${Money.format(state.owed[match.id] ?: 0)}. A repayment is not new income.",
                "Yes, it's a repayment",
            ) { onRepayment(match.id) }
        }
    }

    val dueChoices = listOf(3L to "In 3 days", 7L to "In a week", 14L to "In 2 weeks", 30L to "In a month")
    when (type) {
        TxnType.EXPENSE -> {
            MoneySourceChoice(state, existing, amount, source, onSource)
            if (state.essentials.isNotEmpty()) {
                SectionTitle("Paid from an essential? (optional)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.essentials.forEach {
                        Chip(it.name, essential == it.id) { onEssential(if (essential == it.id) 0 else it.id) }
                    }
                }
            }
        }
        TxnType.LEND, TxnType.BORROW -> {
            SectionTitle(if (type == TxnType.LEND) "Who to?" else "From whom?")
            if (state.people.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.people.forEach { Chip(it.name, person == it.id) { onPerson(it.id, "") } }
                }
            }
            NameField(newName, { onPerson(0, it) }, "New name")
            SectionTitle(if (type == TxnType.LEND) "Expected back" else "Pay back by")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dueChoices.forEach { (days, label) ->
                    val day = state.today.toEpochDay() + days
                    Chip(label, dueDay == day) { onDueDay(if (dueDay == day) null else day) }
                }
            }
        }
        TxnType.REPAYMENT, TxnType.PAYBACK -> {
            val book = if (type == TxnType.REPAYMENT) state.owed else state.debts
            SectionTitle(if (type == TxnType.REPAYMENT) "From whom?" else "To whom?")
            val listed = state.people.filter { it.id in book || it.id == person }
            if (listed.isEmpty()) Muted(if (type == TxnType.REPAYMENT) "Nobody owes you money right now." else "You don't owe anyone right now.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listed.forEach {
                    Chip("${it.name} · ${Money.format(book[it.id] ?: 0)}", person == it.id) {
                        onPerson(it.id, "")
                        if (amount == 0L) onAmount(book[it.id]?.let(Money::plain).orEmpty())
                    }
                }
            }
        }
        TxnType.TRANSFER -> Muted("Moving money between bank and cash is not spending.")
        else -> {}
    }
}

/** Where a payment comes out of. Today's limit is the usual answer, so it is what starts selected. */
enum class MoneySource { LIMIT, SAVED, RESERVE }

/**
 * Picks whether a spend counts against today's limit, comes out of the saved jar, or comes out of the emergency
 * reserve. Only what holds something is offered, and it says plainly how much comes from where.
 */
@Composable
private fun MoneySourceChoice(state: AppState, existing: Txn?, amount: Long, source: MoneySource, onSource: (MoneySource) -> Unit) {
    val snapshot = state.snapshot ?: return
    val jar = state.jarFor(existing)
    val reserve = state.reserveFor(existing)
    val options = buildList {
        add(MoneySource.LIMIT)
        if (jar > 0 || source == MoneySource.SAVED) add(MoneySource.SAVED)
        if (reserve > 0 || source == MoneySource.RESERVE) add(MoneySource.RESERVE)
    }
    if (options.size == 1) return
    // An entry already counted in today's number gives its own amount back before it is compared.
    val counted = existing?.takeIf { it.type == TxnType.EXPENSE && it.date == state.today && !it.fromSaved && !it.fromReserve && it.commitmentId == null }?.amount ?: 0
    val over = (amount - (snapshot.leftToday + counted)).coerceAtLeast(0)
    val jarName = state.config?.goalName?.ifBlank { null } ?: "saved money"
    val target = state.config?.emergency ?: 0
    SectionTitle("Paid from")
    Segmented(
        options, source,
        label = {
            when (it) {
                MoneySource.LIMIT -> "Today's limit"
                MoneySource.SAVED -> "Saved"
                MoneySource.RESERVE -> "Reserve"
            }
        },
    ) { onSource(it) }
    Panel(Modifier.padding(top = 8.dp)) {
        Text(
            when (source) {
                MoneySource.LIMIT -> when {
                    over > 0 && amount > 0 && jar > 0 -> "This is ${Money.format(over)} over today's limit. Your $jarName holds ${Money.format(jar)}, if you'd rather use that."
                    over > 0 && amount > 0 -> "This is ${Money.format(over)} over today's limit."
                    else -> "It counts against what you can spend today."
                }
                MoneySource.SAVED -> when {
                    amount > jar && amount > 0 -> "Your $jarName holds ${Money.format(jar)}. That much comes from it, and ${Money.format(amount - jar)} counts against today."
                    amount > 0 -> "${Money.format(amount)} comes out of the ${Money.format(jar)} in $jarName. Today's limit stays the same."
                    else -> "Today's limit stays the same. $jarName goes down instead."
                }
                MoneySource.RESERVE -> when {
                    amount > reserve && amount > 0 -> "Only ${Money.format(reserve)} is left in your reserve. That much comes from it, and ${Money.format(amount - reserve)} counts against today."
                    amount > 0 -> "${Money.format(amount)} comes out of your reserve, leaving ${Money.format(reserve - amount)}. Today's limit stays the same."
                    else -> "Today's limit stays the same. Your reserve goes down instead."
                }
            },
        )
        if (source == MoneySource.RESERVE) {
            Muted(
                "Safety money: ${Money.format(reserve)}${if (target > 0) " of ${Money.format(target)}" else ""} left. It doesn't refill until you set it again at payday.",
                Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
fun CategoryGrid(selected: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Column(modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        categoryNames.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { name ->
                    ChoiceTile(categoryIcon(name)!!, name, name == selected, Modifier.weight(1f), categoryColor(name)) { onSelect(name) }
                }
            }
        }
    }
}

@Composable
private fun typeIcon(type: TxnType): ImageVector = when (type) {
    TxnType.EXPENSE -> Ic.ShoppingCart
    TxnType.INCOME -> Ic.ArrowDownward
    TxnType.LEND -> Ic.VolunteerActivism
    TxnType.REPAYMENT -> Ic.Undo
    TxnType.BORROW -> Ic.Handshake
    TxnType.PAYBACK -> Ic.Redo
    else -> Ic.SwapHoriz
}

/** Shows what lending this amount does to the daily limit, and how this person has repaid before. */
@Composable
private fun LendImpact(state: AppState, amount: Long, wallet: Wallet, person: Long) {
    val config = state.config ?: return
    val before = state.snapshot ?: return
    val entries = state.txns.map { it.toEntry() }
    val loan = Entry(Long.MAX_VALUE, TxnType.LEND, amount, wallet, state.today, System.currentTimeMillis(), -1)
    val after = Ledger.snapshot(
        entries + loan,
        state.essentials.map { it.toCommitment() },
        config.toPlan(),
        state.today,
    )
    val history = if (person > 0) Lending.history(entries, person) else null
    val name = state.people.firstOrNull { it.id == person }?.name
    Panel(Modifier.padding(top = 8.dp)) {
        val runway = state.runway
        Text(
            if (runway != null && runway.perDay > 0) {
                val until = state.today.plusDays((runway.available - amount).coerceAtLeast(0) / runway.perDay)
                "Until it's back, your money lasts until ${dayInSentence(until, state.today)}."
            } else if (after.safeToSpend < 0) "This would eat into your essentials or emergency reserve."
            else "Your daily limit goes from ${Money.format(before.todayAllowance)} to " +
                "${Money.format(after.todayAllowance)} until it's back.",
        )
        if (name != null) {
            val owes = state.owed[person]
            val line = when {
                owes != null -> "$name already owes you ${Money.format(owes)}."
                history != null -> {
                    val loans = if (history.loans == 1) "their last loan" else "their last ${history.loans} loans"
                    val days = when (history.averageDays) {
                        0 -> "the same day"
                        1 -> "after about 1 day"
                        else -> "after about ${history.averageDays} days"
                    }
                    "$name paid back $loans $days."
                }
                else -> "$name hasn't paid back a loan with GoPo yet."
            }
            Muted(line, Modifier.padding(top = 6.dp))
        }
    }
}


/** A parsed item matched against the people already known. [problem] says why it can't be saved. */
internal data class Ready(val txn: Txn, val newPerson: String?, val title: String, val detail: String, val problem: String?)

internal fun ready(item: QuickItem, state: AppState): Ready {
    val person = item.person?.let { name -> state.people.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    val name = person?.name ?: item.person
    var type = item.type
    var note = item.note
    // "Got 500 from Dad" is income unless Dad owes you.
    if (type == TxnType.REPAYMENT && (person == null || person.id !in state.owed)) {
        type = TxnType.INCOME
        note = "From $name"
    }
    val problem = if (type == TxnType.PAYBACK && (person == null || person.id !in state.debts)) {
        "You don't owe $name anything, so this can't be a payback."
    } else null
    val aboutPerson = type == TxnType.LEND || type == TxnType.BORROW || type == TxnType.REPAYMENT || type == TxnType.PAYBACK
    val title = when (type) {
        TxnType.EXPENSE -> note.ifBlank { item.category ?: "Spent" }
        TxnType.INCOME -> note.ifBlank { "Money received" }
        TxnType.TRANSFER -> if (item.wallet == Wallet.BANK) "Bank to cash" else "Cash to bank"
        TxnType.LEND -> "Lent to $name"
        TxnType.REPAYMENT -> "$name paid back"
        TxnType.BORROW -> "Borrowed from $name"
        TxnType.PAYBACK -> "Paid back $name"
        else -> "Entry"
    }
    val detail = listOfNotNull(
        item.category.takeIf { type == TxnType.EXPENSE },
        walletName(item.wallet).takeIf { type != TxnType.TRANSFER },
        "New person".takeIf { aboutPerson && person == null && problem == null },
    ).joinToString(" · ")
    val txn = Txn(
        type = type,
        amount = item.amount,
        wallet = item.wallet,
        category = when (type) {
            TxnType.EXPENSE -> item.category
            TxnType.INCOME -> "Income"
            else -> null
        },
        note = note,
        personId = person?.id.takeIf { aboutPerson },
    )
    return Ready(txn, item.person.takeIf { aboutPerson && person == null }, title, detail, problem)
}

