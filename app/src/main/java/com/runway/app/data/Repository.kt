package com.runway.app.data

import com.runway.core.Projection
import com.runway.core.PayeeMatch
import com.runway.core.Forecast
import com.runway.core.Bills
import com.runway.core.BillDue
import androidx.room.withTransaction
import com.runway.core.Charge
import com.runway.core.QuickEntry
import com.runway.core.StatementRow
import com.runway.core.Frequency
import com.runway.core.Ledger
import com.runway.core.NameMatch
import com.runway.core.Payday
import com.runway.core.Recurring
import com.runway.core.Rollover
import com.runway.core.Runway
import com.runway.core.RunwayEstimate
import com.runway.core.Snapshot
import com.runway.core.Spend
import com.runway.core.Subscriptions
import com.runway.core.Weekly
import com.runway.core.WeeklyReview
import com.runway.core.TxnType
import com.runway.core.Wallet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AppState(
    val config: Config?,
    val txns: List<Txn>,
    val people: List<Person>,
    val essentials: List<Essential>,
    val snapshot: Snapshot?,
    val owed: Map<Long, Long>,
    val today: LocalDate,
    /** What you owe each person. */
    val debts: Map<Long, Long> = emptyMap(),
    val wishes: List<Wish> = emptyList(),
) {
    /** Essentials that repeat. Sinking funds are kept apart. */
    val runwayMode get() = config?.runwayMode == true

    /** Set only in runway mode. */
    val runway: RunwayEstimate?
        get() {
            val s = snapshot ?: return null
            if (!runwayMode) return null
            val available = s.bank + s.cash - s.emergency - s.owing - s.fundsReserved
            return Runway.estimate(txns.map { it.toEntry() }, available, today)
        }

    /** Recent daily spending that is not a bill: the pace the forecast carries forward. */
    val pace: Long
        get() {
            val config = config ?: return 0
            val from = maxOf(config.toPlan().start, today.minusDays(6))
            val spent = txns.filter {
                it.type == TxnType.EXPENSE && it.commitmentId == null && !it.fromSaved && !it.fromReserve && !it.date.isBefore(from) && !it.date.isAfter(today)
            }.sumOf { it.amount }
            return Forecast.pace(spent, ChronoUnit.DAYS.between(from, today).toInt() + 1)
        }

    /** Where free money stands on the next payday if the pace holds. Not offered without a payday. */
    val projection: Projection?
        get() {
            val s = snapshot ?: return null
            if (runwayMode || s.cycleEnded) return null
            return Forecast.project(s.safeToSpend, pace, s.spentToday, s.daysLeft, today)
        }

    /** Bills that repeat monthly with a due day, not yet paid this cycle. */
    val bills: List<BillDue>
        get() {
            val s = snapshot ?: return emptyList()
            return recurring.mapNotNull { item ->
                val day = item.dueDayOfMonth ?: return@mapNotNull null
                val status = s.essentials.firstOrNull { it.id == item.id }
                val owed = if (status == null) item.amount else (status.total - status.paid)
                if (owed <= 0) null else BillDue(item.name, owed, Bills.nextDue(day, today), item.id)
            }.sortedBy { it.date }
        }

    /** The payment tracking noticed last. */
    val lastNoticed: Txn? get() = txns.filter { it.auto }.maxByOrNull { it.at }

    /** What "a day of spending" means: the daily limit, or the recent pace when there is no payday. */
    val dayWorth: Long get() = runway?.perDay ?: snapshot?.todayAllowance ?: 0

    /** Money taken out of the jar on or after [day], so a jar carried into a new setup is not charged twice. */
    fun jarUsedFrom(day: LocalDate): Long =
        txns.filter { it.toEntry().takesFromJar && !it.date.isBefore(day) && !it.date.isAfter(today) }.sumOf { it.amount }

    /** What a payment dated today could still take from the jar, counting back what [existing] already took. */
    fun jarFor(existing: Txn?): Long {
        val saved = snapshot?.saved ?: 0
        return saved + (existing?.takeIf { it.toEntry().takesFromJar && !it.date.isBefore(config?.start ?: today) }?.amount ?: 0)
    }

    /** What a payment could still take from the emergency reserve. Zero when this entry can't use it. */
    fun reserveFor(existing: Txn?): Long {
        val s = snapshot ?: return 0
        val c = config ?: return 0
        // An old entry the reserve amount was already reduced for can't be turned into a new reserve payment.
        if (existing != null && (existing.date.isBefore(c.start) || (existing.at < c.reserveFromAt && !existing.fromReserve))) return 0
        val back = existing?.takeIf { it.toEntry().takesFromReserve && it.at >= c.reserveFromAt }
            ?.amount?.coerceAtMost((c.emergency - s.emergency).coerceAtLeast(0)) ?: 0
        return s.emergency + back
    }

    val recurring get() = essentials.filter { !it.isFund }
    val funds get() = essentials.filter { it.isFund }

    val onboarded get() = config != null

    /** Statement rows must be older than this day to be imported. */
    val importCutoff: LocalDate?
        get() = config?.let { c -> (txns.map { it.date } + c.start).min() }
    val review get() = txns.filter { it.needsReview }
    val checkInDue get() = config != null && today.toEpochDay() - config.lastCheckInDay >= 7
    val daysLabel get() = snapshot?.let { if (it.daysLeft == 1) "1 day" else "${it.daysLeft} days" }.orEmpty()

    /** Recently arrived money that looks like the start of a new cycle. */
    val monthlyMoney: Txn?
        get() {
            val config = config?.takeIf { !it.runwayMode } ?: return null
            return txns.firstOrNull { isMonthlyMoney(it, config) }
        }

    fun isMonthlyMoney(txn: Txn, config: Config) = !config.runwayMode && txn.type == TxnType.INCOME &&
        txn.at > config.cycleStartedAt && !txn.date.isBefore(config.start) && txn.id != config.dismissedIncomeId &&
        repaymentCandidates(txn).isEmpty() && Payday.looksLikeMonthlyMoney(txn.amount, txn.date, config.payday)

    fun personName(id: Long?) = people.firstOrNull { it.id == id }?.name ?: "Someone"

    /** People this incoming payment could be a repayment from. */
    fun repaymentCandidates(txn: Txn): List<Person> {
        if (txn.type != TxnType.INCOME) return emptyList()
        val owing = people.filter { it.id in owed }.associate { it.id to it.name }
        return NameMatch.candidates(txn.merchantName, owing).mapNotNull { id -> people.firstOrNull { it.id == id } }
    }

    /** The earliest day money from this person was expected, while they still owe something. */
    fun dueDate(personId: Long): LocalDate? {
        if (personId !in owed) return null
        return latestDue(personId, TxnType.LEND)
    }

    /** The day money borrowed from this person must be paid back, while something is still owed. */
    fun debtDueDate(personId: Long): LocalDate? {
        if (personId !in debts) return null
        return latestDue(personId, TxnType.BORROW)
    }

    private fun latestDue(personId: Long, type: TxnType) =
        txns.filter { it.personId == personId && it.type == type && it.dueDay != null }
            .maxByOrNull { it.at }?.dueDay?.let(LocalDate::ofEpochDay)

    /** Payments from captured payees, minus payees already filed under an essential. */
    private val charges: List<Charge>
        get() {
            val filed = txns.filter { it.commitmentId != null }.mapNotNull { it.merchantKey }.toSet()
            return txns.filter { it.type == TxnType.EXPENSE && it.merchantKey != null && it.merchantKey !in filed }
                .map { Charge(it.merchantKey!!, it.merchantName ?: it.merchantKey, it.amount, it.date) }
        }

    /** Payments that repeat at a steady amount and interval, except ones the user waved away. */
    fun subscriptions(dismissed: Set<String>): List<Recurring> = Subscriptions.detect(charges, today, dismissed)

    fun weeklyReview(): WeeklyReview = Weekly.review(
        txns.filter { it.type == TxnType.EXPENSE }.map { Spend(it.date, it.amount, it.category ?: "Other") },
        today,
    )

    /** The weekly review is offered once a week, from the seventh day after the last one. */
    val reviewDue: Boolean
        get() = config != null && txns.any { it.type == TxnType.EXPENSE } &&
            today.toEpochDay() - config.lastReviewDay >= 7 && today.toEpochDay() - config.startDay >= 3

    /** Wishes whose waiting time is over. */
    fun readyWishes(now: Long): List<Wish> = wishes.filter { now >= com.runway.core.Wishlist.readyAt(it.addedAt) }
}

/** The values chosen on the setup and payday screens. */
data class PlanInput(
    val payday: LocalDate,
    val emergency: Long,
    val rollover: Rollover,
    val essentials: List<Essential>,
    val goalName: String = "",
    val goalTarget: Long = 0,
    val firstDaysGuard: Boolean = false,
    val runwayMode: Boolean = false,
)

class Repository(private val db: RunwayDatabase) {
    private val dao = db.dao()
    private val today = MutableStateFlow(LocalDate.now())

    /** Set by the application to refresh the widget and notification after a change. */
    var onChanged: suspend () -> Unit = {}

    val unread: Flow<List<CaptureRecord>> = dao.unread()
    val rules: Flow<List<MerchantRule>> = dao.rules()

    val state: Flow<AppState> = combine(
        dao.txns(), dao.people(), dao.essentials(), dao.config(), today, dao.wishes(),
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val txns = values[0] as List<Txn>
        @Suppress("UNCHECKED_CAST")
        val people = values[1] as List<Person>
        @Suppress("UNCHECKED_CAST")
        val essentials = values[2] as List<Essential>
        val config = values[3] as Config?
        val day = values[4] as LocalDate
        @Suppress("UNCHECKED_CAST")
        val wishes = values[5] as List<Wish>
        val entries = txns.map { it.toEntry() }
        val snapshot = config?.let {
            Ledger.snapshot(entries, essentials.map(Essential::toCommitment), it.toPlan(day), day)
        }
        AppState(config, txns, people, essentials, snapshot, Ledger.receivables(entries), day, Ledger.debts(entries), wishes)
    }

    fun refreshDate() {
        today.value = LocalDate.now()
    }

    suspend fun current(): AppState {
        refreshDate()
        return state.first()
    }

    suspend fun onboard(bank: Long, cash: Long, plan: PlanInput) {
        db.withTransaction {
            val now = LocalDate.now()
            listOf(Wallet.BANK to bank, Wallet.CASH to cash).filter { it.second > 0 }.forEach { (wallet, amount) ->
                dao.insert(Txn(type = TxnType.OPENING, amount = amount, wallet = wallet))
            }
            saveEssentials(emptyList(), plan.essentials)
            dao.upsert(
                Config(
                    startDay = now.toEpochDay(),
                    paydayDay = plan.payday.toEpochDay(),
                    emergency = plan.emergency,
                    rollover = plan.rollover,
                    lastCheckInDay = now.toEpochDay(),
                    goalName = plan.goalName,
                    goalTarget = plan.goalTarget,
                    cycleStartedAt = System.currentTimeMillis(),
                    firstDaysGuard = plan.firstDaysGuard,
                    runwayMode = plan.runwayMode,
                ),
            )
        }
        onChanged()
    }

    /** The payday ritual: records the money that arrived and starts a new cycle. */
    suspend fun startCycle(received: Long, plan: PlanInput) {
        val before = current()
        val config = before.config ?: return
        db.withTransaction {
            if (received > 0) dao.insert(Txn(type = TxnType.INCOME, amount = received, category = "Income"))
            saveEssentials(before.essentials, plan.essentials)
            dao.upsert(
                config.copy(
                    startDay = LocalDate.now().toEpochDay(),
                    paydayDay = plan.payday.toEpochDay(),
                    emergency = plan.emergency,
                    rollover = plan.rollover,
                    // Payments from the jar dated today fall inside the new cycle too, so they are added back once.
                    savedCarried = (before.snapshot?.saved ?: 0) + before.jarUsedFrom(LocalDate.now()),
                    goalName = plan.goalName,
                    goalTarget = plan.goalTarget,
                    cycleStartedAt = System.currentTimeMillis(),
                    // A reserve set afresh is whole again, whatever came out of the last one.
                    reserveFromAt = System.currentTimeMillis(),
                    saveFromDay = 0,
                    firstDaysGuard = plan.firstDaysGuard,
                    runwayMode = plan.runwayMode,
                ),
            )
        }
        onChanged()
    }

    /** Edits the current cycle without restarting it. */
    suspend fun editPlan(plan: PlanInput) {
        val before = current()
        val config = before.config ?: return
        val startsSaving = config.rollover != Rollover.SAVE && plan.rollover == Rollover.SAVE
        val stopsSaving = config.rollover == Rollover.SAVE && plan.rollover != Rollover.SAVE
        db.withTransaction {
            saveEssentials(before.essentials, plan.essentials)
            dao.upsert(
                config.copy(
                    paydayDay = plan.payday.toEpochDay(),
                    emergency = plan.emergency,
                    rollover = plan.rollover,
                    goalName = plan.goalName,
                    goalTarget = plan.goalTarget,
                    firstDaysGuard = plan.firstDaysGuard,
                    runwayMode = plan.runwayMode,
                    // Setting the reserve to a new amount means that is what there is now.
                    reserveFromAt = if (plan.emergency != config.emergency) System.currentTimeMillis() else config.reserveFromAt,
                    // What is already saved stays saved when saving is switched off.
                    savedCarried = if (stopsSaving) (before.snapshot?.let { it.saved + it.savedUsed } ?: 0) else config.savedCarried,
                    saveFromDay = if (startsSaving) before.today.toEpochDay() else config.saveFromDay,
                ),
            )
        }
        onChanged()
    }

    private suspend fun saveEssentials(old: List<Essential>, new: List<Essential>) {
        val kept = new.map { it.id }.toSet()
        // Sinking funds are managed on their own screen, so the plan screens never remove them.
        old.filter { !it.isFund && it.id !in kept }.forEach { dao.delete(it) }
        // Negative ids mark rows added on screen that the database has not numbered yet.
        new.forEach { dao.upsert(if (it.id < 0) it.copy(id = 0) else it) }
    }

    suspend fun updateConfig(change: (Config) -> Config) {
        val config = current().config ?: return
        dao.upsert(change(config))
        onChanged()
    }

    /** From today, whatever is left of the daily limit goes into the jar instead of raising later days. */
    suspend fun startCollecting() {
        val before = current()
        val config = before.config ?: return
        if (config.rollover == Rollover.SAVE) return
        dao.upsert(config.copy(rollover = Rollover.SAVE, saveFromDay = before.today.toEpochDay()))
        onChanged()
    }

    suspend fun releaseSavings() {
        val config = current().config ?: return
        // Switching to SPREAD is what stops the replay from setting the same money aside again.
        dao.upsert(config.copy(savedCarried = 0, rollover = Rollover.SPREAD))
        onChanged()
    }

    suspend fun personId(name: String): Long {
        val clean = name.trim()
        val existing = dao.people().first().firstOrNull { it.name.equals(clean, ignoreCase = true) }
        return existing?.id ?: dao.insert(Person(name = clean))
    }

    suspend fun txn(id: Long) = dao.txn(id)

    /**
     * Saves a transaction the user has confirmed. A repayment larger than the debt is split so
     * only the owed part closes the loan and the rest counts as new money.
     */
    suspend fun save(txn: Txn) {
        val plain = txn.commitmentId == null && txn.type == TxnType.EXPENSE
        var asked = txn.copy(
            // Money set against an essential is already out of the daily number, and the reserve wins over the jar.
            fromReserve = txn.fromReserve && plain,
            fromSaved = txn.fromSaved && !txn.fromReserve && plain,
        )
        // An entry the reserve amount was already reduced for can't become a new reserve payment.
        if (asked.fromReserve) {
            val config = current().config
            if (config != null && asked.at < config.reserveFromAt && (asked.id == 0L || dao.txn(asked.id)?.fromReserve != true)) {
                asked = asked.copy(fromReserve = false)
            }
        }
        // The jar and the reserve can only pay what they hold. The rest of the payment counts as normal spending.
        val held = if (asked.fromSaved || asked.fromReserve) holdings(asked) else null
        val cap = when {
            held == null -> null
            asked.fromReserve -> held.emergency
            else -> held.saved
        }
        db.withTransaction {
            var main = asked.copy(needsReview = false)
            if (cap != null) {
                if (cap <= 0) {
                    main = main.copy(fromSaved = false, fromReserve = false)
                } else if (main.amount > cap) {
                    dao.insert(main.copy(id = 0, amount = main.amount - cap, fromSaved = false, fromReserve = false, auto = false, merchantKey = null, merchantName = null))
                    main = main.copy(amount = cap)
                }
            }
            if (main.type == TxnType.REPAYMENT && main.personId != null) {
                val others = dao.txns().first().filter { it.id != main.id }.map { it.toEntry() }
                val owed = Ledger.receivables(others)[main.personId] ?: 0
                if (main.amount > owed) {
                    val extra = main.amount - owed
                    val income = main.copy(id = 0, type = TxnType.INCOME, amount = extra, personId = null, category = "Income")
                    if (owed == 0L) {
                        main = income.copy(id = main.id)
                    } else {
                        dao.insert(income)
                        main = main.copy(amount = owed)
                    }
                }
            }
            if (main.type == TxnType.PAYBACK && main.personId != null) {
                val others = dao.txns().first().filter { it.id != main.id }.map { it.toEntry() }
                val owing = Ledger.debts(others)[main.personId] ?: 0
                if (main.amount > owing) {
                    val extra = main.amount - owing
                    val spend = main.copy(id = 0, type = TxnType.EXPENSE, amount = extra, personId = null, category = "Other", dueDay = null)
                    if (owing == 0L) {
                        main = spend.copy(id = main.id)
                    } else {
                        dao.insert(spend)
                        main = main.copy(amount = owing)
                    }
                }
            }
            if (main.id == 0L) dao.insert(main) else dao.update(main)
            remember(main)
        }
        onChanged()
    }

    /** What the jar and the reserve hold without this payment in them. */
    private suspend fun holdings(txn: Txn): Snapshot? {
        val st = current()
        val config = st.config ?: return null
        val others = st.txns.filter { it.id != txn.id }.map { it.toEntry() }
        return Ledger.snapshot(others, st.essentials.map { it.toCommitment() }, config.toPlan(), st.today)
    }

    /** Merchant memory: the next payment to this payee is categorised without asking. */
    private suspend fun remember(txn: Txn) {
        val key = txn.merchantKey ?: return
        val category = txn.category ?: return
        if (txn.type != TxnType.EXPENSE) return
        dao.upsert(MerchantRule(key, category, txn.commitmentId))
        dao.pendingFor(key).filter { it.type == TxnType.EXPENSE }.forEach {
            dao.update(it.copy(category = category, commitmentId = txn.commitmentId, needsReview = false))
        }
    }

    suspend fun delete(txn: Txn) {
        dao.delete(txn)
        onChanged()
    }

    /** Self-healing balances: books the gap between the ledger and reality. Returns the total gap. */
    suspend fun checkIn(actualBank: Long, actualCash: Long): Long {
        val before = current()
        val snapshot = before.snapshot ?: return 0
        val config = before.config ?: return 0
        val gaps = listOf(Wallet.BANK to actualBank - snapshot.bank, Wallet.CASH to actualCash - snapshot.cash)
        db.withTransaction {
            gaps.filter { it.second != 0L }.forEach { (wallet, gap) ->
                dao.insert(
                    Txn(
                        type = TxnType.ADJUSTMENT,
                        amount = gap,
                        wallet = wallet,
                        category = if (gap < 0) "Untracked spending" else "Untracked money in",
                    ),
                )
            }
            dao.upsert(config.copy(lastCheckInDay = ChronoUnit.DAYS.between(LocalDate.EPOCH, LocalDate.now())))
        }
        onChanged()
        return gaps.sumOf { it.second }
    }

    suspend fun clearUnread() = dao.clearUnread()

    suspend fun forgetRule(key: String) = dao.deleteRule(key)

    suspend fun dismissMonthlyMoney(txnId: Long) = updateConfig { it.copy(dismissedIncomeId = txnId) }

    suspend fun rename(person: Person, name: String) = dao.update(person.copy(name = name.trim()))

    /** Moves the date money is due, which lives on the latest loan or borrowing. */
    suspend fun setDueDate(personId: Long, date: LocalDate?, type: TxnType = TxnType.LEND) {
        val latest = current().txns.filter { it.personId == personId && it.type == type }.maxByOrNull { it.at }
            ?: return
        dao.update(latest.copy(dueDay = date?.toEpochDay()))
        onChanged()
    }

    // ---- sinking funds ----

    suspend fun saveFund(fund: Essential) {
        val now = LocalDate.now().toEpochDay()
        dao.upsert(fund.copy(frequency = Frequency.GOAL, startDay = if (fund.startDay > 0) fund.startDay else now))
        onChanged()
    }

    suspend fun deleteFund(fund: Essential) {
        db.withTransaction {
            dao.untag(fund.id)
            dao.delete(fund)
        }
        onChanged()
    }

    // ---- repeating payments ----

    /** Files a detected repeating payment as an essential and tags the payments already made this cycle. */
    suspend fun addSubscription(found: Recurring) {
        val config = current().config ?: return
        db.withTransaction {
            val id = dao.insertEssential(Essential(name = found.name, amount = found.amount, frequency = found.every))
            dao.upsert(MerchantRule(found.key, "Bills", id))
            dao.txnsSince(config.cycleStartedAt.coerceAtMost(config.start.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()))
                .filter { it.merchantKey == found.key && it.type == TxnType.EXPENSE }
                .forEach { dao.update(it.copy(commitmentId = id, category = it.category ?: "Bills")) }
        }
        onChanged()
    }

    // ---- statement import ----

    /**
     * Adds history from a bank statement. Only rows older than everything already recorded are taken,
     * so nothing is counted twice, and the starting balances absorb them so today's money is unchanged.
     * Returns how many rows were added.
     */
    suspend fun importStatement(rows: List<StatementRow>): Int {
        val state = current()
        val cutoff = state.importCutoff ?: return 0
        var added = 0
        db.withTransaction {
            val history = rows.filter { it.date.isBefore(cutoff) }.map(::fromStatement)
            history.forEach { dao.insert(it) }
            val entries = history.map { it.toEntry() }
            Wallet.entries.forEach { wallet ->
                val net = Ledger.balance(entries, wallet)
                if (net == 0L) return@forEach
                val opening = state.txns.firstOrNull { it.type == TxnType.OPENING && it.wallet == wallet }
                if (opening != null) dao.update(opening.copy(amount = opening.amount - net))
                else dao.insert(Txn(type = TxnType.OPENING, amount = -net, wallet = wallet, at = noon(cutoff)))
            }
            added = history.size
        }
        onChanged()
        return added
    }

    private fun noon(date: LocalDate) =
        date.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun fromStatement(row: StatementRow): Txn {
        val words = row.description.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()
        val amount = kotlin.math.abs(row.amount)
        val note = row.description.take(120)
        return when {
            row.amount < 0 && ("atm" in words || "atw" in words) ->
                Txn(type = TxnType.TRANSFER, amount = amount, at = noon(row.date), note = note)
            row.amount < 0 ->
                Txn(type = TxnType.EXPENSE, amount = amount, at = noon(row.date), category = QuickEntry.categoryFor(words), note = note)
            else -> Txn(type = TxnType.INCOME, amount = amount, at = noon(row.date), category = "Income", note = note)
        }
    }

    // ---- scan and pay ----

    /**
     * Payments GoPo noticed that could be the one the user just made, best fit first. One item means GoPo is sure
     * (it is the only one, or the only one that fits the payee). Several means the user should say which.
     * An empty list means tracking did not notice it.
     */
    suspend fun scanPayCandidates(amount: Long, name: String, payee: String, since: Long): List<Txn> {
        val pool = dao.txnsSince(since - 60_000L)
            .filter { it.auto && it.type == TxnType.EXPENSE && it.amount == amount && !it.scanPaid }
        if (pool.size <= 1) return pool
        val scored = pool.map { it to PayeeMatch.score(it.merchantKey, it.merchantName, name, payee) }
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second == best }.map { it.first }
        return if (best > 0 && top.size == 1) top else pool.sortedBy { it.at }
    }

    /** Records a scanned payment: labels the one tracking noticed, or adds it when tracking missed it. */
    suspend fun claimScanPay(noticed: Txn?, amount: Long, name: String, category: String) {
        save(
            noticed?.copy(category = category, scanPaid = true, needsReview = false, note = noticed.note.ifBlank { name })
                ?: Txn(type = TxnType.EXPENSE, amount = amount, category = category, note = name, scanPaid = true),
        )
    }

    // ---- wishlist ----

    suspend fun addWish(name: String, price: Long) = dao.upsert(Wish(name = name.trim(), price = price))

    suspend fun deleteWish(wish: Wish) = dao.delete(wish)

    /** Wishes that have waited long enough and not been mentioned yet. */
    suspend fun wishesToRemind(now: Long): List<Wish> =
        dao.wishesReadyBefore(now - com.runway.core.Wishlist.WAIT_HOURS * 3_600_000L)

    suspend fun markReminded(wish: Wish) = dao.upsert(wish.copy(reminded = true))

    suspend fun markReviewed() = updateConfig { it.copy(lastReviewDay = LocalDate.now().toEpochDay()) }
}
