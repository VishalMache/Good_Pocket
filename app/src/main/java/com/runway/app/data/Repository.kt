package com.runway.app.data

import androidx.room.withTransaction
import com.runway.core.Ledger
import com.runway.core.NameMatch
import com.runway.core.Payday
import com.runway.core.Rollover
import com.runway.core.Snapshot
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
) {
    val onboarded get() = config != null
    val review get() = txns.filter { it.needsReview }
    val checkInDue get() = config != null && today.toEpochDay() - config.lastCheckInDay >= 7
    val daysLabel get() = snapshot?.let { if (it.daysLeft == 1) "1 day" else "${it.daysLeft} days" }.orEmpty()

    /** Recently arrived money that looks like the start of a new cycle. */
    val monthlyMoney: Txn?
        get() {
            val config = config ?: return null
            return txns.firstOrNull { isMonthlyMoney(it, config) }
        }

    fun isMonthlyMoney(txn: Txn, config: Config) = txn.type == TxnType.INCOME &&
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
        return txns.filter { it.personId == personId && it.type == TxnType.LEND && it.dueDay != null }
            .maxByOrNull { it.at }?.dueDay?.let(LocalDate::ofEpochDay)
    }
}

/** The values chosen on the setup and payday screens. */
data class PlanInput(
    val payday: LocalDate,
    val emergency: Long,
    val rollover: Rollover,
    val essentials: List<Essential>,
    val goalName: String = "",
    val goalTarget: Long = 0,
)

class Repository(private val db: RunwayDatabase) {
    private val dao = db.dao()
    private val today = MutableStateFlow(LocalDate.now())

    /** Set by the application to refresh the widget and notification after a change. */
    var onChanged: suspend () -> Unit = {}

    val unread: Flow<List<CaptureRecord>> = dao.unread()
    val rules: Flow<List<MerchantRule>> = dao.rules()

    val state: Flow<AppState> = combine(
        dao.txns(), dao.people(), dao.essentials(), dao.config(), today,
    ) { txns, people, essentials, config, day ->
        val entries = txns.map { it.toEntry() }
        val snapshot = config?.let {
            Ledger.snapshot(entries, essentials.map(Essential::toCommitment), it.toPlan(), day)
        }
        AppState(config, txns, people, essentials, snapshot, Ledger.receivables(entries), day)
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
                    savedCarried = before.snapshot?.saved ?: 0,
                    goalName = plan.goalName,
                    goalTarget = plan.goalTarget,
                    cycleStartedAt = System.currentTimeMillis(),
                    saveFromDay = 0,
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
                    // What is already saved stays saved when saving is switched off.
                    savedCarried = if (stopsSaving) before.snapshot?.saved ?: 0 else config.savedCarried,
                    saveFromDay = if (startsSaving) before.today.toEpochDay() else config.saveFromDay,
                ),
            )
        }
        onChanged()
    }

    private suspend fun saveEssentials(old: List<Essential>, new: List<Essential>) {
        val kept = new.map { it.id }.toSet()
        old.filter { it.id !in kept }.forEach { dao.delete(it) }
        // Negative ids mark rows added on screen that the database has not numbered yet.
        new.forEach { dao.upsert(if (it.id < 0) it.copy(id = 0) else it) }
    }

    suspend fun updateConfig(change: (Config) -> Config) {
        val config = current().config ?: return
        dao.upsert(change(config))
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
        db.withTransaction {
            var main = txn.copy(needsReview = false)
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
            if (main.id == 0L) dao.insert(main) else dao.update(main)
            remember(main)
        }
        onChanged()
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

    /** Moves the date money is expected back, which lives on the latest loan. */
    suspend fun setDueDate(personId: Long, date: LocalDate?) {
        val latest = current().txns.filter { it.personId == personId && it.type == TxnType.LEND }.maxByOrNull { it.at }
            ?: return
        dao.update(latest.copy(dueDay = date?.toEpochDay()))
        onChanged()
    }
}
