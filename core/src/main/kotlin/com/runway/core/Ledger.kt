package com.runway.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * OPENING, INCOME, REPAYMENT, BORROW add money to [Wallet]; EXPENSE, LEND and PAYBACK remove it;
 * TRANSFER moves it from [Wallet] to the other one; ADJUSTMENT is signed.
 * LEND/REPAYMENT track what friends owe you. BORROW/PAYBACK track what you owe.
 */
enum class TxnType { OPENING, EXPENSE, INCOME, TRANSFER, LEND, REPAYMENT, ADJUSTMENT, BORROW, PAYBACK }

enum class Wallet { BANK, CASH }

/** GOAL is a sinking fund: money set aside gradually until a date. */
enum class Frequency { DAILY, WEEKLY, MONTHLY, GOAL }

/** SPREAD: unspent money raises later days. SAVE: unspent money is set aside. */
enum class Rollover { SPREAD, SAVE }

data class Entry(
    val id: Long,
    val type: TxnType,
    val amount: Long,
    val wallet: Wallet,
    val date: LocalDate,
    val at: Long = 0,
    val personId: Long? = null,
    val commitmentId: Long? = null,
    /** For borrowed money: the day (as an epoch day) it must be paid back. */
    val dueDay: Long? = null,
    /** An expense paid out of the saved jar: it takes from the jar and leaves the daily limit alone. */
    val fromSaved: Boolean = false,
    /** An expense paid out of the emergency reserve. If both are set, the reserve is what pays. */
    val fromReserve: Boolean = false,
) {
    /** Counts against the jar. Money set aside for an essential or fund is already out of the daily number. */
    val takesFromJar: Boolean get() = type == TxnType.EXPENSE && fromSaved && !fromReserve && commitmentId == null

    val takesFromReserve: Boolean get() = type == TxnType.EXPENSE && fromReserve && commitmentId == null
}

data class Commitment(
    val id: Long,
    val name: String,
    val amount: Long,
    val frequency: Frequency,
    /** Sinking funds only: the day the money is needed, and the day setting it aside began. */
    val dueOn: LocalDate? = null,
    val since: LocalDate? = null,
) {
    val isFund: Boolean get() = frequency == Frequency.GOAL

    /** What this essential costs over a cycle of [days] days. A fund's amount is its target. */
    fun totalFor(days: Int): Long = when (frequency) {
        Frequency.DAILY -> amount * days
        Frequency.WEEKLY -> amount * ((days + 6) / 7)
        Frequency.MONTHLY -> amount
        Frequency.GOAL -> amount
    }
}

data class Plan(
    val start: LocalDate,
    val nextPayday: LocalDate,
    val emergency: Long = 0,
    val rollover: Rollover = Rollover.SPREAD,
    val savedCarried: Long = 0,
    /** Underspending is set aside only from this day, so switching saving on does not reach back. */
    val savingSince: LocalDate = start,
    /** Keeps the first days after payday lower, since that is when most overspending happens. */
    val firstDaysGuard: Boolean = false,
    /**
     * Payments from the emergency reserve recorded before this moment (epoch millis) were already taken off the
     * reserve amount, so they are not taken off again. It moves forward whenever the reserve amount is set afresh.
     */
    val reserveFromAt: Long = 0,
) {
    val cycleDays: Int get() = ChronoUnit.DAYS.between(start, nextPayday).toInt().coerceAtLeast(1)
}

/** How much of one essential's money for this cycle has been used. */
data class EssentialStatus(val id: Long, val total: Long, val paid: Long)

/** A sinking fund: [setAside] is kept out of the daily number now, [perDay] is the pace towards [target]. */
data class FundStatus(
    val id: Long,
    val target: Long,
    val setAside: Long,
    val spent: Long,
    val perDay: Long,
    val due: LocalDate,
)

data class Snapshot(
    val bank: Long,
    val cash: Long,
    val receivable: Long,
    /** Kept for essentials this cycle. Funds and debts are counted separately. */
    val reserved: Long,
    /** What is left of the reserve. It is lower than the amount set while payments have come out of it. */
    val emergency: Long,
    val saved: Long,
    /** Taken out of the jar this cycle. Add it back to [saved] when the jar is carried into a new setup. */
    val savedUsed: Long = 0,
    /** Taken out of the emergency reserve this cycle. */
    val reserveUsed: Long = 0,
    /** Flexible money for the rest of the cycle. Negative means essentials are not covered. */
    val safeToSpend: Long,
    val todayAllowance: Long,
    val spentToday: Long,
    val leftToday: Long,
    val tomorrowAllowance: Long,
    val weekAllowance: Long,
    val daysLeft: Int,
    val cycleEnded: Boolean,
    val essentials: List<EssentialStatus>,
    /** Everything borrowed and not yet paid back. */
    val owing: Long = 0,
    /** The part of [owing] that falls due before the next payday and is kept aside. */
    val debtReserved: Long = 0,
    val fundsReserved: Long = 0,
    val funds: List<FundStatus> = emptyList(),
    /** True while the first-days guard is lowering today's number. */
    val guardActive: Boolean = false,
)

object Ledger {
    /** Used once the payday has passed, so the whole balance is not offered for one day. */
    private const val DAYS_AFTER_PAYDAY = 7
    const val GUARD_DAYS = 5
    private const val GUARD_PERCENT = 80L

    fun balance(entries: List<Entry>, wallet: Wallet): Long = entries.sumOf { e ->
        val own = e.wallet == wallet
        when (e.type) {
            TxnType.OPENING, TxnType.INCOME, TxnType.REPAYMENT, TxnType.ADJUSTMENT, TxnType.BORROW ->
                if (own) e.amount else 0L
            TxnType.EXPENSE, TxnType.LEND, TxnType.PAYBACK -> if (own) -e.amount else 0L
            TxnType.TRANSFER -> if (own) -e.amount else e.amount
        }
    }

    /** What each person still owes. People who owe nothing are left out. */
    fun receivables(entries: List<Entry>): Map<Long, Long> = net(entries, TxnType.LEND, TxnType.REPAYMENT)

    /** What you still owe each person. People you owe nothing are left out. */
    fun debts(entries: List<Entry>): Map<Long, Long> = net(entries, TxnType.BORROW, TxnType.PAYBACK)

    private fun net(entries: List<Entry>, up: TxnType, down: TxnType): Map<Long, Long> = entries
        .filter { it.personId != null && (it.type == up || it.type == down) }
        .groupBy { it.personId!! }
        .mapValues { (_, list) -> list.sumOf { if (it.type == up) it.amount else -it.amount } }
        .filterValues { it > 0 }

    /** The day the latest borrowing from each person must be paid back, if one was given. */
    fun debtDueDays(entries: List<Entry>): Map<Long, Long> = entries
        .filter { it.personId != null && it.type == TxnType.BORROW && it.dueDay != null }
        .groupBy { it.personId!! }
        .mapValues { (_, list) -> list.maxWith(compareBy({ it.date }, { it.at }, { it.id })).dueDay!! }

    private fun days(from: LocalDate, to: LocalDate) = ChronoUnit.DAYS.between(from, to).toInt()

    fun snapshot(entries: List<Entry>, commitments: List<Commitment>, plan: Plan, today: LocalDate): Snapshot {
        val past = entries.filter { !it.date.isAfter(today) }
            .sortedWith(compareBy<Entry>({ it.date }, { it.at }, { it.id }))
        val recurring = commitments.filter { !it.isFund }
        val funds = commitments.filter { it.isFund }
        val totals = recurring.associate { it.id to it.totalFor(plan.cycleDays) }
        val fundsById = funds.associateBy { it.id }

        // Split each expense in this cycle into the part covered by an essential or fund and the flexible rest.
        val paid = HashMap<Long, Long>()
        val fundPaid = HashMap<Long, Long>()
        val flexByDate = HashMap<LocalDate, Long>()
        val reserveByDate = HashMap<LocalDate, Long>()
        var reserveLeft = plan.emergency
        val coveredByDate = HashMap<LocalDate, Long>()
        for (e in past) {
            if (e.type != TxnType.EXPENSE) continue
            val inCycle = !e.date.isBefore(plan.start)
            val fund = e.commitmentId?.let { fundsById[it] }
            if (fund != null) {
                val before = fundPaid[fund.id] ?: 0L
                fundPaid[fund.id] = before + e.amount
                if (inCycle) {
                    val covered = minOf(e.amount, (fund.amount - before).coerceAtLeast(0))
                    flexByDate.merge(e.date, e.amount - covered, Long::plus)
                }
                continue
            }
            if (!inCycle) continue
            // Paid from the jar: not today's spending, and not an essential either.
            if (e.takesFromJar) continue
            // Paid from the reserve: it covers only what the reserve still holds, and the rest is ordinary spending.
            if (e.takesFromReserve) {
                // Payments the reserve amount has already been reduced for are left out of both.
                if (e.at >= plan.reserveFromAt) {
                    val covered = minOf(e.amount, reserveLeft).coerceAtLeast(0)
                    reserveLeft -= covered
                    if (covered > 0) reserveByDate.merge(e.date, covered, Long::plus)
                    if (e.amount > covered) flexByDate.merge(e.date, e.amount - covered, Long::plus)
                }
                continue
            }
            val total = e.commitmentId?.let { totals[it] }
            var covered = 0L
            if (total != null) {
                val before = paid[e.commitmentId] ?: 0L
                covered = minOf(e.amount, (total - before).coerceAtLeast(0))
                paid[e.commitmentId!!] = before + e.amount
            }
            flexByDate.merge(e.date, e.amount - covered, Long::plus)
            coveredByDate.merge(e.date, covered, Long::plus)
        }
        val totalReserve = totals.values.sum()

        // The reserve shrinks on the day a payment comes out of it, the same day the balance does.
        fun emergencyAt(date: LocalDate): Long =
            plan.emergency - reserveByDate.filterKeys { !it.isAfter(date) }.values.sum()

        fun liquidAt(date: LocalDate): Long {
            val upTo = past.filter { !it.date.isAfter(date) }
            return balance(upTo, Wallet.BANK) + balance(upTo, Wallet.CASH)
        }

        fun essentialsReservedAt(date: LocalDate): Long =
            totalReserve - coveredByDate.filterKeys { !it.isAfter(date) }.values.sum()

        fun daysLeftAt(date: LocalDate): Int {
            val days = days(date, plan.nextPayday)
            return if (days > 0) days else DAYS_AFTER_PAYDAY
        }

        // Debts due before the next payday (or in the week after a missed one) are kept aside in full.
        fun debtsAt(date: LocalDate): Pair<Long, Long> {
            val upTo = past.filter { !it.date.isAfter(date) }
            val owed = debts(upTo)
            val due = debtDueDays(upTo)
            val horizon = if (date.isBefore(plan.nextPayday)) plan.nextPayday else date.plusDays(DAYS_AFTER_PAYDAY.toLong())
            val kept = owed.entries.sumOf { (person, amount) ->
                val day = due[person]
                if (day == null || !LocalDate.ofEpochDay(day).isAfter(horizon)) amount else 0L
            }
            return owed.values.sum() to kept
        }

        fun fundSetAsideAt(fund: Commitment, date: LocalDate): Long {
            val since = fund.since ?: plan.start
            val due = fund.dueOn ?: plan.nextPayday
            val total = days(since, due).coerceAtLeast(1)
            val elapsed = (days(since, date) + 1).coerceIn(0, total)
            val accrued = fund.amount * elapsed / total
            val spent = past.filter { it.type == TxnType.EXPENSE && it.commitmentId == fund.id && !it.date.isAfter(date) }
                .sumOf { it.amount }
            return (accrued - spent).coerceAtLeast(0)
        }

        fun fundsReservedAt(date: LocalDate): Long = funds.sumOf { fundSetAsideAt(it, date) }

        fun reservedAt(date: LocalDate): Long =
            essentialsReservedAt(date) + debtsAt(date).second + fundsReservedAt(date)

        // The first days of a cycle run lower on purpose. Saving mode has its own rule, so it is left alone.
        fun guarded(date: LocalDate, raw: Long): Long =
            if (guardOn(plan, date)) raw * GUARD_PERCENT / 100 else raw

        // Money taken from the jar, by day. Earlier cycles are already out of the carried amount.
        val jarByDate = HashMap<LocalDate, Long>()
        for (e in past) if (e.takesFromJar && !e.date.isBefore(plan.start)) jarByDate.merge(e.date, e.amount, Long::plus)
        fun jarBefore(day: LocalDate) = jarByDate.filterKeys { it.isBefore(day) }.values.sum()

        var saved = plan.savedCarried
        var day = if (plan.rollover == Rollover.SAVE) maxOf(plan.start, plan.savingSince) else today
        // What was taken before the days replayed below is taken first.
        saved = (saved - jarBefore(day)).coerceAtLeast(0)
        if (plan.rollover == Rollover.SAVE) {
            while (day.isBefore(today) && day.isBefore(plan.nextPayday)) {
                // That day's balance already lacks the payment, so the jar must lack it too or the day looks poorer.
                saved = (saved - (jarByDate[day] ?: 0L)).coerceAtLeast(0)
                val spent = flexByDate[day] ?: 0L
                val pool = liquidAt(day) - reservedAt(day) - emergencyAt(day) - saved
                val allowance = (pool + spent).coerceAtLeast(0) / daysLeftAt(day)
                saved += (allowance - spent).coerceAtLeast(0)
                day = day.plusDays(1)
            }
        }
        // Whatever is left of the days from where the replay stopped, today included.
        saved = (saved - jarByDate.filterKeys { !it.isBefore(day) }.values.sum()).coerceAtLeast(0)

        val bank = balance(past, Wallet.BANK)
        val cash = balance(past, Wallet.CASH)
        val reserved = essentialsReservedAt(today)
        val (owing, debtReserved) = debtsAt(today)
        val fundsReserved = fundsReservedAt(today)
        val emergency = emergencyAt(today)
        val safe = bank + cash - reserved - debtReserved - fundsReserved - emergency - saved
        val spentToday = flexByDate[today] ?: 0L
        val daysLeft = daysLeftAt(today)
        val allowance = guarded(today, (safe + spentToday).coerceAtLeast(0) / daysLeft)
        val left = allowance - spentToday
        val setAside = if (plan.rollover == Rollover.SAVE) left.coerceAtLeast(0) else 0L
        val tomorrow = guarded(
            today.plusDays(1),
            (safe - setAside).coerceAtLeast(0) / (daysLeft - 1).coerceAtLeast(1),
        )

        return Snapshot(
            bank = bank,
            cash = cash,
            receivable = receivables(past).values.sum(),
            reserved = reserved,
            emergency = emergency,
            saved = saved,
            savedUsed = jarByDate.values.sum(),
            reserveUsed = reserveByDate.values.sum(),
            safeToSpend = safe,
            todayAllowance = allowance,
            spentToday = spentToday,
            leftToday = left,
            tomorrowAllowance = tomorrow,
            weekAllowance = allowance * minOf(7, daysLeft),
            daysLeft = daysLeft,
            cycleEnded = !today.isBefore(plan.nextPayday),
            essentials = recurring.map { EssentialStatus(it.id, totals.getValue(it.id), paid[it.id] ?: 0) },
            owing = owing,
            debtReserved = debtReserved,
            fundsReserved = fundsReserved,
            funds = funds.map { fund ->
                val since = fund.since ?: plan.start
                val due = fund.dueOn ?: plan.nextPayday
                val perDay = (fund.amount + days(since, due).coerceAtLeast(1) / 2) / days(since, due).coerceAtLeast(1)
                FundStatus(fund.id, fund.amount, fundSetAsideAt(fund, today), fundPaid[fund.id] ?: 0, perDay, due)
            },
            guardActive = guardOn(plan, today),
        )
    }

    private fun guardOn(plan: Plan, date: LocalDate) =
        plan.firstDaysGuard && plan.rollover == Rollover.SPREAD && days(plan.start, date) in 0 until GUARD_DAYS
}

/** Spots money that is probably the start of a new cycle. The user always confirms. */
object Payday {
    private const val SMALLEST = 100_000L
    private const val CLEARLY_MONTHLY = 300_000L
    private const val DAYS_EARLY = 5L

    fun looksLikeMonthlyMoney(amount: Long, date: LocalDate, nextPayday: LocalDate): Boolean =
        amount >= SMALLEST && (amount >= CLEARLY_MONTHLY || !date.isBefore(nextPayday.minusDays(DAYS_EARLY)))
}
